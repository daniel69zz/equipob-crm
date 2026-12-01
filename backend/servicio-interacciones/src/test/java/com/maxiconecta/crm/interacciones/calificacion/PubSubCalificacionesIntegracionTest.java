package com.maxiconecta.crm.interacciones.calificacion;

import com.google.cloud.spring.pubsub.core.PubSubTemplate;
import com.google.cloud.spring.pubsub.PubSubAdmin;
import com.google.protobuf.ByteString;
import com.google.pubsub.v1.PubsubMessage;
import com.maxiconecta.crm.interacciones.compras.Compra;
import com.maxiconecta.crm.interacciones.compras.ComprasCliente;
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
 * oficial: destinos configurables equivalentes a los del curso, recepción por la ruta de SCRUM-643, respaldo real
 * de mensajes y aislamiento entre la suscripción propia del CRM y la suscripción de revisión del docente.
 */
@SpringBootTest(properties = {
        "crm.mensajeria.pubsub.calificaciones.topico=ucb-sis323-sub-b",
        "crm.mensajeria.pubsub.calificaciones.suscripcion=crm-calificaciones-curso",
        "crm.mensajeria.pubsub.calificaciones.ruta=cliente.calificacion.registrada",
        "crm.mensajeria.pubsub.calificaciones.respaldo=calificaciones-muertas-curso"})
@ActiveProfiles("pubsub")
@Testcontainers(disabledWithoutDocker = true)
class PubSubCalificacionesIntegracionTest {
    private static final String TOPICO = "ucb-sis323-sub-b";
    private static final String RUTA = "cliente.calificacion.registrada";
    private static final String RESPALDO = "crm-calificaciones-curso.respaldo";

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
    private PubSubAdmin admin;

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
        publicar(RUTA, calificacion("V-100234", 4));

        await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.queryForList(
                "SELECT id_compra_origen FROM interacciones.calificacion_compra", String.class).contains("V-100234"));
        await().during(Duration.ofSeconds(2)).atMost(Duration.ofSeconds(5)).until(() -> jdbc.queryForObject(
                "SELECT count(*) FROM interacciones.evento_calificacion WHERE id_compra = 'V-OTRA'", Long.class) == 0);
    }

    @Test
    void unaCalificacionInvalidaQuedaFallidaYPasaAlTopicoDeRespaldo() {
        publicar(RUTA, calificacion("V-100234", 9));

        await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.queryForList(
                "SELECT estado FROM interacciones.evento_calificacion WHERE causa LIKE 'El puntaje%'", String.class)
                .contains("FALLIDO"));
        await().atMost(Duration.ofSeconds(30)).until(() -> !pubsub.pull(
                RESPALDO, 1, true).isEmpty());
    }

    /** SCRUM-727: un error transitorio se reintenta hasta el quinto intento y pasa al respaldo con el motivo. */
    @Test
    void unErrorTransitorioSeReintentaCincoVecesYPasaAMensajesMuertosConElMotivo() {
        when(perfiles.buscarPorOrigen("CLI-5521")).thenThrow(new IllegalStateException("Perfil no responde"));

        publicar(RUTA, calificacion("V-REINTENTO", 4));

        await().atMost(Duration.ofSeconds(120)).until(() -> jdbc.queryForObject("SELECT count(*) FROM "
                + "interacciones.evento_calificacion WHERE id_compra = 'V-REINTENTO' AND muerto_en IS NOT NULL",
                Long.class) == 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interacciones.evento_calificacion "
                + "WHERE id_compra = 'V-REINTENTO'", Long.class)).isEqualTo(5);
        List<String> causas = new ArrayList<>();
        await().atMost(Duration.ofSeconds(30)).until(() -> {
            pubsub.pull(RESPALDO, 10, true)
                    .forEach(m -> causas.add(m.getPubsubMessage().getAttributesOrDefault(Mensajeria.ATRIBUTO_CAUSA, "")));
            return causas.stream().anyMatch(c -> c.startsWith("Agotó los 5 intentos; último error: Perfil no responde"));
        });
    }

    @Test
    void elCrmProcesaLaCalificacionSinConfirmarLosMensajesDelDocente() throws Exception {
        String docente = "ucb-sis323-sub-b-sub";
        admin.createSubscription(docente, TOPICO);
        when(perfiles.buscarPorOrigen("CLI-5521")).thenReturn(Optional.of(42L));
        when(perfiles.identificadores(42L)).thenReturn(Optional.of(List.of("CLI-5521")));
        when(compras.buscar(anyLong(), anyList(), anyString())).thenReturn(Optional.of(new Compra(
                OffsetDateTime.now(), "V-CURSO", new BigDecimal("100"), "CONFIRMADA", List.of())));
        publicar(RUTA, calificacion("V-CURSO", 2));

        await().atMost(Duration.ofSeconds(30)).until(() -> jdbc.queryForObject(
                "SELECT count(*) FROM interacciones.calificacion_compra WHERE id_compra_origen = 'V-CURSO'",
                Long.class) == 1);
        var mensajes = pubsub.pull(docente, 1, false);
        assertThat(mensajes).hasSize(1);
        var mensaje = mensajes.get(0);
        assertThat(mensaje.getPubsubMessage().getData().toStringUtf8()).contains("V-CURSO");
        mensaje.modifyAckDeadline(0).get(10, TimeUnit.SECONDS);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> {
            var reentrega = pubsub.pull(docente, 1, false);
            assertThat(reentrega).hasSize(1);
            assertThat(reentrega.get(0).getPubsubMessage().getMessageId())
                    .isEqualTo(mensaje.getPubsubMessage().getMessageId());
        });
    }

    private void publicar(String ruta, String contenido) {
        try {
            pubsub.publish(TOPICO, PubsubMessage.newBuilder()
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
