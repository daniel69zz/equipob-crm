package com.maxiconecta.crm.fidelizacion.reporte;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;

/**
 * Puntos emitidos y redimidos en una ventana, para la tasa de redención (K5) del cálculo diario de KPIs
 * (SCRUM-636, SCRUM-634). Emitidos son las acumulaciones y redimidos las redenciones, por la fecha de la
 * transacción. Es una consulta interna: el Gateway deniega {@code /api/fidelizacion/reportes/**}.
 */
@RestController
@RequestMapping("/api/fidelizacion/reportes")
public class KpisFidelizacionController {

    private static final String PUNTOS = """
            SELECT coalesce(sum(puntos) FILTER (WHERE tipo_movimiento = 'ACUMULACION'), 0) AS emitidos,
                   coalesce(sum(puntos) FILTER (WHERE tipo_movimiento = 'REDENCION'), 0) AS redimidos
              FROM fidelizacion.movimiento_puntos
             WHERE fecha_transaccion >= :desde AND fecha_transaccion < :hasta
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public KpisFidelizacionController(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/kpis")
    public KpisFidelizacion kpis(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                                 @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta) {
        if (!desde.isBefore(hasta)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "desde debe ser anterior a hasta");
        }
        return jdbc.queryForObject(PUNTOS, new MapSqlParameterSource("desde", desde).addValue("hasta", hasta),
                (fila, i) -> new KpisFidelizacion(fila.getLong("emitidos"), fila.getLong("redimidos")));
    }

    public record KpisFidelizacion(long puntosEmitidos, long puntosRedimidos) {
    }
}
