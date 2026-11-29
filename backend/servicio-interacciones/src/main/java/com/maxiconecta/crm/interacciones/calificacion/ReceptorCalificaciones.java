package com.maxiconecta.crm.interacciones.calificacion;

import com.maxiconecta.crm.interacciones.configuracion.ConfiguracionRabbit;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Recibe de RabbitMQ las calificaciones post-compra RIO-CRM-07 (SCRUM-646). El contenido se toma como texto para
 * poder anotar en la bitácora incluso los mensajes mal formados. Con el perfil {@code pubsub} este receptor no se
 * inicia y los mensajes llegan por la suscripción de Pub/Sub.
 */
@Component
public class ReceptorCalificaciones {

    private final IngestaCalificaciones ingesta;

    public ReceptorCalificaciones(IngestaCalificaciones ingesta) {
        this.ingesta = ingesta;
    }

    @RabbitListener(queues = ConfiguracionRabbit.COLA_CALIFICACIONES)
    public void recibir(Message mensaje) {
        ingesta.recibir(new String(mensaje.getBody(), StandardCharsets.UTF_8));
    }
}
