package com.maxiconecta.crm.interacciones.monitoreo;

import com.maxiconecta.crm.interacciones.calificacion.IngestaCalificaciones;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * Métricas de la bitácora de RIO-CRM-07 ({@code interacciones.evento_calificacion}) para el panel de monitoreo de la
 * integración (SCRUM-729, SCRUM-713). Cuenta las entregas recibidas en un día de la zona del CRM:
 * <ul>
 *   <li><b>procesados</b> y <b>descartados</b> (duplicados);</li>
 *   <li><b>fallidos</b>: errores transitorios que el broker reintenta y que aún no se resolvieron;</li>
 *   <li><b>mensajesMuertos</b>: eventos rechazados sin reintentos, que pasaron al respaldo (SCRUM-648) y siguen sin
 *       reprocesar. SCRUM-712 agregará los que agoten los reintentos.</li>
 * </ul>
 * Una entrega fallida queda resuelta si otra entrega del mismo {@code idEvento} se procesó o descartó, o si el
 * administrador la reprocesó.
 */
@Service
public class MonitoreoCalificaciones {

    /** Horas sin recibir eventos RIO-CRM-07 tras las que el panel advierte (criterio 2). */
    static final int HORAS_SIN_EVENTOS = 24;

    private static final String TRANSITORIO = "causa LIKE '" + IngestaCalificaciones.CAUSA_TRANSITORIA.replace("'", "''")
            + "%'";
    private static final String PENDIENTE = "e.estado = 'FALLIDO' "
            + "AND NOT EXISTS (SELECT 1 FROM interacciones.evento_calificacion r WHERE r.reproceso_de = e.id) "
            + "AND (e.id_evento IS NULL OR NOT EXISTS (SELECT 1 FROM interacciones.evento_calificacion o "
            + "WHERE o.id_evento = e.id_evento AND o.id > e.id AND o.estado IN ('PROCESADO', 'DESCARTADO')))";
    private static final String COLUMNAS = "e.id, e.id_evento, e.id_compra, e.estado, e.causa, e.recibido_en, "
            + "e.procesado_en, e.reproceso_de, e.reprocesado_por, " + PENDIENTE + " AS pendiente, e." + TRANSITORIO
            + " AS transitorio";

    private final JdbcTemplate jdbc;
    private final ZoneId zona;

    public MonitoreoCalificaciones(JdbcTemplate jdbc, @Value("${crm.monitoreo.zona:America/La_Paz}") String zona) {
        this.jdbc = jdbc;
        this.zona = ZoneId.of(zona);
    }

    public LocalDate hoy() {
        return LocalDate.now(zona);
    }

    public Resumen resumen(LocalDate dia) {
        OffsetDateTime desde = inicio(dia);
        OffsetDateTime hasta = inicio(dia.plusDays(1));
        Resumen.Conteos conteos = jdbc.queryForObject("SELECT count(*) AS recibidos, "
                + "count(*) FILTER (WHERE e.estado = 'PROCESADO') AS procesados, "
                + "count(*) FILTER (WHERE e.estado = 'DESCARTADO') AS descartados, "
                + "count(*) FILTER (WHERE e.estado = 'RECIBIDO') AS en_curso, "
                + "count(*) FILTER (WHERE " + PENDIENTE + " AND e." + TRANSITORIO + ") AS fallidos, "
                + "count(*) FILTER (WHERE " + PENDIENTE + " AND NOT e." + TRANSITORIO + ") AS muertos "
                + "FROM interacciones.evento_calificacion e WHERE e.recibido_en >= ? AND e.recibido_en < ?",
                (r, n) -> new Resumen.Conteos(r.getLong("recibidos"), r.getLong("procesados"), r.getLong("descartados"),
                        r.getLong("en_curso"), r.getLong("fallidos"), r.getLong("muertos")), desde, hasta);
        Ultimo ultimo = jdbc.queryForObject("SELECT max(recibido_en) AS ultimo, "
                + "coalesce(max(recibido_en) < now() - make_interval(hours => ?), true) AS alerta "
                + "FROM interacciones.evento_calificacion",
                (r, n) -> new Ultimo(r.getObject("ultimo", OffsetDateTime.class), r.getBoolean("alerta")),
                HORAS_SIN_EVENTOS);
        return new Resumen(dia, conteos, ultimo.recibidoEn(), ultimo.alerta(), HORAS_SIN_EVENTOS);
    }

    /** Entregas fallidas del día aún pendientes, la más reciente primero. */
    public List<Entrega> fallidas(LocalDate dia, int limite) {
        return jdbc.query("SELECT " + COLUMNAS + " FROM interacciones.evento_calificacion e "
                + "WHERE e.recibido_en >= ? AND e.recibido_en < ? AND " + PENDIENTE
                + " ORDER BY e.recibido_en DESC, e.id DESC LIMIT ?", ENTREGA, inicio(dia), inicio(dia.plusDays(1)), limite);
    }

    public Optional<Detalle> detalle(long id) {
        return jdbc.query("SELECT " + COLUMNAS + ", e.contenido FROM interacciones.evento_calificacion e WHERE e.id = ?",
                (r, n) -> new Detalle(ENTREGA.mapRow(r, n), r.getString("contenido")), id).stream().findFirst();
    }

    private OffsetDateTime inicio(LocalDate dia) {
        return dia.atStartOfDay(zona).toOffsetDateTime();
    }

    private static final RowMapper<Entrega> ENTREGA = (r, n) -> {
        boolean pendiente = r.getBoolean("pendiente");
        String situacion = !"FALLIDO".equals(r.getString("estado")) ? null
                : !pendiente ? "RESUELTO" : r.getBoolean("transitorio") ? "REINTENTANDO" : "MENSAJE_MUERTO";
        Long reprocesoDe = r.getObject("reproceso_de", Long.class);
        return new Entrega(r.getLong("id"), r.getString("id_evento"), r.getString("id_compra"), r.getString("estado"),
                situacion, r.getString("causa"), r.getObject("recibido_en", OffsetDateTime.class),
                r.getObject("procesado_en", OffsetDateTime.class), reprocesoDe, r.getString("reprocesado_por"),
                pendiente);
    };

    private record Ultimo(OffsetDateTime recibidoEn, boolean alerta) { }

    /**
     * Conteos del día de RIO-CRM-07, la última recepción y si pasaron más de {@code horasSinEventos} sin recibir
     * ninguno (también si nunca llegó uno).
     */
    public record Resumen(LocalDate dia, Conteos conteos, OffsetDateTime ultimoRecibido, boolean sinEventosRecientes,
                          int horasSinEventos) {

        public record Conteos(long recibidos, long procesados, long descartados, long enCurso, long fallidos,
                              long mensajesMuertos) { }
    }

    /**
     * Una entrega de la bitácora. {@code situacion} solo en las fallidas: {@code REINTENTANDO} (error transitorio),
     * {@code MENSAJE_MUERTO} (rechazado sin reintentos) o {@code RESUELTO} (ya reprocesado o entregado de nuevo).
     */
    public record Entrega(long id, String idEvento, String idCompra, String estado, String situacion, String causa,
                          OffsetDateTime recibidoEn, OffsetDateTime procesadoEn, Long reprocesoDe,
                          String reprocesadoPor, boolean pendiente) { }

    /** La entrega con el mensaje original tal como llegó. */
    public record Detalle(Entrega entrega, String contenido) { }
}
