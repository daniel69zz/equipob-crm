package com.maxiconecta.crm.comportamiento.reporte;

import com.lowagie.text.pdf.PdfReader;
import com.lowagie.text.pdf.parser.PdfTextExtractor;
import com.maxiconecta.crm.comportamiento.reporte.DocumentoDashboard.*;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.OffsetDateTime;
import java.util.List;
import static org.assertj.core.api.Assertions.assertThat;

class ExportacionDashboardPdfTest {
    @Test void conservaFiltrosIndicadoresYLosCuatroTiposDeGraficoEnPdfReal() throws Exception {
        for (String tipo : List.of("LINEA", "BARRAS", "APILADAS", "CIRCULAR")) {
            List<Serie> series = tipo.equals("APILADAS")
                    ? List.of(new Serie("Emitidos", List.of(BigDecimal.valueOf(100), BigDecimal.valueOf(150))),
                              new Serie("Redimidos", List.of(BigDecimal.valueOf(50), BigDecimal.valueOf(75))))
                    : List.of(new Serie("Clientes", List.of(BigDecimal.valueOf(40), BigDecimal.valueOf(60))));
            DocumentoDashboard datos = new DocumentoDashboard("Dashboard de fidelización", "analista", "2026-11-01", "2026-11-30", "VIP",
                    OffsetDateTime.parse("2026-11-29T12:00:00-04:00"),
                    List.of(new Indicador("Tasa de redención", "PORCENTAJE", BigDecimal.valueOf(50), BigDecimal.valueOf(40), BigDecimal.TEN)),
                    List.of(new Grafico("Gráfico " + tipo, tipo, List.of("2026-10", "2026-11"), series)), List.of());
            byte[] pdf = new ExportacionDashboardPdf().exportar(datos);
            PdfReader reader = new PdfReader(pdf);
            StringBuilder texto = new StringBuilder();
            var extractor = new PdfTextExtractor(reader);
            boolean grafico = false;
            for (int pagina = 1; pagina <= reader.getNumberOfPages(); pagina++) {
                texto.append(extractor.getTextFromPage(pagina));
                var recursos = reader.getPageN(pagina).getAsDict(com.lowagie.text.pdf.PdfName.RESOURCES);
                grafico |= recursos.getAsDict(com.lowagie.text.pdf.PdfName.XOBJECT) != null;
            }
            assertThat(texto.toString()).contains("VIP", "2026-11-01 a 2026-11-30", "50.00 %", "10.00 pp", "Gráfico " + tipo, "analista");
            assertThat(grafico).isTrue();
            Files.createDirectories(Path.of("target/evidencias"));
            Files.write(Path.of("target/evidencias/scrum667-" + tipo.toLowerCase() + ".pdf"), pdf);
            reader.close();
        }
    }

    @Test void paginaLasCategoriasLargasSinPerderFilas() throws Exception {
        var etiquetas = java.util.stream.IntStream.rangeClosed(1, 40).mapToObj(i -> "Categoría de prueba " + i).toList();
        var valores = java.util.stream.IntStream.rangeClosed(1, 40).mapToObj(BigDecimal::valueOf).toList();
        var datos = new DocumentoDashboard("Dashboard comercial", "analista", "2026-11-01", "2026-11-30", null,
                OffsetDateTime.now(), List.of(), List.of(new Grafico("Ventas por categoría", "BARRAS", etiquetas, List.of(new Serie("Monto", valores)))), List.of());
        byte[] pdf = new ExportacionDashboardPdf().exportar(datos);
        PdfReader reader = new PdfReader(pdf);
        StringBuilder texto = new StringBuilder();
        for (int p = 1; p <= reader.getNumberOfPages(); p++) texto.append(new PdfTextExtractor(reader).getTextFromPage(p));
        assertThat(reader.getNumberOfPages()).isGreaterThan(1);
        assertThat(texto.toString()).contains("Categoría de prueba 1", "Categoría de prueba 40", "Todos los segmentos");
        reader.close();
        Files.createDirectories(Path.of("target/evidencias"));
        Files.write(Path.of("target/evidencias/scrum667-categorias.pdf"), pdf);
    }
}
