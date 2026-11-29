package com.maxiconecta.crm.interacciones.calificacion;

import java.time.OffsetDateTime;

/**
 * Calificación post-compra RIO-CRM-07 ya validada (SCRUM-646,
 * docs/contratos-eventos/RIO-CRM-07-calificacion-compra.md). {@code comentario} es nulo si no vino o vino vacío.
 */
public record EventoCalificacion(String idEvento, String idCompra, String idCliente, int puntaje, String comentario,
                                 OffsetDateTime fecha) {

    /** Una calificación de 1 o 2 crea un reclamo automático (SCRUM-647). */
    public static final int PUNTAJE_MAXIMO_RECLAMO = 2;

    public boolean esBaja() {
        return puntaje <= PUNTAJE_MAXIMO_RECLAMO;
    }
}
