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

    public void marcar(long id, Estado estado, String causa) {
        String recortada = causa == null || causa.length() <= LARGO_CAUSA ? causa : causa.substring(0, LARGO_CAUSA);
        jdbc.update("UPDATE interacciones.evento_calificacion SET estado = ?, causa = ?, procesado_en = now() WHERE id = ?",
                estado.name(), recortada, id);
    }
}
