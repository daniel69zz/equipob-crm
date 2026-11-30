package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.FotografiaKpi.Motivo;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Fotografías diarias de los KPIs ({@code segmentacion.kpi_fotografia}, SCRUM-635). Guardar es idempotente:
 * la fotografía de un KPI y un día reemplaza a la anterior, así que volver a correr el proceso el mismo día
 * no duplica nada (criterio de aceptación 2 de SCRUM-634).
 */
@Repository
public class FotografiasKpi {

    private static final String GUARDAR = """
            INSERT INTO segmentacion.kpi_fotografia
                   (fecha, codigo, valor, numerador, denominador, sin_datos, motivo, ventana_desde, ventana_hasta,
                    calculado_en)
            VALUES (:fecha, :codigo, :valor, :numerador, :denominador, :sinDatos, :motivo, :desde, :hasta, now())
            ON CONFLICT (fecha, codigo) DO UPDATE
               SET valor = EXCLUDED.valor, numerador = EXCLUDED.numerador, denominador = EXCLUDED.denominador,
                   sin_datos = EXCLUDED.sin_datos, motivo = EXCLUDED.motivo,
                   ventana_desde = EXCLUDED.ventana_desde, ventana_hasta = EXCLUDED.ventana_hasta,
                   calculado_en = now()
            """;

    private static final String SERIE = """
            SELECT f.fecha, f.codigo, f.valor, f.numerador, f.denominador, f.motivo, f.ventana_desde, f.ventana_hasta
              FROM segmentacion.kpi_fotografia f
              JOIN segmentacion.kpi_definicion d ON d.codigo = f.codigo
             WHERE f.fecha BETWEEN :desde AND :hasta
             ORDER BY d.orden, f.fecha
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public FotografiasKpi(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** SCRUM-761: serializa el cálculo nocturno y los recálculos manuales de la misma fecha. */
    public void bloquearDia(LocalDate fecha) {
        jdbc.getJdbcTemplate().query("SELECT pg_advisory_xact_lock(757, ?)",
                rs -> { }, Math.toIntExact(fecha.toEpochDay()));
    }

    /** Guarda las fotografías de un día en una sola transacción: o quedan las 7 o ninguna. */
    @Transactional
    public void guardar(List<FotografiaKpi> fotografias) {
        MapSqlParameterSource[] filas = fotografias.stream().map(f -> new MapSqlParameterSource()
                .addValue("fecha", f.fecha()).addValue("codigo", f.codigo().name())
                .addValue("valor", f.valor()).addValue("numerador", f.numerador())
                .addValue("denominador", f.denominador()).addValue("sinDatos", f.sinDatos())
                .addValue("motivo", f.motivo() == null ? null : f.motivo().name())
                .addValue("desde", f.ventanaDesde()).addValue("hasta", f.ventanaHasta()))
                .toArray(MapSqlParameterSource[]::new);
        jdbc.batchUpdate(GUARDAR, filas);
    }

    /** Fotografías de todos los KPIs entre dos fechas (ambas inclusive), por KPI y por fecha. */
    @Transactional(readOnly = true)
    public List<FotografiaKpi> entre(LocalDate desde, LocalDate hasta) {
        return jdbc.query(SERIE, new MapSqlParameterSource("desde", desde).addValue("hasta", hasta),
                FotografiasKpi::leer);
    }

    private static FotografiaKpi leer(ResultSet fila, int i) throws SQLException {
        String motivo = fila.getString("motivo");
        return new FotografiaKpi(fila.getObject("fecha", LocalDate.class), CodigoKpi.valueOf(fila.getString("codigo")),
                fila.getBigDecimal("valor"), fila.getBigDecimal("numerador"), fila.getBigDecimal("denominador"),
                motivo == null ? null : Motivo.valueOf(motivo),
                fila.getObject("ventana_desde", OffsetDateTime.class), fila.getObject("ventana_hasta", OffsetDateTime.class));
    }
}
