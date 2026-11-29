package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.ComparacionKpi.Tendencia;
import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.Punto;
import com.maxiconecta.crm.segmentacion.kpi.FotografiaKpi.Motivo;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * SCRUM-722 · Comparación de un KPI con el periodo anterior (SCRUM-711): valor actual y anterior, variación en
 * unidades y en porcentaje (criterio 1), tendencia según el sentido del KPI (criterio 2) y «sin datos para comparar»
 * cuando el periodo anterior no tiene fotografías (criterio 3).
 */
class ComparacionKpiTest {

    private static final LocalDate DESDE = LocalDate.of(2026, 11, 1);
    private static final LocalDate HASTA = LocalDate.of(2026, 11, 30);

    @Test
    void elPeriodoAnteriorTieneLaMismaDuracionYTerminaElDiaAntes() {
        LocalDate[] anterior = ComparacionKpi.periodoAnterior(DESDE, HASTA);

        assertThat(anterior[0]).isEqualTo(LocalDate.of(2026, 10, 2));
        assertThat(anterior[1]).isEqualTo(LocalDate.of(2026, 10, 31));
    }

    @Test
    void comparaLaUltimaFotografiaConValorDeCadaPeriodoEnUnidadesYEnPorcentaje() {
        ComparacionKpi c = ComparacionKpi.calcular(DESDE, HASTA, "SUBE",
                List.of(punto("2026-11-29", "60.00"), punto("2026-11-30", "62.00")),
                List.of(punto("2026-10-15", "40.00"), punto("2026-10-31", "50.00")));

        assertThat(c.comparable()).isTrue();
        assertThat(c.actual().valor()).isEqualByComparingTo("62.00");
        assertThat(c.actual().fecha()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(c.anterior().valor()).isEqualByComparingTo("50.00");
        assertThat(c.variacion()).isEqualByComparingTo("12.00");          // +12 puntos porcentuales
        assertThat(c.variacionPorcentual()).isEqualByComparingTo("24.00"); // 12 / 50
    }

    @Test
    void siElUltimoDiaQuedoSinDatosUsaLaFotografiaMasRecienteConValor() {
        ComparacionKpi c = ComparacionKpi.calcular(DESDE, HASTA, "SUBE",
                List.of(punto("2026-11-29", "60.00"), sinDatos("2026-11-30")), List.of(punto("2026-10-31", "50.00")));

        assertThat(c.actual().fecha()).isEqualTo(LocalDate.of(2026, 11, 29));
        assertThat(c.variacion()).isEqualByComparingTo("10.00");
    }

    @Test
    void laTendenciaDependeDelSentidoDelKpi() {
        assertThat(ComparacionKpi.tendencia("SUBE", new BigDecimal("5"))).isEqualTo(Tendencia.MEJORA);   // sube la retención
        assertThat(ComparacionKpi.tendencia("SUBE", new BigDecimal("-5"))).isEqualTo(Tendencia.EMPEORA);
        assertThat(ComparacionKpi.tendencia("BAJA", new BigDecimal("-5"))).isEqualTo(Tendencia.MEJORA);  // baja el riesgo
        assertThat(ComparacionKpi.tendencia("BAJA", new BigDecimal("5"))).isEqualTo(Tendencia.EMPEORA);
        assertThat(ComparacionKpi.tendencia("BAJA", BigDecimal.ZERO.setScale(2))).isEqualTo(Tendencia.IGUAL);
    }

    @Test
    void sinFotografiasEnElPeriodoAnteriorIndicaSinDatosParaCompararYNoCalculaLaVariacion() {
        ComparacionKpi c = ComparacionKpi.calcular(DESDE, HASTA, "SUBE", List.of(punto("2026-11-30", "62.00")),
                List.of(sinDatos("2026-10-31")));

        assertThat(c.comparable()).isFalse();
        assertThat(c.motivo()).isEqualTo("Sin datos para comparar");
        assertThat(c.actual().valor()).isEqualByComparingTo("62.00");
        assertThat(c.anterior()).isNull();
        assertThat(c.variacion()).isNull();
        assertThat(c.variacionPorcentual()).isNull();
        assertThat(c.tendencia()).isNull();
    }

    @Test
    void conElValorAnteriorEnCeroNoHayVariacionPorcentual() {
        ComparacionKpi c = ComparacionKpi.calcular(DESDE, HASTA, "SUBE", List.of(punto("2026-11-30", "10.00")),
                List.of(punto("2026-10-31", "0.00")));

        assertThat(c.variacion()).isEqualByComparingTo("10.00");
        assertThat(c.variacionPorcentual()).isNull();
    }

    private static Punto punto(String fecha, String valor) {
        return new Punto(LocalDate.parse(fecha), new BigDecimal(valor), null, null, false, null);
    }

    private static Punto sinDatos(String fecha) {
        return new Punto(LocalDate.parse(fecha), null, null, null, true, Motivo.SIN_DATOS);
    }
}
