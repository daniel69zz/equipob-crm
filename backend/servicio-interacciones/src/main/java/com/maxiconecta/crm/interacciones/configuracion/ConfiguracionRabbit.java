package com.maxiconecta.crm.interacciones.configuracion;

import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.amqp.rabbit.retry.RepublishMessageRecoverer;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.amqp.RabbitRetryTemplateCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.retry.policy.SimpleRetryPolicy;

import java.util.Map;

/**
 * Cola de RabbitMQ de las calificaciones post-compra RIO-CRM-07 (SCRUM-646,
 * docs/contratos-eventos/RIO-CRM-07-calificacion-compra.md). Un mensaje que agota los reintentos, o que se
 * rechaza por inválido, pasa a la cola de respaldo, que es la de mensajes muertos (SCRUM-648, SCRUM-712).
 */
@Configuration
public class ConfiguracionRabbit {

    public static final String EXCHANGE_VENTAS = "ventas.eventos";
    public static final String RUTA_CALIFICACION = "compra.calificada";
    public static final String COLA_CALIFICACIONES = "crm.interacciones.calificaciones";
    public static final String EXCHANGE_RESPALDO = "crm.interacciones.respaldo";
    public static final String COLA_CALIFICACIONES_RESPALDO = "crm.interacciones.calificaciones.respaldo";

    /**
     * SCRUM-724: hasta {@code crm.mensajeria.max-intentos} intentos con la espera creciente de
     * {@code spring.rabbitmq.listener.simple.retry}, salvo un rechazo a propósito
     * ({@link AmqpRejectAndDontRequeueException}: evento inválido o intentos agotados), que no se reintenta.
     */
    @Bean
    public RabbitRetryTemplateCustomizer politicaReintentos(@Value("${crm.mensajeria.max-intentos:5}") int maxIntentos) {
        return (destino, plantilla) -> {
            if (destino == RabbitRetryTemplateCustomizer.Target.LISTENER) {
                plantilla.setRetryPolicy(new SimpleRetryPolicy(maxIntentos,
                        Map.of(AmqpRejectAndDontRequeueException.class, false), true, true));
            }
        };
    }

    /**
     * SCRUM-724: el mensaje que no se reintenta más pasa a la cola de respaldo con el motivo en la cabecera
     * {@code x-exception-message} (criterio 2 de SCRUM-712), en vez de rechazarse sin él.
     */
    @Bean
    public MessageRecoverer mensajesMuertos(RabbitTemplate rabbit) {
        return new RepublishMessageRecoverer(rabbit, EXCHANGE_RESPALDO, COLA_CALIFICACIONES_RESPALDO);
    }

    @Bean
    public TopicExchange exchangeVentas() {
        return new TopicExchange(EXCHANGE_VENTAS, true, false);
    }

    @Bean
    public Queue colaCalificaciones() {
        return QueueBuilder.durable(COLA_CALIFICACIONES)
                .deadLetterExchange(EXCHANGE_RESPALDO)
                .deadLetterRoutingKey(COLA_CALIFICACIONES_RESPALDO)
                .build();
    }

    @Bean
    public Binding enlaceCalificaciones(Queue colaCalificaciones, TopicExchange exchangeVentas) {
        return BindingBuilder.bind(colaCalificaciones).to(exchangeVentas).with(RUTA_CALIFICACION);
    }

    @Bean
    public DirectExchange exchangeRespaldo() {
        return new DirectExchange(EXCHANGE_RESPALDO, true, false);
    }

    @Bean
    public Queue colaCalificacionesRespaldo() {
        return QueueBuilder.durable(COLA_CALIFICACIONES_RESPALDO).build();
    }

    @Bean
    public Binding enlaceCalificacionesRespaldo(Queue colaCalificacionesRespaldo, DirectExchange exchangeRespaldo) {
        return BindingBuilder.bind(colaCalificacionesRespaldo).to(exchangeRespaldo).with(COLA_CALIFICACIONES_RESPALDO);
    }
}
