package com.maxiconecta.crm.comportamiento.reporte;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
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
 * Clientes que forman el numerador de los KPIs de compras (SCRUM-733, SCRUM-714) en una ventana {@code [desde, hasta)},
 * con la misma regla que {@link BaseKpisComportamiento}: compras vigentes vinculadas a un perfil.
 * <ul>
 *   <li>K1 retención: los que compraron en la ventana y también en la anterior de igual duración; {@code valor}, su
 *       monto en la ventana;</li>
 *   <li>K2 riesgo de abandono: los de riesgo alto que no están inactivos; {@code valor}, su puntaje;</li>
 *   <li>K3 ticket promedio: los que compraron en la ventana; {@code valor}, su monto;</li>
 *   <li>K4 valor por cliente: los que compraron hasta el cierre; {@code valor}, su monto acumulado.</li>
 * </ul>
 * Es una consulta interna de servicio-segmentacion, que filtra por segmento y pagina: el Gateway la deniega.
 */
@RestController
@RequestMapping("/api/comportamiento/reportes/kpis")
public class ClientesKpiController {

    static final int MAXIMO = 10_000;
    private static final String VIGENTE = "c.id_cliente IS NOT NULL AND c.monto_total - c.monto_revertido > 0";

    private static final Map<String, String> CONSULTAS = Map.of(
            "K1", """
                    SELECT c.id_cliente AS cliente_id, sum(c.monto_total - c.monto_revertido) AS valor
                      FROM comportamiento.compra c
                     WHERE %1$s AND c.fecha >= :desde AND c.fecha < :hasta
                       AND EXISTS (SELECT 1 FROM comportamiento.compra a
                                    WHERE a.id_cliente = c.id_cliente AND %2$s
                                      AND a.fecha >= :anteriorDesde AND a.fecha < :desde)
                     GROUP BY c.id_cliente
                    """.formatted(VIGENTE, VIGENTE.replace("c.", "a.")),
            "K2", """
                    SELECT cliente_id, puntaje AS valor FROM comportamiento.riesgo_abandono_cliente
                     WHERE nivel = 'ALTO' AND NOT inactivo
                    """,
            "K3", """
                    SELECT c.id_cliente AS cliente_id, sum(c.monto_total - c.monto_revertido) AS valor
                      FROM comportamiento.compra c
                     WHERE %s AND c.fecha >= :desde AND c.fecha < :hasta
                     GROUP BY c.id_cliente
                    """.formatted(VIGENTE),
            "K4", """
                    SELECT c.id_cliente AS cliente_id, sum(c.monto_total - c.monto_revertido) AS valor
                      FROM comportamiento.compra c
                     WHERE %s AND c.fecha < :hasta
                     GROUP BY c.id_cliente
                    """.formatted(VIGENTE));

    private final NamedParameterJdbcTemplate jdbc;

    public ClientesKpiController(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/{codigo}/clientes")
    @Transactional(readOnly = true)
    public List<ClienteKpi> clientes(@PathVariable String codigo,
                                     @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                                     @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta,
                                     @RequestParam(defaultValue = "false") boolean soloClientesDelPeriodo) {
        String consulta = CONSULTAS.get(codigo);
        if (consulta == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "El KPI " + codigo + " no sale de las compras");
        }
        if (!desde.isBefore(hasta)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "desde debe ser anterior a hasta");
        }
        if ("K2".equals(codigo) && soloClientesDelPeriodo) {
            consulta += " AND EXISTS (SELECT 1 FROM comportamiento.compra c WHERE c.id_cliente = riesgo_abandono_cliente.cliente_id "
                    + "AND c.monto_total - c.monto_revertido > 0 AND c.fecha >= :desde AND c.fecha < :hasta)";
        }
        MapSqlParameterSource ventana = new MapSqlParameterSource("desde", desde).addValue("hasta", hasta)
                .addValue("anteriorDesde", desde.minus(java.time.Duration.between(desde, hasta)))
                .addValue("maximo", MAXIMO);
        return jdbc.query("SELECT cliente_id, valor FROM (" + consulta + ") k ORDER BY valor DESC, cliente_id LIMIT :maximo",
                ventana, (r, n) -> new ClienteKpi(r.getLong("cliente_id"), r.getBigDecimal("valor")));
    }

    /** Un cliente del numerador con el valor que aporta. */
    public record ClienteKpi(long clienteId, BigDecimal valor) {
    }
}
