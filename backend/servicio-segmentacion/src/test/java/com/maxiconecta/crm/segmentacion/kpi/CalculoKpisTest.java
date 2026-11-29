package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.FotografiaKpi.Motivo;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Comportamiento;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Fidelizacion;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Fraccion;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Interacciones;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * SCRUM-640 · Cálculo de los 7 KPIs de un día (SCRUM-636): el valor sale de numerador y denominador según la
 * unidad, un denominador 0 queda sin datos y no como 0 % (criterio 3), un servicio caído deja sus KPIs como
 * no disponibles sin afectar a los demás, el CSAT sale de las calificaciones (SCRUM-643) y la ventana son los 30 días hasta el cierre del día en La Paz.
 */
class CalculoKpisTest {

    private static final LocalDate DIA = LocalDate.of(2026, 11, 30);

    private FuentesKpis fuentes;
    private CalculoKpis calculo;

    @BeforeEach
    void preparar() {
        fuentes = mock(FuentesKpis.class);
        calculo = new CalculoKpis(fuentes, ZoneId.of("America/La_Paz"), 30);
        when(fuentes.comportamiento(any(), any())).thenReturn(Optional.of(new Comportamiento(
                fraccion("62", "100"), fraccion("9", "60"), fraccion("17500.00", "50"), fraccion("125000.00", "48"))));
        when(fuentes.fidelizacion(any(), any())).thenReturn(Optional.of(new Fidelizacion(800, 180)));
        when(fuentes.interacciones(any(), any())).thenReturn(Optional.of(new Interacciones(4, new BigDecimal("150"), 17, 20)));
    }

    @Test
    void calculaElValorDeCadaKpiSegunSuUnidad() {
        Map<CodigoKpi, FotografiaKpi> kpis = porCodigo(calculo.calcular(DIA));

        assertThat(kpis).hasSize(7);
        assertThat(kpis.get(CodigoKpi.K1).valor()).isEqualByComparingTo("62.00");     // 62 / 100 · 100
        assertThat(kpis.get(CodigoKpi.K2).valor()).isEqualByComparingTo("15.00");     // 9 / 60 · 100
        assertThat(kpis.get(CodigoKpi.K3).valor()).isEqualByComparingTo("350.00");    // Bs 17.500 / 50 compras
        assertThat(kpis.get(CodigoKpi.K4).valor()).isEqualByComparingTo("2604.17");   // Bs 125.000 / 48 clientes
        assertThat(kpis.get(CodigoKpi.K5).valor()).isEqualByComparingTo("22.50");     // 180 / 800 · 100
        assertThat(kpis.get(CodigoKpi.K7).valor()).isEqualByComparingTo("37.50");     // 150 h / 4 cerradas
        assertThat(kpis.get(CodigoKpi.K1).numerador()).isEqualByComparingTo("62");
        assertThat(kpis.get(CodigoKpi.K1).denominador()).isEqualByComparingTo("100");
    }

    @Test
    void unDenominadorCeroQuedaSinDatosYNoComoCero() {
        when(fuentes.fidelizacion(any(), any())).thenReturn(Optional.of(new Fidelizacion(0, 0)));

        FotografiaKpi redencion = porCodigo(calculo.calcular(DIA)).get(CodigoKpi.K5);

        assertThat(redencion.sinDatos()).isTrue();
        assertThat(redencion.valor()).isNull();
        assertThat(redencion.motivo()).isEqualTo(Motivo.SIN_DATOS);
    }

    @Test
    void unServicioCaidoDejaSusKpisNoDisponiblesYLosDemasSeCalculan() {
        when(fuentes.comportamiento(any(), any())).thenReturn(Optional.empty());

        Map<CodigoKpi, FotografiaKpi> kpis = porCodigo(calculo.calcular(DIA));

        for (CodigoKpi codigo : List.of(CodigoKpi.K1, CodigoKpi.K2, CodigoKpi.K3, CodigoKpi.K4)) {
            assertThat(kpis.get(codigo).motivo()).isEqualTo(Motivo.NO_DISPONIBLE);
            assertThat(kpis.get(codigo).valor()).isNull();
        }
        assertThat(kpis.get(CodigoKpi.K5).valor()).isEqualByComparingTo("22.50");
        assertThat(kpis.get(CodigoKpi.K7).valor()).isEqualByComparingTo("37.50");
    }

    @Test
    void laSatisfaccionEsElPorcentajeDeCalificacionesDe4Y5() {
        FotografiaKpi csat = porCodigo(calculo.calcular(DIA)).get(CodigoKpi.K6);

        assertThat(csat.valor()).isEqualByComparingTo("85.00");   // 17 de 20 calificaciones
        assertThat(csat.numerador()).isEqualByComparingTo("17");
        assertThat(csat.denominador()).isEqualByComparingTo("20");
    }

    @Test
    void sinCalificacionesLaSatisfaccionQuedaSinDatos() {
        when(fuentes.interacciones(any(), any())).thenReturn(Optional.of(new Interacciones(4, new BigDecimal("150"), 0, 0)));

        FotografiaKpi csat = porCodigo(calculo.calcular(DIA)).get(CodigoKpi.K6);

        assertThat(csat.sinDatos()).isTrue();
        assertThat(csat.motivo()).isEqualTo(Motivo.SIN_DATOS);
    }

    @Test
    void laVentanaSonLos30DiasHastaElCierreDelDiaEnLaPaz() {
        calculo.calcular(DIA);

        OffsetDateTime hasta = OffsetDateTime.parse("2026-12-01T00:00:00-04:00");
        OffsetDateTime desde = OffsetDateTime.parse("2026-11-01T00:00:00-04:00");
        verify(fuentes).comportamiento(desde, hasta);
        verify(fuentes).fidelizacion(desde, hasta);
        verify(fuentes).interacciones(desde, hasta);
    }

    private static Fraccion fraccion(String numerador, String denominador) {
        return new Fraccion(new BigDecimal(numerador), new BigDecimal(denominador));
    }

    private static Map<CodigoKpi, FotografiaKpi> porCodigo(List<FotografiaKpi> kpis) {
        return kpis.stream().collect(Collectors.toMap(FotografiaKpi::codigo, Function.identity()));
    }
}
