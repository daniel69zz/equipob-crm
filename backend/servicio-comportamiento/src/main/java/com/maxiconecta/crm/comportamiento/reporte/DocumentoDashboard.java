package com.maxiconecta.crm.comportamiento.reporte;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** Modelo interno del PDF; solo lo compone Segmentación con los datos autorizados del dashboard. */
public record DocumentoDashboard(String titulo, String usuario, String desde, String hasta, String segmento,
                                  OffsetDateTime generadoEn, List<Indicador> indicadores, List<Grafico> graficos,
                                  List<Tabla> tablas) {
    public record Indicador(String nombre, String unidad, BigDecimal valor, BigDecimal anterior, BigDecimal variacion) { }
    public record Grafico(String titulo, String tipo, List<String> etiquetas, List<Serie> series) { }
    public record Serie(String nombre, List<BigDecimal> valores) { }
    public record Tabla(String titulo, List<String> columnas, List<List<String>> filas) { }
}
