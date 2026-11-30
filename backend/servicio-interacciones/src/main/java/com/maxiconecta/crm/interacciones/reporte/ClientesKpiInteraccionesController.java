package com.maxiconecta.crm.interacciones.reporte;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;

/**
 * Clientes que forman el numerador de los KPIs de atención (SCRUM-733, SCRUM-714) en una ventana {@code [desde, hasta)},
 * con las fórmulas de {@link KpisInteraccionesController}:
 * <ul>
 *   <li>K6 CSAT: los que calificaron con 4 o 5; {@code valor}, cuántas calificaciones así dejaron;</li>
 *   <li>K7 tiempo de resolución: los que tienen consultas o reclamos cerrados; {@code valor}, sus horas promedio.</li>
 * </ul>
 * Es una consulta interna de servicio-segmentacion: el Gateway deniega {@code /api/interacciones/reportes/**}.
 */
@RestController
@RequestMapping("/api/interacciones/reportes/kpis")
public class ClientesKpiInteraccionesController {

    static final int MAXIMO = 10_000;

    private static final Map<String, String> CONSULTAS = Map.of(
            "K6", """
                    SELECT cliente_id, count(*) AS valor FROM interacciones.calificacion_compra
                     WHERE puntaje >= 4 AND calificada_en >= :desde AND calificada_en < :hasta
                     GROUP BY cliente_id
                    """,
            "K7", """
                    SELECT cliente_id,
                           round(avg(extract(epoch FROM estado_actualizado_en - registrado_en) / 3600)::numeric, 2) AS valor
                      FROM interacciones.interaccion
                     WHERE tipo IN ('CONSULTA', 'RECLAMO') AND estado = 'CERRADA'
                       AND estado_actualizado_en >= :desde AND estado_actualizado_en < :hasta
                     GROUP BY cliente_id
                    """);

    private final NamedParameterJdbcTemplate jdbc;

    public ClientesKpiInteraccionesController(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/{codigo}/clientes")
    public List<ClienteKpi> clientes(@PathVariable String codigo,
                                     @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                                     @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta) {
        String consulta = CONSULTAS.get(codigo);
        if (consulta == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "El KPI " + codigo + " no sale de las interacciones");
        }
        if (!desde.isBefore(hasta)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "desde debe ser anterior a hasta");
        }
        return jdbc.query("SELECT cliente_id, valor FROM (" + consulta + ") k ORDER BY valor DESC, cliente_id LIMIT :maximo",
                new MapSqlParameterSource("desde", desde).addValue("hasta", hasta).addValue("maximo", MAXIMO),
                (r, n) -> new ClienteKpi(r.getLong("cliente_id"), r.getBigDecimal("valor")));
    }

    public record ClienteKpi(long clienteId, BigDecimal valor) {
    }
}
