package com.maxiconecta.crm.interacciones.calificacion;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;

/** Calificaciones post-compra guardadas ({@code interacciones.calificacion_compra}, SCRUM-645). */
@Repository
public class RegistroCalificaciones {

    private final JdbcTemplate jdbc;

    public RegistroCalificaciones(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean compraCalificada(String idCompra) {
        return Boolean.TRUE.equals(jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM interacciones.calificacion_compra "
                + "WHERE id_compra_origen = ?)", Boolean.class, idCompra));
    }

    public long guardar(long clienteId, EventoCalificacion evento, long idEventoBitacora) {
        return jdbc.queryForObject("INSERT INTO interacciones.calificacion_compra (id_compra_origen, id_cliente_origen, "
                        + "cliente_id, puntaje, comentario, calificada_en, id_evento_calificacion) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?) RETURNING id", Long.class, evento.idCompra(), evento.idCliente(),
                clienteId, evento.puntaje(), evento.comentario(), evento.fecha(), idEventoBitacora);
    }

    public void asociarReclamo(long id, long interaccionId) {
        jdbc.update("UPDATE interacciones.calificacion_compra SET interaccion_id = ? WHERE id = ?", interaccionId, id);
    }

    /** Las calificaciones del cliente, de la más reciente a la más antigua. */
    public List<Calificacion> delCliente(long clienteId, int limite) {
        return jdbc.query("SELECT id_compra_origen, puntaje, comentario, calificada_en, interaccion_id "
                        + "FROM interacciones.calificacion_compra WHERE cliente_id = ? "
                        + "ORDER BY calificada_en DESC, id DESC LIMIT ?",
                (fila, i) -> new Calificacion(fila.getString("id_compra_origen"), fila.getInt("puntaje"),
                        fila.getString("comentario"), fila.getObject("calificada_en", OffsetDateTime.class),
                        (Long) fila.getObject("interaccion_id")),
                clienteId, limite);
    }

    /** Una calificación de la ficha del cliente; {@code reclamoId} es el reclamo creado si fue baja. */
    public record Calificacion(String idCompra, int puntaje, String comentario, OffsetDateTime calificadaEn,
                               Long reclamoId) {
    }
}
