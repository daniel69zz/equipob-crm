package com.maxiconecta.crm.comportamiento.reporte;

import com.maxiconecta.crm.comportamiento.compra.AgregadoConsumoCategorias;
import com.maxiconecta.crm.comportamiento.compra.AgregadoConsumoCategorias.ConsumoEnRango;
import com.maxiconecta.crm.comportamiento.indicador.CategoriaConsumida;
import com.maxiconecta.crm.comportamiento.indicador.RankingCategorias;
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
 * Datos del dashboard comercial (SCRUM-674, SCRUM-662) de una ventana {@code [desde, hasta)}, con la regla de compra
 * vigente de los KPIs (monto total menos lo revertido mayor que cero, solo compras vinculadas a un perfil), así que
 * las anuladas no cuentan (criterio 3):
 * <ul>
 *   <li>compras, monto y clientes de la ventana, para el ticket promedio (K3) y la frecuencia;</li>
 *   <li>monto y clientes acumulados hasta {@code hasta}, para el valor promedio por cliente (K4);</li>
 *   <li>ventas por categoría de mayor a menor, descontando lo devuelto (el ranking de SCRUM-18 y SCRUM-58);</li>
 *   <li>los 10 clientes de mayor valor de la ventana.</li>
 * </ul>
 * Es una consulta interna de servicio-segmentacion: el Gateway la deniega a los usuarios.
 */
@RestController
@RequestMapping("/api/comportamiento/reportes")
public class DashboardComercialController {

    static final int CLIENTES_TOP = 10;
    private static final String VIGENTE = "c.id_cliente IS NOT NULL AND c.monto_total - c.monto_revertido > 0 AND " + AlcanceClientes.condicion("c.id_cliente");

    private static final String VENTANA = """
            SELECT count(*) AS compras, coalesce(sum(c.monto_total - c.monto_revertido), 0) AS monto,
                   count(DISTINCT c.id_cliente) AS clientes
              FROM comportamiento.compra c
             WHERE %s AND c.fecha >= :desde AND c.fecha < :hasta
            """.formatted(VIGENTE);

    private static final String ACUMULADO = """
            SELECT count(DISTINCT c.id_cliente) AS clientes, coalesce(sum(c.monto_total - c.monto_revertido), 0) AS monto
              FROM comportamiento.compra c
             WHERE %s AND c.fecha < :hasta
            """.formatted(VIGENTE);

    private static final String TOP = """
            SELECT c.id_cliente, count(*) AS compras, sum(c.monto_total - c.monto_revertido) AS monto
              FROM comportamiento.compra c
             WHERE %s AND c.fecha >= :desde AND c.fecha < :hasta
             GROUP BY c.id_cliente
             ORDER BY monto DESC, c.id_cliente
             LIMIT :limite
            """.formatted(VIGENTE);

    private final NamedParameterJdbcTemplate jdbc;
    private final AgregadoConsumoCategorias categorias;

    public DashboardComercialController(NamedParameterJdbcTemplate jdbc, AgregadoConsumoCategorias categorias) {
        this.jdbc = jdbc;
        this.categorias = categorias;
    }

    @GetMapping("/dashboard-comercial")
    @Transactional(readOnly = true)
    public DatosComercial datos(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                                @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta) {
        return filtrados(desde, hasta, new AlcanceClientes(null));
    }

    @PostMapping("/dashboard-comercial")
    @Transactional(readOnly = true)
    public DatosComercial filtrados(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                                    @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta,
                                    @RequestBody AlcanceClientes alcance) {
        if (!desde.isBefore(hasta)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "desde debe ser anterior a hasta");
        }
        MapSqlParameterSource ventana = new MapSqlParameterSource("desde", desde).addValue("hasta", hasta)
                .addValue("limite", CLIENTES_TOP);
        alcance.parametros(ventana);
        Ventana datos = jdbc.queryForObject(VENTANA, ventana, (r, n) -> new Ventana(r.getLong("compras"),
                r.getBigDecimal("monto"), r.getLong("clientes")));
        Acumulado acumulado = jdbc.queryForObject(ACUMULADO, ventana, (r, n) -> new Acumulado(r.getBigDecimal("monto"),
                r.getLong("clientes")));
        List<ClienteValor> top = jdbc.query(TOP, ventana, (r, n) -> new ClienteValor(r.getLong("id_cliente"),
                r.getLong("compras"), r.getBigDecimal("monto")));
        ConsumoEnRango consumo = alcance.clientes() == null ? categorias.consumirVinculadas(desde, hasta)
                : categorias.consumirPerfiles(alcance.clientes(), desde, hasta);
        List<CategoriaConsumida> ranking = RankingCategorias.calcular(consumo.compradas(), consumo.devueltas());
        return new DatosComercial(datos, acumulado, ranking.stream()
                .map(c -> new VentaCategoria(c.categoria(), c.compras(), c.monto(), c.sinCategoria())).toList(),
                top, consumo.comprasAnuladas());
    }

    public record Ventana(long compras, BigDecimal monto, long clientes) {
    }

    public record Acumulado(BigDecimal monto, long clientes) {
    }

    public record VentaCategoria(String categoria, long compras, BigDecimal monto, boolean sinCategoria) {
    }

    public record ClienteValor(long clienteId, long compras, BigDecimal monto) {
    }

    /** {@code comprasAnuladas}: las de la ventana que quedaron fuera por anuladas. */
    public record DatosComercial(Ventana ventana, Acumulado acumulado, List<VentaCategoria> categorias,
                                 List<ClienteValor> clientesTop, long comprasAnuladas) {
    }
}
