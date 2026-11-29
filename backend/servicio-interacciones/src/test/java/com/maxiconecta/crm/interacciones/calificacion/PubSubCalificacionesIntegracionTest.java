package com.maxiconecta.crm.interacciones.calificacion;

import com.google.cloud.spring.pubsub.core.PubSubTemplate;
import com.google.protobuf.ByteString;
import com.google.pubsub.v1.PubsubMessage;
import com.maxiconecta.crm.interacciones.compras.Compra;
import com.maxiconecta.crm.interacciones.compras.ComprasCliente;
import com.maxiconecta.crm.interacciones.configuracion.ConfiguracionRabbit;
import com.maxiconecta.crm.interacciones.mensajeria.Mensajeria;
import com.maxiconecta.crm.interacciones.perfil.ClientesPerfil;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.PubSubEmulatorContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * SCRUM-650 · Calificaciones post-compra RIO-CRM-07 por Google Cloud Pub/Sub (perfil {@code pubsub}) con el emulador
 * oficial: la suscripción {@code crm.interacciones.calificaciones} solo recibe la ruta {@code compra.calificada} del
 * tópico {@code ventas.eventos}, guarda la calificación, y un evento inválido pasa al tópico de respaldo (SCRUM-648).
 */
@SpringBootTest
@ActiveProfiles("pubsub")
@Testcontainers(disabledWithoutDocker = true)
class PubSubCalificacionesIntegracionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Container
    static final PubSubEmulatorContainer PUBSUB = new PubSubEmulatorContainer(
            DockerImageName.parse("gcr.io/google.com/cloudsdktool/google-cloud-cli:emulators"));

    @DynamicPropertySource
    static void entorno(DynamicPropertyRegistry registro) {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("seguridad").locations("filesystem:../api-gateway/src/main/resources/db/migration").load()
                .migrate();
        registro.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registro.add("spring.datasource.username", POSTGRES::getUsername);
        registro.add("spring.datasource.password", POSTGRES::getPassword);
        registro.add("spring.cloud.gcp.pubsub.emulator-host", PUBSUB::getEmulatorEndpoint);
        registro.add("spring.cloud.gcp.project-id", () -> "crm-prueba");
    }

    @MockBean
    private ClientesPerfil perfiles;

    @MockBean
    private ComprasCliente compras;

    @Autowired
    private PubSubTemplate pubsub;

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void unaCalificacionLlegaPorPubSubYSoloLeLleganLasDeSuRuta() {
        when(perfiles.buscarPorOrigen("CLI-5521")).thenReturn(Optional.of(42L));
        when(perfiles.identificadores(42L)).thenReturn(Optional.of(List.of("CLI-5521")));
        when(compras.buscar(anyLong(), anyList(), anyString())).thenReturn(Optional.of(new Compra(
                OffsetDateTime.parse("2026-11-28T10:00:00-04:00"), "V-100234", new BigDecimal("350.50"), "CONFIRMADA",
                List.of())));

        publicar("compra.confirmada", calificacion("V-OTRA", 5));   // otra ruta: no le llega
        publicar(ConfiguracionRabbit.RUTA_CALIFICACION, calificacion("V-100234", 4));

        await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.queryForList(
                "SELECT id_compra_origen FROM interacciones.calificacion_compra", String.class).contains("V-100234"));
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).until(() -> jdbc.queryForObject(
                "SELECT count(*) FROM interacciones.evento_calificacion WHERE id_compra = 'V-OTRA'", Long.class) == 0);
    }

    @Test
    void unaCalificacionInvalidaQuedaFallidaYPasaAlTopicoDeRespaldo() {
        publicar(ConfiguracionRabbit.RUTA_CALIFICACION, calificacion("V-100234", 9));

        await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.queryForList(
                "SELECT estado FROM interacciones.evento_calificacion WHERE causa LIKE 'El puntaje%'", String.class)
                .contains("FALLIDO"));
        await().atMost(Duration.ofSeconds(30)).until(() -> !pubsub.pull(
                ConfiguracionRabbit.COLA_CALIFICACIONES + Mensajeria.SUFIJO_RESPALDO, 1, true).isEmpty());
    }

    /** SCRUM-727: un error transitorio se reintenta hasta el quinto intento y pasa al respaldo con el motivo. */
    @Test
    void unErrorTransitorioSeReintentaCincoVecesYPasaAMensajesMuertosConElMotivo() {
        when(perfiles.buscarPorOrigen("CLI-5521")).thenThrow(new IllegalStateException("Perfil no responde"));

        publicar(ConfiguracionRabbit.RUTA_CALIFICACION, calificacion("V-REINTENTO", 4));

        await().atMost(Duration.ofSeconds(120)).until(() -> jdbc.queryForObject("SELECT count(*) FROM "
                + "interacciones.evento_calificacion WHERE id_compra = 'V-REINTENTO' AND muerto_en IS NOT NULL",
                Long.class) == 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interacciones.evento_calificacion "
                + "WHERE id_compra = 'V-REINTENTO'", Long.class)).isEqualTo(5);
        List<String> causas = new ArrayList<>();
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            pubsub.pull(ConfiguracionRabbit.COLA_CALIFICACIONES + Mensajeria.SUFIJO_RESPALDO, 10, true)
                    .forEach(m -> causas.add(m.getPubsubMessage().getAttributesOrDefault(Mensajeria.ATRIBUTO_CAUSA, "")));
            return causas.stream().anyMatch(c -> c.startsWith("Agotó los 5 intentos; último error: Perfil no responde"));
        });
    }

    private void publicar(String ruta, String contenido) {
        try {
            pubsub.publish(ConfiguracionRabbit.EXCHANGE_VENTAS, PubsubMessage.newBuilder()
                    .setData(ByteString.copyFrom(contenido, StandardCharsets.UTF_8))
                    .putAttributes(Mensajeria.ATRIBUTO_RUTA, ruta).build()).get(10, TimeUnit.SECONDS);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String calificacion(String compra, int puntaje) {
        return """
                {
                  "idEvento": "%s",
                  "tipoEvento": "COMPRA_CALIFICADA",
                  "fechaEmision": "2026-11-30T18:05:00-04:00",
                  "calificacion": { "idCompra": "%s", "idCliente": "CLI-5521", "puntaje": %d,
                                    "fecha": "2026-11-30T18:04:12-04:00" }
                }
                """.formatted(UUID.randomUUID(), compra, puntaje);
    }
}
