package com.maxiconecta.crm.comportamiento.salida;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.cloud.spring.pubsub.PubSubAdmin;
import com.google.cloud.spring.pubsub.core.PubSubTemplate;
import com.maxiconecta.crm.comportamiento.compra.ClientePerfiles;
import com.maxiconecta.crm.comportamiento.ingesta.IngestaCompras;
import com.maxiconecta.crm.comportamiento.mensajeria.CanalEventos;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.containers.PubSubEmulatorContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/** SCRUM-659: emulador oficial, mensaje real y redelivery sin ack de la suscripción del curso. */
@SpringBootTest(properties = {"comportamiento.salida-riesgo.enabled=true",
        "comportamiento.salida-riesgo.permitir-publicador-interno=true",
        "comportamiento.salida-riesgo.intervalo-ms=3600000", "spring.rabbitmq.listener.simple.auto-startup=false",
        "spring.cloud.gcp.core.enabled=true", "spring.cloud.gcp.pubsub.enabled=true"})
@Testcontainers(disabledWithoutDocker = true)
class SalidaRiesgoPubSubIntegracionTest {
    @Container @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    @Container
    static final PubSubEmulatorContainer PUBSUB = new PubSubEmulatorContainer(
            DockerImageName.parse("gcr.io/google.com/cloudsdktool/google-cloud-cli:emulators"));

    @DynamicPropertySource
    static void configurar(DynamicPropertyRegistry registro) {
        registro.add("spring.cloud.gcp.pubsub.emulator-host", PUBSUB::getEmulatorEndpoint);
        registro.add("spring.cloud.gcp.project-id", () -> "crm-prueba");
    }

    @MockBean ClientePerfiles perfiles;
    @MockBean CanalEventos canal;
    @MockBean ContextoClienteRiesgo contexto;
    @Autowired PubSubAdmin admin;
    @Autowired PubSubTemplate pubsub;
    @Autowired IngestaCompras ingesta;
    @Autowired PublicadorRiesgoPubSub publicador;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    @Test
    void elCursoPuedeVerElMensajeOtraVezPorqueElCrmNoHaceAck() throws Exception {
        admin.createTopic("ucb-sis323-sub-b");
        admin.createSubscription("ucb-sis323-sub-b-sub", "ucb-sis323-sub-b");
        when(perfiles.buscar(anyString())).thenReturn(Optional.of(42L));
        when(contexto.obtener(42)).thenReturn(new ContextoClienteRiesgo.Contexto("CLI-5521", "Ocasional", "BRONCE"));
        String fecha = OffsetDateTime.now(ZoneOffset.UTC).minusDays(120).toString();
        ingesta.recibir("""
                {"idEvento":"%s","tipoEvento":"COMPRA_CONFIRMADA","fechaEmision":"%s",
                 "compra":{"idCompra":"V-EMULADOR-652","idCliente":"CLI-5521","fecha":"%s","montoTotal":150,
                  "items":[{"categoria":"Hogar","cantidad":1,"monto":150}]}}
                """.formatted(UUID.randomUUID(), fecha, fecha));
        publicador.publicarPendientes();
        var mensajes = pubsub.pull("ucb-sis323-sub-b-sub", 1, false);
        assertThat(mensajes).hasSize(1);
        var mensaje = mensajes.get(0).getPubsubMessage();
        var cuerpo = json.readTree(mensaje.getData().toStringUtf8());
        assertThat(mensaje.getAttributesOrThrow("ruta")).isEqualTo("cliente.riesgo.alto");
        assertThat(cuerpo.path("idCliente").asText()).isEqualTo("CLI-5521");
        assertThat(cuerpo.path("nivelRiesgo").asText()).isEqualTo("ALTO");
        assertThat(cuerpo.path("segmento").asText()).isEqualTo("Ocasional");
        assertThat(cuerpo.path("nivelFidelizacion").asText()).isEqualTo("BRONCE");
        assertThat(cuerpo.path("factores")).hasSize(4);
        assertThat(cuerpo.path("idEvento").asText()).isEqualTo(jdbc.queryForObject(
                "SELECT id_evento::text FROM comportamiento.salida_riesgo_abandono", String.class));
        assertThat(jdbc.queryForObject("SELECT id_mensaje FROM comportamiento.salida_riesgo_abandono", String.class))
                .isEqualTo(mensaje.getMessageId());
        mensajes.get(0).modifyAckDeadline(0).get();
        var redelivery = pubsub.pull("ucb-sis323-sub-b-sub", 1, false);
        assertThat(redelivery).hasSize(1);
        assertThat(redelivery.get(0).getPubsubMessage().getMessageId()).isEqualTo(mensaje.getMessageId());
    }
}
