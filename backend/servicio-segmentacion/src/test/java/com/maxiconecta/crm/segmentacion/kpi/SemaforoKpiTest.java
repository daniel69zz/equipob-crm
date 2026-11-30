package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.Punto;
import com.maxiconecta.crm.segmentacion.kpi.SemaforoKpi.Color;
import com.maxiconecta.crm.segmentacion.kpi.SemaforoKpi.Motivo;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SCRUM-697 · Semáforo de un KPI (SCRUM-694, criterios 3 y 4 de SCRUM-665) y validación de su meta (SCRUM-693,
 * criterio 2), sin base de datos.
 */
class SemaforoKpiTest {

    private static final LocalDate DIA = LocalDate.of(2026, 11, 28);

    // --- Criterio 3: verde si cumple, amarillo entre el umbral y la meta, rojo pasado el umbral ---

    @ParameterizedTest(name = "K1 (sube, meta 60, alerta 50) con {0} -> {1}")
    @CsvSource({"75, VERDE", "60, VERDE", "59.99, AMARILLO", "50, AMARILLO", "49.99, ROJO", "0, ROJO"})
    void unKpiQueMejoraAlSubir(String valor, Color esperado) {
        assertThat(SemaforoKpi.evaluar("SUBE", DIA, new BigDecimal(valor), new BigDecimal("60"), new BigDecimal("50"))
                .color()).isEqualTo(esperado);
    }

    @ParameterizedTest(name = "K7 (baja, meta 48 h, alerta 72 h) con {0} -> {1}")
    @CsvSource({"12, VERDE", "48, VERDE", "48.01, AMARILLO", "72, AMARILLO", "72.01, ROJO", "200, ROJO"})
    void unKpiQueMejoraAlBajar(String valor, Color esperado) {
        assertThat(SemaforoKpi.evaluar("BAJA", DIA, new BigDecimal(valor), new BigDecimal("48"), new BigDecimal("72"))
                .color()).isEqualTo(esperado);
    }

    // --- Criterio 4: sin meta, gris y sin semáforo ---

    @Test
    void sinMetaEsGrisAunqueTengaValor() {
        SemaforoKpi semaforo = SemaforoKpi.evaluar("SUBE", DIA, new BigDecimal("75"), null, null);

        assertThat(semaforo.color()).isEqualTo(Color.GRIS);
        assertThat(semaforo.motivo()).isEqualTo(Motivo.SIN_META);
        assertThat(semaforo.valor()).isEqualByComparingTo("75");
    }

    @Test
    void conMetaPeroSinValorEsGrisSinDatos() {
        SemaforoKpi semaforo = SemaforoKpi.evaluar("SUBE", null, null, new BigDecimal("60"), new BigDecimal("50"));

        assertThat(semaforo.color()).isEqualTo(Color.GRIS);
        assertThat(semaforo.motivo()).isEqualTo(Motivo.SIN_DATOS);
    }

    @Test
    void elSemaforoUsaElUltimoDiaConValorDelPeriodo() {
        MetaKpi meta = new MetaKpi("K1", "Tasa de retención", "PORCENTAJE", "SUBE", new BigDecimal("60"),
                new BigDecimal("50"), 1, "gerente", null);
        List<Punto> serie = List.of(punto(DIA.minusDays(2), "45"), punto(DIA.minusDays(1), "65"), punto(DIA, null));

        SemaforoKpi semaforo = ConsultaKpis.semaforo("SUBE", serie, meta);

        assertThat(semaforo.color()).isEqualTo(Color.VERDE);
        assertThat(semaforo.fecha()).isEqualTo(DIA.minusDays(1));
    }

    // --- Criterio 2: umbral incoherente con el sentido del KPI ---

    @Test
    void enUnKpiQueSubeLaAlertaPorEncimaDeLaMetaSeRechazaConUnMensajeClaro() {
        assertThat(ReglasMetaKpi.validar("K1", "Tasa de retención", "PORCENTAJE", "SUBE", new BigDecimal("60"),
                new BigDecimal("70"))).hasValueSatisfying(mensaje -> assertThat(mensaje)
                .contains("K1 Tasa de retención mejora cuando sube")
                .contains("debe ser menor que la meta"));
    }

    @Test
    void enUnKpiQueBajaLaAlertaPorDebajoDeLaMetaSeRechaza() {
        assertThat(ReglasMetaKpi.validar("K7", "Tiempo de resolución", "HORAS", "BAJA", new BigDecimal("48"),
                new BigDecimal("24"))).hasValueSatisfying(mensaje -> assertThat(mensaje)
                .contains("debe ser mayor que la meta"));
    }

    @ParameterizedTest(name = "meta {0} y alerta {1} en {2} -> rechazada")
    @CsvSource(nullValues = "null", value = {
            "60, 60, PORCENTAJE, SUBE",      // sin franja amarilla
            "120, 50, PORCENTAJE, SUBE",     // porcentaje mayor que 100
            "-1, -5, BOLIVIANOS, SUBE",      // negativos
            "350.123, 300, BOLIVIANOS, SUBE", // más de 2 decimales
            "null, 300, BOLIVIANOS, SUBE"})  // falta la meta
    void otrasMetasInvalidasSeRechazan(String meta, String umbral, String unidad, String sentido) {
        assertThat(ReglasMetaKpi.validar("K3", "Ticket promedio", unidad, sentido,
                meta == null ? null : new BigDecimal(meta), new BigDecimal(umbral))).isPresent();
    }

    @Test
    void lasMetasInicialesDelSprintSonValidas() {
        assertThat(ReglasMetaKpi.validar("K2", "Riesgo de abandono", "PORCENTAJE", "BAJA", new BigDecimal("15"),
                new BigDecimal("20"))).isEmpty();
        assertThat(ReglasMetaKpi.validar("K4", "Valor por cliente", "BOLIVIANOS", "SUBE", new BigDecimal("2500"),
                new BigDecimal("2000"))).isEmpty();
    }

    private static Punto punto(LocalDate fecha, String valor) {
        return new Punto(fecha, valor == null ? null : new BigDecimal(valor), null, null, valor == null,
                valor == null ? FotografiaKpi.Motivo.SIN_DATOS : null);
    }
}
