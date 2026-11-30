package com.maxiconecta.crm.interacciones.reporte;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Datos del dashboard de atención (SCRUM-686 a SCRUM-688, SCRUM-664) de una ventana {@code [desde, hasta)}:
 * <ul>
 *   <li>CSAT: calificaciones de 4 y 5 entre las calificaciones RIO-CRM-07 recibidas (criterio 1, SCRUM-687);</li>
 *   <li>tiempo de resolución: consultas y reclamos cerrados y la suma de sus horas desde el registro hasta el cierre
 *       (criterio 2, SCRUM-686), con los reclamos creados por una calificación baja, que son interacciones como las
 *       demás (criterio 4), contados también aparte;</li>
 *   <li>carga actual: consultas y reclamos abiertos o en proceso por agente responsable y por tipo (criterio 3).</li>
 * </ul>
 * Las mismas fórmulas que K6 y K7 ({@link KpisInteraccionesController}). Es una consulta interna de
 * servicio-segmentacion: el Gateway deniega {@code /api/interacciones/reportes/**} a los usuarios.
 */
@RestController
@RequestMapping("/api/interacciones/reportes")
public class DashboardAtencionController {

    private static final String SATISFACCION = """
            SELECT count(*) FILTER (WHERE puntaje >= 4) AS satisfechas, count(*) AS calificaciones
              FROM interacciones.calificacion_compra
             WHERE %s AND calificada_en >= :desde AND calificada_en < :hasta
            """.formatted(AlcanceClientes.condicion("cliente_id"));

    private static final String RESOLUCION = """
            SELECT count(*) AS cerradas,
                   coalesce(sum(extract(epoch FROM i.estado_actualizado_en - i.registrado_en)) / 3600, 0) AS horas,
                   count(c.id) AS por_calificacion
              FROM interacciones.interaccion i
              LEFT JOIN interacciones.calificacion_compra c ON c.interaccion_id = i.id
             WHERE i.tipo IN ('CONSULTA', 'RECLAMO') AND i.estado = 'CERRADA'
               AND %s AND i.estado_actualizado_en >= :desde AND i.estado_actualizado_en < :hasta
            """.formatted(AlcanceClientes.condicion("i.cliente_id"));

    private static final String CARGA = """
            SELECT responsable, tipo,
                   count(*) FILTER (WHERE estado = 'ABIERTA') AS abiertas,
                   count(*) FILTER (WHERE estado = 'EN_PROCESO') AS en_proceso
              FROM interacciones.interaccion
             WHERE tipo IN ('CONSULTA', 'RECLAMO') AND estado IN ('ABIERTA', 'EN_PROCESO') AND %s
             GROUP BY responsable, tipo
             ORDER BY responsable NULLS LAST, tipo
            """.formatted(AlcanceClientes.condicion("cliente_id"));

    private final NamedParameterJdbcTemplate jdbc;

    public DashboardAtencionController(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/dashboard-atencion")
    @Transactional(readOnly = true)
    public DatosAtencion datos(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                               @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta) {
        return consultar(desde, hasta, new AlcanceClientes(null), false);
    }

    @PostMapping("/dashboard-atencion")
    @Transactional(readOnly = true)
    public DatosAtencion filtrados(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                                   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta,
                                   @RequestBody AlcanceClientes alcance) {
        return consultar(desde, hasta, alcance, true);
    }

    private DatosAtencion consultar(OffsetDateTime desde, OffsetDateTime hasta, AlcanceClientes alcance, boolean porPeriodo) {
        if (!desde.isBefore(hasta)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "desde debe ser anterior a hasta");
        }
        MapSqlParameterSource ventana = alcance.parametros(new MapSqlParameterSource("desde", desde).addValue("hasta", hasta));
        DatosAtencion.Satisfaccion satisfaccion = jdbc.queryForObject(SATISFACCION, ventana, (r, n) ->
                new DatosAtencion.Satisfaccion(r.getLong("satisfechas"), r.getLong("calificaciones")));
        DatosAtencion.Resolucion resolucion = jdbc.queryForObject(RESOLUCION, ventana, (r, n) ->
                new DatosAtencion.Resolucion(r.getLong("cerradas"), r.getBigDecimal("horas"),
                        r.getLong("por_calificacion")));
        List<DatosAtencion.Carga> carga = jdbc.query(CARGA.replace("GROUP BY", porPeriodo ? "AND registrado_en >= :desde AND registrado_en < :hasta GROUP BY" : "GROUP BY"), ventana, (r, n) -> new DatosAtencion.Carga(r.getString("responsable"),
                r.getString("tipo"), r.getLong("abiertas"), r.getLong("en_proceso")));
        return new DatosAtencion(satisfaccion, resolucion, carga);
    }

    /** {@code carga}: una fila por agente y tipo; {@code responsable} nulo son las interacciones sin asignar. */
    public record DatosAtencion(Satisfaccion satisfaccion, Resolucion resolucion, List<Carga> carga) {

        public record Satisfaccion(long satisfechas, long calificaciones) {
        }

        /** {@code porCalificacion}: de las cerradas, los reclamos creados por una calificación baja. */
        public record Resolucion(long cerradas, BigDecimal horas, long porCalificacion) {
        }

        public record Carga(String responsable, String tipo, long abiertas, long enProceso) {
        }
    }
}
