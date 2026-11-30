package com.maxiconecta.crm.comportamiento.reporte;

import com.lowagie.text.Image;
import com.lowagie.text.pdf.BaseFont;
import com.lowagie.text.pdf.PdfTemplate;
import com.maxiconecta.crm.comportamiento.reporte.DocumentoDashboard.*;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.awt.Color;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** SCRUM-708: reutiliza el documento de SCRUM-60; solo accesible por la red interna. */
@RestController
public class ExportacionDashboardPdf {
    private static final Color[] COLORES = {new Color(0x2463A6), new Color(0x168575), new Color(0xB56516), new Color(0x784DA4)};

    @PostMapping(value = "/api/comportamiento/reportes/dashboard-pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public byte[] exportar(@RequestBody DocumentoDashboard datos) {
        if (datos == null || datos.generadoEn() == null || datos.indicadores() == null || datos.graficos() == null || datos.tablas() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Documento incompleto");
        }
        DocumentoPdf documento = new DocumentoPdf(datos.titulo(), datos.usuario(), datos.generadoEn())
                .encabezado(List.of(List.of("Periodo", datos.desde() + " a " + datos.hasta()),
                        List.of("Segmento", datos.segmento() == null ? "Todos los segmentos" : datos.segmento())));
        List<List<String>> indicadores = new ArrayList<>();
        for (Indicador i : datos.indicadores()) {
            String variacion = "PORCENTAJE".equals(i.unidad()) && i.variacion() != null
                    ? DocumentoPdf.numero(i.variacion(), false) + " pp" : valor(i.variacion(), i.unidad());
            indicadores.add(List.of(i.nombre(), valor(i.valor(), i.unidad()), valor(i.anterior(), i.unidad()), variacion));
        }
        documento.seccion("Indicadores").tabla(List.of("Indicador", "Valor", "Anterior", "Variación"),
                new float[]{3, 1.4f, 1.4f, 1.4f}, new boolean[]{false, true, true, true}, indicadores);
        for (Grafico grafico : datos.graficos()) {
            documento.seccion(grafico.titulo());
            if (grafico.etiquetas().isEmpty() || grafico.series().isEmpty()) {
                documento.nota("Sin datos en el periodo.");
                continue;
            }
            for (int inicio = 0; inicio < grafico.etiquetas().size(); inicio += 16) {
                int fin = Math.min(inicio + 16, grafico.etiquetas().size());
                Grafico parte = parte(grafico, inicio, fin);
                if (inicio > 0) documento.seccion(grafico.titulo() + " (continuación)");
                try {
                    PdfTemplate dibujo = "LINEA".equals(grafico.tipo()) ? linea(documento, parte)
                            : "CIRCULAR".equals(grafico.tipo()) ? circular(documento, parte) : barras(documento, parte);
                    documento.grafico(Image.getInstance(dibujo));
                } catch (java.io.IOException ex) { throw new IllegalStateException("No se pudo dibujar el gráfico", ex); }
                List<List<String>> filas = new ArrayList<>();
                for (int i = 0; i < parte.etiquetas().size(); i++) {
                    List<String> fila = new ArrayList<>(); fila.add(parte.etiquetas().get(i));
                    for (Serie serie : parte.series()) fila.add(DocumentoPdf.numero(serie.valores().get(i), false));
                    filas.add(fila);
                }
                List<String> columnas = new ArrayList<>(); columnas.add("Detalle"); parte.series().forEach(s -> columnas.add(s.nombre()));
                tabla(documento, columnas, filas);
            }
        }
        for (Tabla tabla : datos.tablas()) {
            documento.seccion(tabla.titulo());
            if (tabla.filas().isEmpty()) documento.nota("Sin datos en el periodo.");
            else tabla(documento, tabla.columnas(), tabla.filas());
        }
        documento.nota("Segmento, nivel y riesgo reflejan el último estado disponible de los clientes del periodo; no reconstruyen estados históricos.");
        return documento.cerrar();
    }

    private static void tabla(DocumentoPdf documento, List<String> columnas, List<List<String>> filas) {
        float[] anchos = new float[columnas.size()]; java.util.Arrays.fill(anchos, 1); anchos[0] = 2;
        boolean[] numericas = new boolean[columnas.size()]; java.util.Arrays.fill(numericas, true); numericas[0] = false;
        documento.tabla(columnas, anchos, numericas, filas);
    }
    private static String valor(BigDecimal numero, String unidad) {
        if (numero == null) return "Sin datos";
        return DocumentoPdf.numero(numero, List.of("CLIENTES", "PUNTOS", "INTERACCIONES").contains(unidad))
                + switch (unidad) { case "PORCENTAJE" -> " %"; case "BOLIVIANOS" -> " Bs"; case "HORAS" -> " h"; default -> ""; };
    }
    private static Grafico parte(Grafico g, int desde, int hasta) {
        return new Grafico(g.titulo(), g.tipo(), g.etiquetas().subList(desde, hasta),
                g.series().stream().map(s -> new Serie(s.nombre(), s.valores().subList(desde, hasta))).toList());
    }
    private static PdfTemplate barras(DocumentoPdf documento, Grafico g) throws java.io.IOException {
        float alto = 50 + g.etiquetas().size() * 23;
        PdfTemplate c = documento.lienzo(520, alto);
        double max = 1;
        for (int i = 0; i < g.etiquetas().size(); i++) {
            double total = 0; for (Serie s : g.series()) total += positivo(s.valores().get(i)); max = Math.max(max, total);
        }
        for (int i = 0; i < g.etiquetas().size(); i++) {
            float y = alto - 35 - i * 23;
            texto(c, g.etiquetas().get(i), 2, y + 3, 8, 148);
            float x = 155;
            double total = 0;
            for (int j = 0; j < g.series().size(); j++) {
                double valor = positivo(g.series().get(j).valores().get(i)); total += valor;
                float ancho = (float) (valor / max * 310);
                c.setColorFill(COLORES[j % COLORES.length]); c.rectangle(x, y, ancho, 13); c.fill(); x += ancho;
            }
            texto(c, DocumentoPdf.numero(BigDecimal.valueOf(total), false), 470, y + 3, 8, 50);
        }
        for (int j = 0; j < g.series().size(); j++) {
            c.setColorFill(COLORES[j % COLORES.length]); c.rectangle(j * 130, 5, 8, 8); c.fill();
            texto(c, g.series().get(j).nombre(), j * 130 + 12, 5, 8, 115);
        }
        return c;
    }
    private static PdfTemplate linea(DocumentoPdf documento, Grafico g) throws java.io.IOException {
        PdfTemplate c = documento.lienzo(520, 215);
        c.setColorStroke(Color.LIGHT_GRAY); c.moveTo(35, 35); c.lineTo(510, 35); c.stroke();
        BigDecimal previo = null; float px = 0, py = 0;
        for (int i = 0; i < g.etiquetas().size(); i++) {
            float x = 45 + i * 450f / Math.max(1, g.etiquetas().size() - 1);
            BigDecimal valor = g.series().get(0).valores().get(i);
            texto(c, g.etiquetas().get(i), x - 18, 17, 7, 42);
            if (valor != null) {
                float y = 45 + Math.max(0, Math.min(100, valor.floatValue())) * 1.4f;
                c.setColorStroke(COLORES[0]); c.setColorFill(COLORES[0]);
                if (previo != null) { c.moveTo(px, py); c.lineTo(x, y); c.stroke(); }
                c.circle(x, y, 3); c.fill();
                texto(c, valor.toPlainString() + " %", Math.min(x - 12, 475), y + 9, 8, 48);
                px = x; py = y;
            }
            previo = valor;
        }
        return c;
    }
    private static PdfTemplate circular(DocumentoPdf documento, Grafico g) throws java.io.IOException {
        PdfTemplate c = documento.lienzo(520, 200);
        double total = g.series().get(0).valores().stream().mapToDouble(ExportacionDashboardPdf::positivo).sum();
        float angulo = 0;
        for (int i = 0; i < g.etiquetas().size(); i++) {
            double valor = positivo(g.series().get(0).valores().get(i));
            c.setColorFill(COLORES[i % COLORES.length]);
            if (total > 0 && valor > 0) {
                float arco = (float) (valor / total * 360);
                c.moveTo(110, 100);
                int pasos = Math.max(1, (int) Math.ceil(arco / 3));
                for (int paso = 0; paso <= pasos; paso++) {
                    double radianes = Math.toRadians(angulo + arco * paso / pasos);
                    c.lineTo((float) (110 + 80 * Math.cos(radianes)), (float) (100 + 80 * Math.sin(radianes)));
                }
                c.closePath(); c.fill(); angulo += arco;
            }
            c.rectangle(235, 166 - i * 22, 9, 9); c.fill();
            texto(c, g.etiquetas().get(i) + ": " + (long) valor, 252, 166 - i * 22, 10, 255);
        }
        if (total == 0) texto(c, "Sin clientes con movimientos en el periodo", 30, 95, 10, 190);
        return c;
    }
    private static double positivo(BigDecimal valor) { return valor == null ? 0 : Math.max(0, valor.doubleValue()); }
    private static void texto(PdfTemplate c, String texto, float x, float y, float tam, float ancho) throws java.io.IOException {
        BaseFont fuente = BaseFont.createFont(BaseFont.HELVETICA, BaseFont.WINANSI, false);
        String corto = texto == null ? "" : texto;
        while (!corto.isEmpty() && fuente.getWidthPoint(corto, tam) > ancho) corto = corto.substring(0, corto.length() - 1);
        c.setColorFill(Color.DARK_GRAY); c.beginText(); c.setFontAndSize(fuente, tam); c.setTextMatrix(x, y); c.showText(corto); c.endText();
    }
}
