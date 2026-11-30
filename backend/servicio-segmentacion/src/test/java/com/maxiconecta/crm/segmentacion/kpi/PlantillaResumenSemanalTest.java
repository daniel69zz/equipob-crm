package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.Kpi;
import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.Punto;
import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.SerieKpis;
import com.maxiconecta.crm.segmentacion.kpi.PlantillaResumenSemanal.Correo;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SCRUM-750 · Plantilla del correo del resumen semanal (SCRUM-748): cada KPI con su valor en su unidad, el semáforo y
 * la variación frente a la semana anterior con flecha y tendencia (criterio 1 de SCRUM-717), y el enlace de baja
 * (criterio 2).
 */
class PlantillaResumenSemanalTest {

    private static final LocalDate DESDE = LocalDate.of(2026, 11, 23);
    private static final LocalDate HASTA = LocalDate.of(2026, 11, 29);
    private static final String BAJA = "https://crm.example/api/segmentacion/resumen-semanal/baja?token=abc";

    private final PlantillaResumenSemanal plantilla = new PlantillaResumenSemanal("https://crm.example");

    @Test
    void elAsuntoDiceLaSemana() {
        assertThat(plantilla.generar(serie(), BAJA).asunto()).isEqualTo("Resumen semanal de KPIs: 23/11 al 29/11/2026");
    }

    @Test
    void elTextoTraeCadaKpiConSuSemaforoYSuVariacion() {
        String texto = plantilla.generar(serie(), BAJA).texto();

        assertThat(texto).contains("[VERDE] K1 Tasa de retención", "Valor: 62,0 %", "Semáforo: Verde: cumple la meta",
                "▲ +4,0 pp (+6,90 %), mejora");
        assertThat(texto).contains("[ROJO] K7 Tiempo de resolución", "Valor: 80,0 h",
                "Semáforo: Rojo: pasa el umbral de alerta", "▲ +10,0 h (+14,29 %), empeora");
        assertThat(texto).contains("[GRIS] K4 Valor por cliente", "Valor: Bs 2.600,00", "Semáforo: Sin meta",
                "▼ −Bs 100,00 (−3,70 %), empeora");
        assertThat(texto).contains("[GRIS] K5 Tasa de conversión", "Valor: Sin datos", "Semáforo: Sin datos",
                "Frente a la semana anterior: Sin datos en el periodo");
        assertThat(texto).contains("K6 Satisfacción", "Frente a la semana anterior: Sin datos para comparar");
        assertThat(texto).contains("Para dejar de recibirlo: " + BAJA, "https://crm.example/analisis/kpis");
    }

    @Test
    void elHtmlPintaElSemaforoConSuColorYEscapaLosTextos() {
        Correo correo = plantilla.generar(serie(), BAJA);

        assertThat(correo.html()).contains("background:#1a7f37\">Verde: cumple la meta")
                .contains("background:#b42318\">Rojo: pasa el umbral de alerta")
                .contains("Semana del 23/11/2026 al 29/11/2026, comparada con la semana anterior (16/11/2026 al 22/11/2026)")
                .contains("href=\"https://crm.example/api/segmentacion/resumen-semanal/baja?token=abc\">Darse de baja")
                .contains("<strong>K8</strong> &lt;script&gt;")
                .doesNotContain("<script>");
    }

    @Test
    void unaVariacionNulaSeMuestraSinCambio() {
        Kpi igual = kpi("K2", "Tasa de abandono", "PORCENTAJE", "BAJA", "15", "15", "15", "20");

        assertThat(PlantillaResumenSemanal.variacion(igual)).isEqualTo("= 0,0 pp (0,00 %), sin cambio");
    }

    private static SerieKpis serie() {
        return new SerieKpis(DESDE, HASTA, List.of(
                kpi("K1", "Tasa de retención", "PORCENTAJE", "SUBE", "62", "58", "60", "50"),
                kpi("K7", "Tiempo de resolución", "HORAS", "BAJA", "80", "70", "48", "72"),
                kpi("K4", "Valor por cliente", "BOLIVIANOS", "SUBE", "2600", "2700", null, null),
                kpi("K5", "Tasa de conversión", "PORCENTAJE", "SUBE", null, "20", "25", "15"),
                kpi("K6", "Satisfacción", "PORCENTAJE", "SUBE", "85", null, "80", "70"),
                kpi("K8", "<script>", "PORCENTAJE", "SUBE", null, null, null, null)));
    }

    private static Kpi kpi(String codigo, String nombre, String unidad, String sentido, String actual, String anterior,
                           String meta, String umbral) {
        List<Punto> serie = actual == null ? List.of() : List.of(punto(HASTA, actual));
        List<Punto> previa = anterior == null ? List.of() : List.of(punto(HASTA.minusDays(7), anterior));
        SemaforoKpi semaforo = SemaforoKpi.evaluar(sentido, actual == null ? null : HASTA,
                actual == null ? null : new BigDecimal(actual), meta == null ? null : new BigDecimal(meta),
                umbral == null ? null : new BigDecimal(umbral));
        return new Kpi(codigo, nombre, "", "", unidad, sentido, serie, semaforo,
                ComparacionKpi.calcular(DESDE, HASTA, sentido, serie, previa));
    }

    private static Punto punto(LocalDate fecha, String valor) {
        BigDecimal v = new BigDecimal(valor);
        return new Punto(fecha, v, v, BigDecimal.ONE, false, null);
    }
}
