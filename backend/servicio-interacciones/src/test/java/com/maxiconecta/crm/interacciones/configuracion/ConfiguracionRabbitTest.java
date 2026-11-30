package com.maxiconecta.crm.interacciones.configuracion;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.rabbit.support.ListenerExecutionFailedException;
import org.springframework.boot.autoconfigure.amqp.RabbitRetryTemplateCustomizer;
import org.springframework.retry.support.RetryTemplate;

import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * SCRUM-727 · Política de reintentos del receptor de RabbitMQ (SCRUM-724): un error transitorio se intenta hasta 5
 * veces y un rechazo a propósito (evento inválido o intentos agotados), una sola vez, aunque el contenedor lo envuelva.
 */
class ConfiguracionRabbitTest {

    @Test
    void unErrorTransitorioSeIntentaCincoVeces() {
        assertThat(intentos(new IllegalStateException("Perfil no responde"))).isEqualTo(5);
    }

    @Test
    void unRechazoAPropositoNoSeReintenta() {
        assertThat(intentos(new ListenerExecutionFailedException("Fallo del receptor",
                new AmqpRejectAndDontRequeueException("El puntaje debe estar entre 1 y 5")))).isEqualTo(1);
    }

    private static int intentos(RuntimeException error) {
        RetryTemplate plantilla = new RetryTemplate();
        new ConfiguracionRabbit().politicaReintentos(5).customize(RabbitRetryTemplateCustomizer.Target.LISTENER, plantilla);
        AtomicInteger intentos = new AtomicInteger();
        assertThatThrownBy(() -> plantilla.execute(contexto -> {
            intentos.incrementAndGet();
            throw error;
        })).isSameAs(error);
        return intentos.get();
    }
}
