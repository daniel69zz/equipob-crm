package com.maxiconecta.crm.segmentacion.kpi;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Libro de Excel (.xlsx, Office Open XML) con una o varias hojas de datos (SCRUM-738, SCRUM-715). Un .xlsx es un ZIP
 * de XML: se escribe con la librería estándar, sin depender de Apache POI. Los números se guardan como números para
 * poder sumarlos o graficarlos en Excel; el resto, como texto. La primera fila de cada hoja va en negrita.
 */
final class LibroExcel {

    /** Excel no admite más de 31 caracteres ni []:*?/\ en el nombre de una hoja. */
    private static final int LARGO_NOMBRE = 31;

    private final List<Hoja> hojas = new ArrayList<>();
    private final Set<String> nombres = new HashSet<>();

    LibroExcel hoja(String nombre, List<String> encabezados, List<List<Object>> filas) {
        String limpio = nombre.replaceAll("[\\[\\]:*?/\\\\]", " ").strip();
        limpio = limpio.length() > LARGO_NOMBRE ? limpio.substring(0, LARGO_NOMBRE).strip() : limpio;
        String unico = limpio;
        for (int n = 2; !nombres.add(unico.toLowerCase()); n++) {
            String sufijo = " (" + n + ")";
            unico = limpio.substring(0, Math.min(limpio.length(), LARGO_NOMBRE - sufijo.length())) + sufijo;
        }
        hojas.add(new Hoja(unico, encabezados, filas));
        return this;
    }

    byte[] bytes() {
        if (hojas.isEmpty()) {
            throw new IllegalStateException("Un libro de Excel necesita al menos una hoja");
        }
        ByteArrayOutputStream salida = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(salida, StandardCharsets.UTF_8)) {
            entrada(zip, "[Content_Types].xml", tiposDeContenido());
            entrada(zip, "_rels/.rels", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">\
                    <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>\
                    </Relationships>""");
            entrada(zip, "xl/workbook.xml", libro());
            entrada(zip, "xl/_rels/workbook.xml.rels", relacionesDelLibro());
            entrada(zip, "xl/styles.xml", """
                    <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                    <styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">\
                    <fonts count="2"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><name val="Calibri"/></font></fonts>\
                    <fills count="2"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill></fills>\
                    <borders count="1"><border><left/><right/><top/><bottom/><diagonal/></border></borders>\
                    <cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>\
                    <cellXfs count="2"><xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>\
                    <xf numFmtId="0" fontId="1" fillId="0" borderId="0" xfId="0" applyFont="1"/></cellXfs>\
                    </styleSheet>""");
            for (int i = 0; i < hojas.size(); i++) {
                entrada(zip, "xl/worksheets/sheet" + (i + 1) + ".xml", hoja(hojas.get(i)));
            }
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
        return salida.toByteArray();
    }

    private String tiposDeContenido() {
        StringBuilder xml = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">\
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>\
                <Default Extension="xml" ContentType="application/xml"/>\
                <Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>\
                <Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>""");
        for (int i = 1; i <= hojas.size(); i++) {
            xml.append("<Override PartName=\"/xl/worksheets/sheet").append(i).append(".xml\" ContentType=\"")
                    .append("application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>");
        }
        return xml.append("</Types>").toString();
    }

    private String libro() {
        StringBuilder xml = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" \
                xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>""");
        for (int i = 0; i < hojas.size(); i++) {
            xml.append("<sheet name=\"").append(escapar(hojas.get(i).nombre())).append("\" sheetId=\"").append(i + 1)
                    .append("\" r:id=\"rId").append(i + 1).append("\"/>");
        }
        return xml.append("</sheets></workbook>").toString();
    }

    private String relacionesDelLibro() {
        StringBuilder xml = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">""");
        for (int i = 1; i <= hojas.size(); i++) {
            xml.append("<Relationship Id=\"rId").append(i).append("\" Type=\"http://schemas.openxmlformats.org/")
                    .append("officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet").append(i).append(".xml\"/>");
        }
        xml.append("<Relationship Id=\"rId").append(hojas.size() + 1).append("\" Type=\"http://schemas.openxmlformats.org/")
                .append("officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>");
        return xml.append("</Relationships>").toString();
    }

    private static String hoja(Hoja hoja) {
        StringBuilder xml = new StringBuilder("""
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><sheetData>""");
        List<List<Object>> filas = new ArrayList<>();
        filas.add(new ArrayList<>(hoja.encabezados()));
        filas.addAll(hoja.filas());
        for (int f = 0; f < filas.size(); f++) {
            xml.append("<row r=\"").append(f + 1).append("\">");
            List<Object> fila = filas.get(f);
            for (int c = 0; c < fila.size(); c++) {
                Object valor = fila.get(c);
                if (valor == null) {
                    continue;
                }
                String ref = columna(c) + (f + 1);
                String estilo = f == 0 ? " s=\"1\"" : "";
                if (valor instanceof Number numero && f > 0) {
                    String texto = numero instanceof BigDecimal d ? d.toPlainString() : numero.toString();
                    xml.append("<c r=\"").append(ref).append("\"").append(estilo).append("><v>").append(texto).append("</v></c>");
                } else {
                    xml.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"").append(estilo).append("><is><t xml:space=\"preserve\">")
                            .append(escapar(valor.toString())).append("</t></is></c>");
                }
            }
            xml.append("</row>");
        }
        return xml.append("</sheetData></worksheet>").toString();
    }

    /** A, B, …, Z, AA, AB… */
    static String columna(int indice) {
        StringBuilder letras = new StringBuilder();
        for (int n = indice + 1; n > 0; n = (n - 1) / 26) {
            letras.insert(0, (char) ('A' + (n - 1) % 26));
        }
        return letras.toString();
    }

    private static String escapar(String texto) {
        StringBuilder limpio = new StringBuilder(texto.length());
        for (char c : texto.toCharArray()) {
            switch (c) {
                case '&' -> limpio.append("&amp;");
                case '<' -> limpio.append("&lt;");
                case '>' -> limpio.append("&gt;");
                case '"' -> limpio.append("&quot;");
                default -> {
                    // XML 1.0 no admite caracteres de control salvo tabulador y saltos de línea.
                    if (c >= 0x20 || c == '\t' || c == '\n' || c == '\r') {
                        limpio.append(c);
                    }
                }
            }
        }
        return limpio.toString();
    }

    private static void entrada(ZipOutputStream zip, String nombre, String contenido) throws IOException {
        zip.putNextEntry(new ZipEntry(nombre));
        zip.write(contenido.getBytes(StandardCharsets.UTF_8));
        zip.closeEntry();
    }

    private record Hoja(String nombre, List<String> encabezados, List<List<Object>> filas) {
    }
}
