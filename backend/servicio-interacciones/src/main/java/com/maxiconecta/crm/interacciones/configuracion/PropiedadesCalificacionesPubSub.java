package com.maxiconecta.crm.interacciones.configuracion;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** Destinos de RIO-CRM-07; el consumidor del CRM nunca usa la suscripción del docente. */
@ConfigurationProperties("crm.mensajeria.pubsub.calificaciones")
public record PropiedadesCalificacionesPubSub(
        @DefaultValue("ventas.eventos") String topico,
        @DefaultValue("crm.interacciones.calificaciones") String suscripcion,
        @DefaultValue("compra.calificada") String ruta,
        @DefaultValue("") String respaldo,
        @DefaultValue("false") boolean exigirReal,
        @DefaultValue("ucb-sis323-sub-b-sub") String suscripcionDocente) {

    public PropiedadesCalificacionesPubSub {
        if (topico == null || topico.isBlank() || suscripcion == null || suscripcion.isBlank()
                || ruta == null || ruta.isBlank() || suscripcionDocente == null || suscripcionDocente.isBlank()) {
            throw new IllegalArgumentException("Defina el topico, la suscripcion propia del CRM y la ruta de calificaciones");
        }
        if (nombre(suscripcion).equals(nombre(suscripcionDocente))) {
            throw new IllegalArgumentException("El CRM no puede consumir ni confirmar mensajes de la suscripcion del docente");
        }
        if (respaldo == null || respaldo.isBlank()) {
            if (exigirReal) {
                throw new IllegalArgumentException("Defina el topico real de respaldo de calificaciones");
            }
            respaldo = suscripcion + ".respaldo";
        }
        if (nombre(topico).equals(nombre(respaldo))) {
            throw new IllegalArgumentException("El respaldo debe usar un topico diferente al de entrada para evitar ciclos");
        }
    }

    private static String nombre(String recurso) {
        return recurso.substring(recurso.lastIndexOf('/') + 1);
    }
}
