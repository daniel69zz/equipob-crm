package com.maxiconecta.crm.segmentacion.kpi;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxiconecta.crm.segmentacion.kpi.DocumentoDashboard.*;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** SCRUM-708: misma consulta que el JSON, generador de SCRUM-60 y auditoría antes de entregar. */
@Service
public class ExportacionDashboards {
    private final ConsultaDashboards consulta;
    private final RestClient comportamiento;
    private final ObjectMapper json;
    private final JdbcTemplate jdbc;
    private final Clock reloj;
    public ExportacionDashboards(ConsultaDashboards consulta, @Qualifier("comportamiento") RestClient comportamiento,
                                 ObjectMapper json, JdbcTemplate jdbc, Clock reloj) {
        this.consulta = consulta; this.comportamiento = comportamiento; this.json = json; this.jdbc = jdbc; this.reloj = reloj;
    }
    public Archivo exportar(String tipo, FiltroDashboard filtro, String usuario) {
        JsonNode datos = json.valueToTree(consulta.consultar(tipo, filtro));
        DocumentoDashboard documento = documento(tipo, filtro, usuario, datos, OffsetDateTime.now(reloj));
        byte[] contenido;
        try {
            contenido = comportamiento.post().uri("/api/comportamiento/reportes/dashboard-pdf")
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(documento)
                    .retrieve().body(byte[].class);
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "No se pudo generar el PDF del dashboard");
        }
        if (contenido == null || contenido.length < 5
                || !new String(contenido, 0, 5, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF-")) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "El generador no devolvió un PDF válido");
        }
        String nombre = "dashboard-" + tipo + "_" + filtro.desde() + "_" + filtro.hasta() + ".pdf";
        var detalle = json.createObjectNode().put("formato", "PDF").put("archivo", nombre)
                .put("desde", filtro.desde().toString()).put("hasta", filtro.hasta().toString())
                .put("segmento", filtro.segmento()).put("bytes", contenido.length);
        jdbc.update("INSERT INTO auditoria.evento(usuario, operacion, entidad, entidad_id, detalle) VALUES (?, 'REPORTE_EXPORTADO', 'REPORTE', ?, ?)",
                usuario, "DASHBOARD_" + tipo.toUpperCase(Locale.ROOT), detalle.toString());
        return new Archivo(nombre, contenido);
    }

    static DocumentoDashboard documento(String tipo, FiltroDashboard filtro, String usuario, JsonNode datos, OffsetDateTime ahora) {
        List<Indicador> indicadores = new ArrayList<>();
        datos.path("tarjetas").forEach(t -> indicadores.add(new Indicador(t.path("nombre").asText(), t.path("unidad").asText(),
                numero(t.get("valor")), numero(t.get("anterior")), numero(t.get("variacion")))));
        List<Grafico> graficos = new ArrayList<>();
        List<Tabla> tablas = new ArrayList<>();
        switch (tipo) {
            case "clientes" -> graficos.add(grafico("Tasa de retención por mes (%)", "LINEA", datos.path("retencionMensual"), "mes", List.of("valor"), List.of("Retención")));
            case "comercial" -> {
                graficos.add(grafico("Ventas por categoría (Bs)", "BARRAS", datos.path("categorias"), "categoria", List.of("monto"), List.of("Ventas")));
                tablas.add(tabla("Clientes de mayor valor", datos.path("clientesTop"), List.of("Cliente", "Compras", "Monto (Bs)"), List.of("clienteId", "compras", "monto")));
                tablas.add(new Tabla("Compras excluidas", List.of("Compras anuladas"), List.of(List.of(datos.path("comprasAnuladas").asText("0")))));
            }
            case "fidelizacion" -> {
                graficos.add(grafico("Puntos por mes", "APILADAS", datos.path("meses"), "mes", List.of("emitidos", "redimidos", "revertidos", "caducados"), List.of("Emitidos", "Redimidos", "Revertidos", "Caducados")));
                graficos.add(grafico("Clientes por nivel actual", "CIRCULAR", datos.path("niveles"), "nivel", List.of("clientes"), List.of("Clientes")));
                tablas.add(tabla("Ajustes manuales por mes (fuera de la tasa)", datos.path("meses"), List.of("Mes", "Ajustes netos"), List.of("mes", "ajustesNetos")));
                if (datos.hasNonNull("ajustes")) tablas.add(new Tabla("Ajustes del periodo", List.of("Cantidad", "Sumados", "Restados"),
                        List.of(List.of(datos.path("ajustes").path("cantidad").asText(), datos.path("ajustes").path("sumados").asText(), datos.path("ajustes").path("restados").asText()))));
            }
            case "atencion" -> {
                List<String> etiquetas = new ArrayList<>();
                List<BigDecimal> abiertas = new ArrayList<>(), proceso = new ArrayList<>();
                datos.path("carga").forEach(agente -> agente.path("porTipo").forEach(t -> {
                    etiquetas.add(agente.path("agente").asText() + " / " + t.path("tipo").asText());
                    abiertas.add(numero(t.get("abiertas"))); proceso.add(numero(t.get("enProceso")));
                }));
                graficos.add(new Grafico("Carga por agente y tipo", "APILADAS", etiquetas, List.of(new Serie("Abiertas", abiertas), new Serie("En proceso", proceso))));
                tablas.add(new Tabla("Reclamos originados por calificación", List.of("Cerrados en el periodo"), List.of(List.of(datos.path("reclamosPorCalificacion").asText("0")))));
            }
            default -> throw new IllegalArgumentException("Dashboard desconocido");
        }
        String titulo = switch (tipo) { case "clientes" -> "Dashboard de clientes"; case "comercial" -> "Dashboard comercial";
            case "atencion" -> "Dashboard de atención"; default -> "Dashboard de fidelización"; };
        return new DocumentoDashboard(titulo, usuario, filtro.desde().toString(), filtro.hasta().toString(),
                filtro.segmento(), ahora, indicadores, graficos, tablas);
    }
    private static Grafico grafico(String titulo, String tipo, JsonNode filas, String etiqueta, List<String> campos, List<String> nombres) {
        List<String> etiquetas = new ArrayList<>();
        filas.forEach(f -> etiquetas.add(f.path(etiqueta).isNull() ? "Sin nivel" : f.path(etiqueta).asText()));
        List<Serie> series = new ArrayList<>();
        for (int i = 0; i < campos.size(); i++) {
            List<BigDecimal> valores = new ArrayList<>();
            String campo = campos.get(i); filas.forEach(f -> valores.add(numero(f.get(campo))));
            series.add(new Serie(nombres.get(i), valores));
        }
        return new Grafico(titulo, tipo, etiquetas, series);
    }
    private static Tabla tabla(String titulo, JsonNode filas, List<String> columnas, List<String> campos) {
        List<List<String>> datos = new ArrayList<>();
        filas.forEach(f -> datos.add(campos.stream().map(c -> f.path(c).isNull() ? "Sin datos" : f.path(c).asText()).toList()));
        return new Tabla(titulo, columnas, datos);
    }
    private static BigDecimal numero(JsonNode n) { return n == null || n.isNull() ? null : n.decimalValue(); }
    public record Archivo(String nombre, byte[] contenido) { }
}
