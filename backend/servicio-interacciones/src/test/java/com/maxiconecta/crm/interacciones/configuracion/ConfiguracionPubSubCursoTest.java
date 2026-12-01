package com.maxiconecta.crm.interacciones.configuracion;

import com.google.cloud.pubsub.v1.Subscriber;
import com.google.cloud.spring.core.GcpProjectIdProvider;
import com.google.cloud.spring.pubsub.PubSubAdmin;
import com.google.cloud.spring.pubsub.core.PubSubTemplate;
import com.maxiconecta.crm.interacciones.calificacion.IngestaCalificaciones;
import com.maxiconecta.crm.interacciones.mensajeria.SuscripcionPubSub;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ConfiguracionPubSubCursoTest {
    private final PubSubTemplate pubsub = mock(PubSubTemplate.class);
    private final PubSubAdmin admin = mock(PubSubAdmin.class);
    private final IngestaCalificaciones ingesta = mock(IngestaCalificaciones.class);

    private ApplicationContextRunner curso() {
        when(pubsub.subscribe(anyString(), any())).thenReturn(mock(Subscriber.class));
        return new ApplicationContextRunner()
                .withInitializer(new ConfigDataApplicationContextInitializer())
                .withUserConfiguration(ConfiguracionPubSub.class)
                .withBean(PubSubTemplate.class, () -> pubsub)
                .withBean(PubSubAdmin.class, () -> admin)
                .withBean(GcpProjectIdProvider.class, () -> () -> "proyecto-curso")
                .withBean(IngestaCalificaciones.class, () -> ingesta)
                .withPropertyValues("spring.profiles.active=pubsub,pubsub-curso", "PUBSUB_PROYECTO=proyecto-curso",
                        "PUBSUB_EMULADOR=pubsub-interno:8085", "CALIFICACIONES_PUBSUB_SUSCRIPCION=crm-calificaciones-curso",
                        "CALIFICACIONES_PUBSUB_RESPALDO=calificaciones-muertas-curso");
    }

    @Test
    void elPerfilDelCursoIgnoraElEmuladorYUsaLaSuscripcionPropiaSinCrearRecursos() {
        curso().run(contexto -> {
            assertThat(contexto).hasNotFailed();
            assertThat(contexto.getEnvironment().getProperty("spring.cloud.gcp.pubsub.emulator-host")).isEmpty();
            assertThat(contexto.getEnvironment().getProperty("spring.cloud.gcp.project-id")).isEqualTo("proyecto-curso");
            var destino = contexto.getBean(SuscripcionPubSub.class);
            assertThat(destino.topico()).isEqualTo("ucb-sis323-sub-b");
            assertThat(destino.ruta()).isEqualTo("cliente.calificacion.registrada");
            assertThat(destino.respaldo()).isEqualTo("calificaciones-muertas-curso");
            destino.manejador().accept("evento".getBytes(StandardCharsets.UTF_8));
            verify(ingesta).recibir("evento");
            verify(pubsub).subscribe(eq("crm-calificaciones-curso"), any());
            verifyNoInteractions(admin);
        });
    }

    @Test
    void rechazaLaSuscripcionDelDocenteInclusoConNombreCompleto() {
        curso().withPropertyValues("CALIFICACIONES_PUBSUB_SUSCRIPCION=projects/proyecto-curso/subscriptions/ucb-sis323-sub-b-sub")
                .run(contexto -> {
                    assertThat(contexto).hasFailed();
                    assertThat(contexto.getStartupFailure()).hasRootCauseMessage(
                            "El CRM no puede consumir ni confirmar mensajes de la suscripcion del docente");
                    verifyNoInteractions(pubsub);
                });
    }

    @Test
    void rechazaUnEmuladorSobrescritoPorArgumentosDeMayorPrioridad() {
        curso().withPropertyValues("spring.cloud.gcp.pubsub.emulator-host=localhost:8085")
                .run(contexto -> {
                    assertThat(contexto).hasFailed();
                    assertThat(contexto.getStartupFailure()).hasRootCauseMessage(
                            "Las calificaciones del curso requieren Google Cloud real, sin emulador");
                    verifyNoInteractions(pubsub);
                });
    }

    @Test
    void rechazaLaCreacionAutomaticaDeRecursosEnElCurso() {
        curso().withPropertyValues("crm.mensajeria.pubsub.crear-recursos=true")
                .run(contexto -> {
                    assertThat(contexto).hasFailed();
                    assertThat(contexto.getStartupFailure()).hasRootCauseMessage(
                            "El curso usa topicos y suscripciones existentes; desactive crear-recursos");
                    verifyNoInteractions(pubsub);
                    verify(admin, never()).createTopic(anyString());
                    verify(admin, never()).createSubscription(any(com.google.pubsub.v1.Subscription.Builder.class));
                    verify(admin, never()).createSubscription(anyString(), anyString());
                });
    }

    @Test
    void elCursoNoArrancaSinUnaSuscripcionPropia() {
        curso().withPropertyValues("CALIFICACIONES_PUBSUB_SUSCRIPCION=").run(contexto -> {
            assertThat(contexto).hasFailed();
            assertThat(contexto.getStartupFailure()).hasRootCauseMessage(
                    "Defina el topico, la suscripcion propia del CRM y la ruta de calificaciones");
            verifyNoInteractions(pubsub);
        });
    }

    @Test
    void elCursoNoInventaUnRespaldoSiNoEstaConfigurado() {
        curso().withPropertyValues("CALIFICACIONES_PUBSUB_RESPALDO=").run(contexto -> {
            assertThat(contexto).hasFailed();
            assertThat(contexto.getStartupFailure()).hasRootCauseMessage(
                    "Defina el topico real de respaldo de calificaciones");
            verifyNoInteractions(pubsub);
        });
    }

    @Test
    void elTopicoDeRespaldoNoPuedeSerElMismoDeEntrada() {
        assertThatThrownBy(() -> new PropiedadesCalificacionesPubSub("ucb-sis323-sub-b", "crm-calificaciones",
                "cliente.calificacion.registrada", "projects/curso/topics/ucb-sis323-sub-b", true, "docente"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("evitar ciclos");
    }
}
