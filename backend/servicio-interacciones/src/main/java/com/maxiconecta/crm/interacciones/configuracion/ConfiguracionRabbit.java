package com.maxiconecta.crm.interacciones.configuracion;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Cola de RabbitMQ de las calificaciones post-compra RIO-CRM-07 (SCRUM-646,
 * docs/contratos-eventos/RIO-CRM-07-calificacion-compra.md). Un mensaje que agota los reintentos, o que se
 * rechaza por inválido, pasa a la cola de respaldo (SCRUM-648).
 */
@Configuration
public class ConfiguracionRabbit {

    public static final String EXCHANGE_VENTAS = "ventas.eventos";
    public static final String RUTA_CALIFICACION = "compra.calificada";
    public static final String COLA_CALIFICACIONES = "crm.interacciones.calificaciones";
    public static final String EXCHANGE_RESPALDO = "crm.interacciones.respaldo";
    public static final String COLA_CALIFICACIONES_RESPALDO = "crm.interacciones.calificaciones.respaldo";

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
