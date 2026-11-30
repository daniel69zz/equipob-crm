package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Metas y umbrales de los KPIs ({@code segmentacion.kpi_meta}, SCRUM-692). Siempre se leen junto al catálogo, así que
 * un KPI sin meta aparece igual, con la meta nula.
 */
@Repository
public class MetasKpi {

    private static final String CONSULTA = """
            SELECT d.codigo, d.nombre, d.unidad, d.sentido, m.meta, m.umbral_alerta, m.version, m.actualizado_por,
                   m.actualizado_en
              FROM segmentacion.kpi_definicion d
              LEFT JOIN segmentacion.kpi_meta m ON m.codigo = d.codigo
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public MetasKpi(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Los KPIs del catálogo, en su orden, con su meta si la tienen. */
    public List<MetaKpi> listar() {
        return jdbc.query(CONSULTA + " ORDER BY d.orden", MetasKpi::leer);
    }

    /** SCRUM-752: el KPI del catálogo con su meta, sin bloquearlo, o vacío si el código no existe. */
    public Optional<MetaKpi> buscar(String codigo) {
        return jdbc.query(CONSULTA + " WHERE d.codigo = :codigo", new MapSqlParameterSource("codigo", codigo),
                MetasKpi::leer).stream().findFirst();
    }

    /** El KPI del catálogo con su meta, o vacío si el código no existe. Bloquea la fila de la meta para cambiarla. */
    public Optional<MetaKpi> buscarParaCambiar(String codigo) {
        return jdbc.query(CONSULTA + " WHERE d.codigo = :codigo FOR UPDATE OF d",
                new MapSqlParameterSource("codigo", codigo), MetasKpi::leer).stream().findFirst();
    }

    /** Crea la meta o la reemplaza subiendo su versión. */
    public void guardar(String codigo, BigDecimal meta, BigDecimal umbral, String usuario) {
        jdbc.update("""
                INSERT INTO segmentacion.kpi_meta (codigo, meta, umbral_alerta, actualizado_por, actualizado_en)
                VALUES (:codigo, :meta, :umbral, :usuario, now())
                ON CONFLICT (codigo) DO UPDATE
                   SET meta = EXCLUDED.meta, umbral_alerta = EXCLUDED.umbral_alerta,
                       version = segmentacion.kpi_meta.version + 1,
                       actualizado_por = EXCLUDED.actualizado_por, actualizado_en = now()
                """, new MapSqlParameterSource("codigo", codigo).addValue("meta", meta).addValue("umbral", umbral)
                .addValue("usuario", usuario));
    }

    /** Quita la meta: el KPI vuelve a mostrarse en gris. */
    public boolean eliminar(String codigo) {
        return jdbc.update("DELETE FROM segmentacion.kpi_meta WHERE codigo = :codigo",
                new MapSqlParameterSource("codigo", codigo)) > 0;
    }

    private static MetaKpi leer(ResultSet fila, int i) throws SQLException {
        int version = fila.getInt("version");
        return new MetaKpi(fila.getString("codigo"), fila.getString("nombre"), fila.getString("unidad"),
                fila.getString("sentido"), fila.getBigDecimal("meta"), fila.getBigDecimal("umbral_alerta"),
                fila.wasNull() ? null : version, fila.getString("actualizado_por"),
                fila.getObject("actualizado_en", OffsetDateTime.class));
    }
}
