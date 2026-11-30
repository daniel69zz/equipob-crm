package com.maxiconecta.crm.comportamiento.reporte;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * Numeradores y denominadores de los KPIs que salen de las compras y del riesgo de abandono (SCRUM-636,
 * docs/segmentacion/kpis.md): retención (K1), riesgo de abandono (K2), ticket promedio (K3) y valor por
 * cliente (K4). Usa la misma regla de compra vigente que el resto de los indicadores: monto total menos
 * lo revertido mayor que cero, y solo compras vinculadas a un perfil.
 */
@Component
public class BaseKpisComportamiento {

    private static final String VIGENTE = "c.id_cliente IS NOT NULL AND c.monto_total - c.monto_revertido > 0 AND " + AlcanceClientes.condicion("c.id_cliente");

    private static final String RETENIDOS = """
            SELECT count(DISTINCT c.id_cliente) FROM comportamiento.compra c
             WHERE %1$s AND c.fecha >= :desde AND c.fecha < :hasta
               AND EXISTS (SELECT 1 FROM comportamiento.compra a
                            WHERE a.id_cliente = c.id_cliente AND %2$s
                              AND a.fecha >= :anteriorDesde AND a.fecha < :desde)
            """.formatted(VIGENTE, VIGENTE.replace("c.", "a."));

    private static final String CLIENTES = """
            SELECT count(DISTINCT c.id_cliente) FROM comportamiento.compra c
             WHERE %s AND c.fecha >= :desde AND c.fecha < :hasta
            """.formatted(VIGENTE);

    private static final String COMPRAS = """
            SELECT count(*) AS compras, coalesce(sum(c.monto_total - c.monto_revertido), 0) AS monto
              FROM comportamiento.compra c
             WHERE %s AND c.fecha >= :desde AND c.fecha < :hasta
            """.formatted(VIGENTE);

    private static final String ACUMULADO = """
            SELECT count(DISTINCT c.id_cliente) AS clientes, coalesce(sum(c.monto_total - c.monto_revertido), 0) AS monto
              FROM comportamiento.compra c
             WHERE %s AND c.fecha < :hasta
            """.formatted(VIGENTE);

    private static final String RIESGO = """
            SELECT count(*) FILTER (WHERE nivel = 'ALTO' AND NOT inactivo) AS alto,
                   count(*) FILTER (WHERE NOT inactivo) AS activos
              FROM comportamiento.riesgo_abandono_cliente
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public BaseKpisComportamiento(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Datos de la ventana {@code [desde, hasta)}. La retención compara con la ventana anterior de igual
     * duración; el valor por cliente es acumulado hasta {@code hasta}; el riesgo es el último cálculo
     * nocturno (SCRUM-322).
     */
    @Transactional(readOnly = true)
    public KpisComportamiento calcular(OffsetDateTime desde, OffsetDateTime hasta) {
        return calcular(desde, hasta, new AlcanceClientes(null), false);
    }

    @Transactional(readOnly = true)
    public KpisComportamiento filtrados(OffsetDateTime desde, OffsetDateTime hasta, AlcanceClientes alcance) {
        return calcular(desde, hasta, alcance, true);
    }

    private KpisComportamiento calcular(OffsetDateTime desde, OffsetDateTime hasta, AlcanceClientes alcance, boolean porPeriodo) {
        OffsetDateTime anteriorDesde = desde.minus(Duration.between(desde, hasta));
        MapSqlParameterSource ventana = new MapSqlParameterSource("desde", desde).addValue("hasta", hasta)
                .addValue("anteriorDesde", anteriorDesde);
        MapSqlParameterSource anterior = new MapSqlParameterSource("desde", anteriorDesde).addValue("hasta", desde);

        alcance.parametros(ventana);
        alcance.parametros(anterior);
        long retenidos = jdbc.queryForObject(RETENIDOS, ventana, Long.class);
        long base = jdbc.queryForObject(CLIENTES, anterior, Long.class);
        Fraccion riesgo = jdbc.queryForObject(RIESGO + " WHERE " + AlcanceClientes.condicion("cliente_id")
                + (porPeriodo ? " AND EXISTS (SELECT 1 FROM comportamiento.compra c WHERE c.id_cliente = cliente_id "
                + "AND c.monto_total - c.monto_revertido > 0 AND c.fecha >= :desde AND c.fecha < :hasta)" : ""), ventana, (fila, i) ->
                new Fraccion(BigDecimal.valueOf(fila.getLong("alto")), BigDecimal.valueOf(fila.getLong("activos"))));
        Fraccion ticket = jdbc.queryForObject(COMPRAS, ventana, (fila, i) ->
                new Fraccion(fila.getBigDecimal("monto"), BigDecimal.valueOf(fila.getLong("compras"))));
        Fraccion valor = jdbc.queryForObject(ACUMULADO, ventana, (fila, i) ->
                new Fraccion(fila.getBigDecimal("monto"), BigDecimal.valueOf(fila.getLong("clientes"))));
        return new KpisComportamiento(
                new Fraccion(BigDecimal.valueOf(retenidos), BigDecimal.valueOf(base)), riesgo, ticket, valor);
    }

    /** Numerador y denominador de un KPI; el cálculo del valor lo hace servicio-segmentacion. */
    public record Fraccion(BigDecimal numerador, BigDecimal denominador) {
    }

    public record KpisComportamiento(Fraccion retencion, Fraccion riesgoAbandono, Fraccion ticketPromedio,
                                     Fraccion valorPorCliente) {
    }
}
