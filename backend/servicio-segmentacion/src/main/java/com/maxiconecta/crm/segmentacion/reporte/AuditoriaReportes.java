package com.maxiconecta.crm.segmentacion.reporte;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.maxiconecta.crm.segmentacion.kpi.MetaKpi;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Registra en la auditoría compartida de solo inserción quién generó el reporte de distribución de
 * clientes y con qué alcance (SCRUM-57, docs/seguridad/alcance-auditoria.md). Complementa el
 * registro del API Gateway, que guarda el acceso a la ruta pero no sus parámetros. El detalle no
 * lleva datos personales: solo el filtro, el tamaño de la población y si fidelización respondió.
 */
@Repository
public class AuditoriaReportes {

    static final String OPERACION = "REPORTE_DISTRIBUCION_GENERADO";
    static final String ENTIDAD = "REPORTE";
    static final String ENTIDAD_ID = "DISTRIBUCION_CLIENTES";
    static final String OPERACION_PANEL = "PANEL_INDICADORES_CONSULTADO";
    static final String ENTIDAD_ID_PANEL = "PANEL_INDICADORES";
    static final String OPERACION_KPIS = "KPIS_CONSULTADOS";
    static final String ENTIDAD_ID_KPIS = "KPIS";
    static final String OPERACION_DASHBOARD_CLIENTES = "DASHBOARD_CLIENTES_CONSULTADO";
    static final String ENTIDAD_ID_DASHBOARD_CLIENTES = "DASHBOARD_CLIENTES";
    static final String OPERACION_META_CONFIGURADA = "KPI_META_CONFIGURADA";
    static final String OPERACION_META_ELIMINADA = "KPI_META_ELIMINADA";
    static final String ENTIDAD_META = "KPI_META";

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;

    public AuditoriaReportes(JdbcTemplate jdbc, ObjectMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    /**
     * Se llama antes de responder: si el registro falla, el reporte falla y los datos no se muestran,
     * igual que en el listado de clientes por segmento.
     */
    public void registrar(String usuario, FiltroReporte filtro, long total, boolean fidelizacionDisponible) {
        ObjectNode detalle = json.createObjectNode();
        detalle.put("segmento", filtro.segmento());
        detalle.put("nivelConsumo", filtro.nivelConsumoNombre());
        detalle.put("total", total);
        detalle.put("sinDatos", total == 0);
        detalle.put("fidelizacionDisponible", fidelizacionDisponible);
        jdbc.update("""
                INSERT INTO auditoria.evento(usuario, operacion, entidad, entidad_id, detalle)
                VALUES (?, ?, ?, ?, ?)
                """, usuario, OPERACION, ENTIDAD, ENTIDAD_ID, detalle.toString());
    }

    /** SCRUM-59: cada consulta del panel de indicadores, con qué servicios respondieron. Sin datos personales. */
    public void registrarPanel(String usuario, long clientes, boolean activosDisponible, boolean puntosDisponible) {
        ObjectNode detalle = json.createObjectNode();
        detalle.put("clientes", clientes);
        detalle.put("activosDisponible", activosDisponible);
        detalle.put("puntosDisponible", puntosDisponible);
        jdbc.update("""
                INSERT INTO auditoria.evento(usuario, operacion, entidad, entidad_id, detalle)
                VALUES (?, ?, ?, ?, ?)
                """, usuario, OPERACION_PANEL, ENTIDAD, ENTIDAD_ID_PANEL, detalle.toString());
    }

    /** SCRUM-638: cada consulta de la serie de KPIs, con el rango de fechas. Sin datos personales. */
    public void registrarKpis(String usuario, LocalDate desde, LocalDate hasta) {
        ObjectNode detalle = json.createObjectNode();
        detalle.put("desde", desde.toString());
        detalle.put("hasta", hasta.toString());
        jdbc.update("""
                INSERT INTO auditoria.evento(usuario, operacion, entidad, entidad_id, detalle)
                VALUES (?, ?, ?, ?, ?)
                """, usuario, OPERACION_KPIS, ENTIDAD, ENTIDAD_ID_KPIS, detalle.toString());
    }

    /** SCRUM-668: cada consulta del dashboard de clientes (SCRUM-661), con su fecha de cierre. */
    public void registrarDashboardClientes(String usuario, LocalDate fecha) {
        ObjectNode detalle = json.createObjectNode();
        detalle.put("fecha", fecha.toString());
        jdbc.update("""
                INSERT INTO auditoria.evento(usuario, operacion, entidad, entidad_id, detalle)
                VALUES (?, ?, ?, ?, ?)
                """, usuario, OPERACION_DASHBOARD_CLIENTES, ENTIDAD, ENTIDAD_ID_DASHBOARD_CLIENTES, detalle.toString());
    }

    /**
     * SCRUM-692: cada cambio de la meta o el umbral de un KPI (SCRUM-665, criterio 1), con los valores anterior y
     * nuevo. La fecha es la del evento ({@code ocurrido_en}). Si {@code nueva} no tiene meta, se registra como quitada.
     */
    public void registrarMetaKpi(String usuario, MetaKpi anterior, MetaKpi nueva) {
        ObjectNode detalle = json.createObjectNode();
        detalle.put("metaAnterior", anterior.meta());
        detalle.put("umbralAnterior", anterior.umbralAlerta());
        detalle.put("metaNueva", nueva.meta());
        detalle.put("umbralNuevo", nueva.umbralAlerta());
        detalle.put("version", nueva.version());
        jdbc.update("""
                INSERT INTO auditoria.evento(usuario, operacion, entidad, entidad_id, detalle)
                VALUES (?, ?, ?, ?, ?)
                """, usuario, nueva.configurada() ? OPERACION_META_CONFIGURADA : OPERACION_META_ELIMINADA,
                ENTIDAD_META, nueva.codigo(), detalle.toString());
    }

    /** Los últimos cambios de las metas de los KPIs, del más reciente al más antiguo. */
    public List<CambioMetaKpi> cambiosMetasKpi(int limite) {
        return jdbc.query("""
                SELECT ocurrido_en, usuario, operacion, entidad_id, detalle FROM auditoria.evento
                 WHERE entidad = ? ORDER BY ocurrido_en DESC, id DESC LIMIT ?
                """, this::cambioMeta, ENTIDAD_META, limite);
    }

    /**
     * SCRUM-752: los cambios de la meta y el umbral de un solo KPI (SCRUM-718, criterio 2), del más reciente al más
     * antiguo. Usa el índice {@code idx_evento_entidad (entidad, entidad_id, ocurrido_en DESC)} de la auditoría.
     */
    public List<CambioMetaKpi> cambiosMetaKpi(String codigo, int limite) {
        return jdbc.query("""
                SELECT ocurrido_en, usuario, operacion, entidad_id, detalle FROM auditoria.evento
                 WHERE entidad = ? AND entidad_id = ? ORDER BY ocurrido_en DESC, id DESC LIMIT ?
                """, this::cambioMeta, ENTIDAD_META, codigo, limite);
    }

    private CambioMetaKpi cambioMeta(ResultSet fila, int i) throws SQLException {
        JsonNode detalle = leer(fila.getString("detalle"));
        JsonNode version = detalle.get("version");
        return new CambioMetaKpi(fila.getObject("ocurrido_en", OffsetDateTime.class), fila.getString("usuario"),
                fila.getString("operacion"), fila.getString("entidad_id"), decimal(detalle, "metaAnterior"),
                decimal(detalle, "umbralAnterior"), decimal(detalle, "metaNueva"), decimal(detalle, "umbralNuevo"),
                version == null || version.isNull() ? null : version.intValue());
    }

    private JsonNode leer(String detalle) {
        try {
            return detalle == null ? json.createObjectNode() : json.readTree(detalle);
        } catch (JsonProcessingException e) {
            return json.createObjectNode();
        }
    }

    private static BigDecimal decimal(JsonNode detalle, String campo) {
        JsonNode valor = detalle.get(campo);
        return valor == null || valor.isNull() ? null : valor.decimalValue();
    }

    /**
     * Un cambio de meta tal como quedó en la auditoría: quién, cuándo y los valores anterior y nuevo (SCRUM-718,
     * criterio 1). {@code version} es la de la meta tras el cambio; nula si se quitó la meta.
     */
    public record CambioMetaKpi(OffsetDateTime fecha, String usuario, String operacion, String codigo,
                                BigDecimal metaAnterior, BigDecimal umbralAnterior, BigDecimal metaNueva,
                                BigDecimal umbralNuevo, Integer version) {
    }
}
