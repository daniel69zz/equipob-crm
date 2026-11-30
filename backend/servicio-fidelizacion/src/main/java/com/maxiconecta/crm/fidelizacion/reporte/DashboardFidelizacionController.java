package com.maxiconecta.crm.fidelizacion.reporte;

import com.maxiconecta.crm.fidelizacion.puntos.SaldoPuntosRepository;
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

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DateTimeException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/**
 * Movimientos de puntos por mes y tipo (SCRUM-680) y clientes por nivel, para el dashboard de fidelización que arma
 * servicio-segmentacion (SCRUM-681, SCRUM-663), de una ventana {@code [desde, hasta)}:
 * <ul>
 *   <li>{@code totales} y {@code meses}: puntos emitidos (acumulaciones), redimidos, revertidos y caducados, por la
 *       fecha de la transacción y, en {@code meses}, por el mes en la {@code zona} del CRM (criterios 1 y 2);</li>
 *   <li>los ajustes manuales aparte, sumados y restados por separado: no son emisión ni redención (criterio 4);</li>
 *   <li>{@code niveles}: clientes con saldo de puntos en cada nivel hoy (criterio 3), como el reporte de
 *       distribución ({@link DistribucionNivelesController}).</li>
 * </ul>
 * Emitidos y redimidos con la misma regla que K5 ({@link KpisFidelizacionController}). Es una consulta interna: el
 * Gateway deniega {@code /api/fidelizacion/reportes/**}.
 */
@RestController
@RequestMapping("/api/fidelizacion/reportes")
public class DashboardFidelizacionController {

    private static final String COLUMNAS = """
            coalesce(sum(puntos) FILTER (WHERE tipo_movimiento = 'ACUMULACION'), 0) AS emitidos,
            coalesce(sum(puntos) FILTER (WHERE tipo_movimiento = 'REDENCION'), 0) AS redimidos,
            coalesce(sum(puntos) FILTER (WHERE tipo_movimiento = 'REVERSA'), 0) AS revertidos,
            coalesce(sum(puntos) FILTER (WHERE tipo_movimiento = 'CADUCIDAD'), 0) AS caducados,
            coalesce(sum(variacion_ajuste) FILTER (WHERE variacion_ajuste > 0), 0) AS ajustes_sumados,
            coalesce(-sum(variacion_ajuste) FILTER (WHERE variacion_ajuste < 0), 0) AS ajustes_restados,
            count(*) FILTER (WHERE tipo_movimiento = 'AJUSTE') AS ajustes
            """;

    private static final String TOTALES = "SELECT " + COLUMNAS + """
              FROM fidelizacion.movimiento_puntos
             WHERE """ + AlcanceClientes.condicion("cliente_id") + """
               AND fecha_transaccion >= :desde AND fecha_transaccion < :hasta
            """;

    private static final String MESES = "SELECT to_char(fecha_transaccion AT TIME ZONE :zona, 'YYYY-MM') AS mes, "
            + COLUMNAS + """
              FROM fidelizacion.movimiento_puntos
             WHERE """ + AlcanceClientes.condicion("cliente_id") + """
               AND fecha_transaccion >= :desde AND fecha_transaccion < :hasta
             GROUP BY mes
             ORDER BY mes
            """;

    private final NamedParameterJdbcTemplate jdbc;
    private final SaldoPuntosRepository saldos;

    public DashboardFidelizacionController(NamedParameterJdbcTemplate jdbc, SaldoPuntosRepository saldos) {
        this.jdbc = jdbc;
        this.saldos = saldos;
    }

    @GetMapping("/dashboard-fidelizacion")
    @Transactional(readOnly = true)
    public DatosFidelizacion datos(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                                   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta,
                                   @RequestParam(defaultValue = "America/La_Paz") String zona) {
        return consultar(desde, hasta, zona, new AlcanceClientes(null), false);
    }

    @PostMapping("/dashboard-fidelizacion")
    @Transactional(readOnly = true)
    public DatosFidelizacion filtrados(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                                       @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta,
                                       @RequestParam(defaultValue = "America/La_Paz") String zona,
                                       @RequestBody AlcanceClientes alcance) {
        return consultar(desde, hasta, zona, alcance, true);
    }

    private DatosFidelizacion consultar(OffsetDateTime desde, OffsetDateTime hasta, String zona,
                                        AlcanceClientes alcance, boolean porPeriodo) {
        if (!desde.isBefore(hasta)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "desde debe ser anterior a hasta");
        }
        MapSqlParameterSource ventana = new MapSqlParameterSource("desde", desde).addValue("hasta", hasta)
                .addValue("zona", zonaValida(zona));
        alcance.parametros(ventana);
        Movimientos totales = jdbc.queryForObject(TOTALES, ventana, (r, n) -> movimientos(r));
        List<Mes> meses = jdbc.query(MESES, ventana, (r, n) -> new Mes(r.getString("mes"), movimientos(r)));
        List<DistribucionNiveles.Conteo> niveles = !porPeriodo ? saldos.contarPorNivel().stream().sorted(DistribucionNiveles.POR_NIVEL)
                .map(c -> new DistribucionNiveles.Conteo(c.getNivel(), c.getClientes())).toList() : jdbc.query(
                "SELECT nivel, count(*) AS clientes FROM fidelizacion.saldo_puntos WHERE "
                + AlcanceClientes.condicion("cliente_id")
                + " AND EXISTS (SELECT 1 FROM fidelizacion.movimiento_puntos m WHERE m.cliente_id = saldo_puntos.cliente_id "
                + "AND m.fecha_transaccion >= :desde AND m.fecha_transaccion < :hasta) GROUP BY nivel",
                ventana, (r, n) -> new DistribucionNiveles.Conteo(r.getString("nivel"), r.getLong("clientes")));
        return new DatosFidelizacion(totales, meses, niveles);
    }

    private static String zonaValida(String zona) {
        try {
            return ZoneId.of(zona).getId();
        } catch (DateTimeException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "zona no es una zona horaria válida");
        }
    }

    private static Movimientos movimientos(ResultSet r) throws SQLException {
        return new Movimientos(r.getLong("emitidos"), r.getLong("redimidos"), r.getLong("revertidos"),
                r.getLong("caducados"), new Ajustes(r.getLong("ajustes"), r.getLong("ajustes_sumados"),
                r.getLong("ajustes_restados")));
    }

    /** {@code niveles}: {@code nivel} nulo son los clientes con puntos que no alcanzan el umbral más bajo. */
    public record DatosFidelizacion(Movimientos totales, List<Mes> meses, List<DistribucionNiveles.Conteo> niveles) {
    }

    /** {@code mes}: {@code AAAA-MM}; solo vienen los meses con movimientos. */
    public record Mes(String mes, Movimientos movimientos) {
    }

    public record Movimientos(long emitidos, long redimidos, long revertidos, long caducados, Ajustes ajustes) {
    }

    /** Ajustes manuales (SCRUM-51): cuántos hubo y los puntos que sumaron y restaron, en positivo. */
    public record Ajustes(long cantidad, long sumados, long restados) {
    }
}
