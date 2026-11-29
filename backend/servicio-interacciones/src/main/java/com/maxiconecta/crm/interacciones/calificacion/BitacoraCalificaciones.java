package com.maxiconecta.crm.interacciones.calificacion;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Bitácora de los eventos RIO-CRM-07 ({@code interacciones.evento_calificacion}, SCRUM-645): una fila por entrega
 * con el mensaje original y su resultado. Cada escritura se confirma sola, así que el resultado queda aunque el
 * procesamiento falle después.
 */
@Repository
public class BitacoraCalificaciones {

    public enum Estado { RECIBIDO, PROCESADO, FALLIDO, DESCARTADO }

    private static final int LARGO_CAUSA = 500;

    private final JdbcTemplate jdbc;

    public BitacoraCalificaciones(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long recibido(String contenido) {
        return jdbc.queryForObject("INSERT INTO interacciones.evento_calificacion (contenido, estado) "
                + "VALUES (?, 'RECIBIDO') RETURNING id", Long.class, contenido);
    }

    /** Entrega nueva de un reproceso pedido por el administrador (SCRUM-713). */
    public long reproceso(long fallida, String contenido, String usuario) {
        return jdbc.queryForObject("INSERT INTO interacciones.evento_calificacion (contenido, estado, reproceso_de, "
                + "reprocesado_por) VALUES (?, 'RECIBIDO', ?, ?) RETURNING id", Long.class, contenido, fallida, usuario);
    }

    public void identificar(long id, String idEvento, String idCompra) {
        jdbc.update("UPDATE interacciones.evento_calificacion SET id_evento = ?, id_compra = ? WHERE id = ?",
                idEvento, idCompra, id);
    }

    /** Si otra entrega del mismo {@code idEvento} ya quedó procesada. */
    public boolean yaProcesado(String idEvento, long distintoDe) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM interacciones.evento_calificacion "
                + "WHERE id_evento = ? AND estado = 'PROCESADO' AND id <> ?)", Boolean.class, idEvento, distintoDe));
    }

    /**
     * Número de intento de esta entrega fallida: las entregas fallidas del mismo {@code idEvento} desde el último
     * reproceso o paso a mensajes muertos, incluida esta (SCRUM-712). Sin {@code idEvento}, es el primero.
     */
    public int intento(long id) {
        Integer intento = jdbc.queryForObject("""
                SELECT count(*) FROM interacciones.evento_calificacion o, interacciones.evento_calificacion e
                WHERE e.id = ? AND o.id_evento = e.id_evento AND o.id <= e.id AND o.estado = 'FALLIDO'
                  AND o.reproceso_de IS NULL AND o.muerto_en IS NULL
                  AND o.id > coalesce((SELECT max(c.id) FROM interacciones.evento_calificacion c
                      WHERE c.id_evento = e.id_evento AND c.id < e.id
                        AND (c.muerto_en IS NOT NULL OR c.reproceso_de IS NOT NULL)), 0)
                """, Integer.class, id);
        return intento == null || intento == 0 ? 1 : intento;
    }

    /** La entrega pasa a mensajes muertos (SCRUM-725): ya no se reintenta y su causa es el motivo. */
    public void enviarAMuertos(long id) {
        jdbc.update("UPDATE interacciones.evento_calificacion SET muerto_en = coalesce(muerto_en, now()) WHERE id = ?",
                id);
    }

    public void marcar(long id, Estado estado, String causa) {
        String recortada = causa == null || causa.length() <= LARGO_CAUSA ? causa : causa.substring(0, LARGO_CAUSA);
        jdbc.update("UPDATE interacciones.evento_calificacion SET estado = ?, causa = ?, procesado_en = now() WHERE id = ?",
                estado.name(), recortada, id);
    }
}
