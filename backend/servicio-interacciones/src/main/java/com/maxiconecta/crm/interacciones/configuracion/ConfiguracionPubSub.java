package com.maxiconecta.crm.interacciones.configuracion;

import com.google.cloud.spring.core.GcpProjectIdProvider;
import com.google.cloud.spring.pubsub.PubSubAdmin;
import com.google.cloud.spring.pubsub.core.PubSubTemplate;
import com.maxiconecta.crm.interacciones.calificacion.IngestaCalificaciones;
import com.maxiconecta.crm.interacciones.mensajeria.Mensajeria;
import com.maxiconecta.crm.interacciones.mensajeria.RecursosPubSub;
import com.maxiconecta.crm.interacciones.mensajeria.SuscripcionPubSub;
import com.maxiconecta.crm.interacciones.mensajeria.SuscriptorPubSub;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Suscripción de Google Cloud Pub/Sub a las calificaciones post-compra RIO-CRM-07 (perfil {@code pubsub},
 * docs/mensajeria/pubsub.md): la misma cola que {@link ConfiguracionRabbit}, con el mismo nombre y el mismo
 * tratamiento de errores.
 */
@Configuration
@ConditionalOnProperty(name = Mensajeria.PROPIEDAD_BROKER, havingValue = Mensajeria.PUBSUB)
@EnableConfigurationProperties(PropiedadesCalificacionesPubSub.class)
public class ConfiguracionPubSub {

    @Bean
    public RecursosPubSub recursosPubSub(PubSubAdmin admin, GcpProjectIdProvider proyecto,
                                         @Value("${crm.mensajeria.pubsub.max-intentos:5}") int maxIntentos) {
        return new RecursosPubSub(admin, proyecto, maxIntentos);
    }

    @Bean
    public SuscripcionPubSub suscripcionCalificacionesPubSub(PropiedadesCalificacionesPubSub destino,
                                                            IngestaCalificaciones ingesta,
                                                            @Value("${spring.cloud.gcp.pubsub.emulator-host:}") String emulador) {
        if (destino.exigirReal() && !emulador.isBlank()) {
            throw new IllegalArgumentException("Las calificaciones del curso requieren Google Cloud real, sin emulador");
        }
        return new SuscripcionPubSub(destino.suscripcion(), destino.topico(), destino.ruta(),
                cuerpo -> ingesta.recibir(new String(cuerpo, StandardCharsets.UTF_8)), destino.respaldo());
    }

    @Bean
    public SuscriptorPubSub suscriptorPubSub(PubSubTemplate pubsub, RecursosPubSub recursos,
                                             @Value("${crm.mensajeria.pubsub.crear-recursos:true}") boolean crear,
                                             PropiedadesCalificacionesPubSub destino,
                                             SuscripcionPubSub suscripcionCalificacionesPubSub) {
        if (destino.exigirReal() && crear) {
            throw new IllegalArgumentException("El curso usa topicos y suscripciones existentes; desactive crear-recursos");
        }
        return new SuscriptorPubSub(pubsub, recursos, crear, List.of(suscripcionCalificacionesPubSub));
    }
}
