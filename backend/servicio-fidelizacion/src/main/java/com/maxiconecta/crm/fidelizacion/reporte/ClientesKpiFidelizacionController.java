package com.maxiconecta.crm.fidelizacion.reporte;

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

/**
 * Clientes que forman el numerador de la tasa de redención (K5, SCRUM-733, SCRUM-714): los que redimieron puntos en la
 * ventana {@code [desde, hasta)}, con los puntos redimidos como {@code valor}. Misma fuente que
 * {@link KpisFidelizacionController}. Es una consulta interna de servicio-segmentacion: el Gateway deniega
 * {@code /api/fidelizacion/reportes/**}.
 */
@RestController
@RequestMapping("/api/fidelizacion/reportes/kpis")
public class ClientesKpiFidelizacionController {

    static final int MAXIMO = 10_000;

    private static final String REDENCIONES = """
            SELECT cliente_id, sum(puntos) AS valor FROM fidelizacion.movimiento_puntos
             WHERE tipo_movimiento = 'REDENCION' AND fecha_transaccion >= :desde AND fecha_transaccion < :hasta
             GROUP BY cliente_id
             ORDER BY valor DESC, cliente_id
             LIMIT :maximo
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public ClientesKpiFidelizacionController(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/{codigo}/clientes")
    public List<ClienteKpi> clientes(@PathVariable String codigo,
                                     @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                                     @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta) {
        if (!"K5".equals(codigo)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "El KPI " + codigo + " no sale de los puntos");
        }
        if (!desde.isBefore(hasta)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "desde debe ser anterior a hasta");
        }
        return jdbc.query(REDENCIONES, new MapSqlParameterSource("desde", desde).addValue("hasta", hasta)
                .addValue("maximo", MAXIMO), (r, n) -> new ClienteKpi(r.getLong("cliente_id"), r.getBigDecimal("valor")));
    }

    public record ClienteKpi(long clienteId, BigDecimal valor) {
    }
}
