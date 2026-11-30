package com.maxiconecta.crm.segmentacion.kpi;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** SCRUM-740 · El libro de Excel que genera la exportación de los KPIs (SCRUM-715). */
class LibroExcelTest {

    @Test
    void escribeUnXlsxConSusHojasEncabezadoEnNegritaNumerosComoNumerosYTextoEscapado() throws IOException {
        byte[] xlsx = new LibroExcel()
                .hoja("Filtro", List.of("Campo", "Valor"), List.of(List.of("Segmento", "VIP & <Frecuente>")))
                .hoja("K1 Tasa de retención", List.of("Fecha", "Valor"),
                        List.of(Arrays.asList("2026-11-28", new BigDecimal("64.50")), Arrays.asList("2026-11-29", null)))
                .bytes();

        Map<String, String> partes = abrir(xlsx);
        assertThat(partes).containsKeys("[Content_Types].xml", "xl/workbook.xml", "xl/styles.xml",
                "xl/worksheets/sheet1.xml", "xl/worksheets/sheet2.xml");
        assertThat(partes.get("xl/workbook.xml")).contains("name=\"Filtro\"").contains("name=\"K1 Tasa de retención\"");
        assertThat(partes.get("xl/worksheets/sheet1.xml")).contains("VIP &amp; &lt;Frecuente&gt;")
                .contains("<c r=\"A1\" t=\"inlineStr\" s=\"1\">");
        assertThat(partes.get("xl/worksheets/sheet2.xml")).contains("<c r=\"B2\"><v>64.50</v></c>")
                // una celda nula queda vacía
                .doesNotContain("r=\"B3\"");
    }

    @Test
    void ajustaLosNombresDeHojaQueExcelNoAdmite() throws IOException {
        byte[] xlsx = new LibroExcel()
                .hoja("K7 Tiempo promedio de resolución de interacciones", List.of("A"), List.of())
                .hoja("K7 Tiempo promedio de resolución de interacciones", List.of("A"), List.of())
                .hoja("Ventas [Bs]: a/b", List.of("A"), List.of())
                .bytes();

        String libro = abrir(xlsx).get("xl/workbook.xml");
        // Hasta 31 caracteres; la segunda con el mismo nombre lleva un número.
        assertThat(libro).contains("name=\"K7 Tiempo promedio de resolució\"")
                .contains("name=\"K7 Tiempo promedio de resol (2)\"")
                .contains("name=\"Ventas  Bs   a b\"");
    }

    @Test
    void lasColumnasSiguenElAlfabetoDeExcel() {
        assertThat(LibroExcel.columna(0)).isEqualTo("A");
        assertThat(LibroExcel.columna(25)).isEqualTo("Z");
        assertThat(LibroExcel.columna(26)).isEqualTo("AA");
        assertThat(LibroExcel.columna(701)).isEqualTo("ZZ");
    }

    @Test
    void unLibroSinHojasNoSeGenera() {
        assertThatThrownBy(() -> new LibroExcel().bytes()).isInstanceOf(IllegalStateException.class);
    }

    static Map<String, String> abrir(byte[] xlsx) throws IOException {
        Map<String, String> partes = new HashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(xlsx), StandardCharsets.UTF_8)) {
            for (ZipEntry entrada; (entrada = zip.getNextEntry()) != null; ) {
                partes.put(entrada.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        return partes;
    }
}
