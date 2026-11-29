package com.maxiconecta.crm.interacciones.calificacion;

import com.maxiconecta.crm.interacciones.interaccion.AuditoriaInteracciones;
import com.maxiconecta.crm.interacciones.interaccion.Interaccion;
import com.maxiconecta.crm.interacciones.interaccion.RegistroInteracciones;
import com.maxiconecta.crm.interacciones.interaccion.RegistroInteracciones.Campos;
import org.springframework.stereotype.Component;

/**
 * Reclamo automático por una calificación baja (SCRUM-647, criterio de aceptación 3 de SCRUM-643): una calificación
 * de 1 o 2 crea una interacción {@code RECLAMO} {@code ABIERTA} del cliente, con la compra como referencia, para que
 * un agente la atienda. Queda en la auditoría de interacciones como cualquier interacción registrada, a nombre del
 * usuario de sistema {@value #USUARIO}.
 */
@Component
public class ReclamoPorCalificacion {

    public static final String USUARIO = "sistema.calificaciones";
    public static final String ROL = "SISTEMA";

    private final RegistroInteracciones interacciones;
    private final AuditoriaInteracciones auditoria;

    public ReclamoPorCalificacion(RegistroInteracciones interacciones, AuditoriaInteracciones auditoria) {
        this.interacciones = interacciones;
        this.auditoria = auditoria;
    }

    /** @return el id de la interacción creada */
    public long crear(long clienteId, EventoCalificacion calificacion) {
        String descripcion = "El cliente calificó la compra " + calificacion.idCompra() + " con " + calificacion.puntaje()
                + " de 5" + (calificacion.comentario() == null ? "." : ": «" + calificacion.comentario() + "»")
                + " Reclamo creado automáticamente para darle seguimiento.";
        Interaccion reclamo = interacciones.registrar(clienteId, new Campos("RECLAMO", "OTRO",
                "Calificación baja post-compra (" + calificacion.puntaje() + "/5)", descripcion, calificacion.idCompra()),
                USUARIO, ROL);
        auditoria.creada(reclamo);
        return reclamo.id();
    }
}
