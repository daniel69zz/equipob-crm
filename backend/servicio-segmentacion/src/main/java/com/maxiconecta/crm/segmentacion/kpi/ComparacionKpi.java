package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.Punto;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Comparación de un KPI con el periodo anterior de igual duración (SCRUM-719, SCRUM-711,
 * docs/segmentacion/kpis.md). El valor de cada periodo es su fotografía más reciente con valor: cada fotografía ya
 * resume los 30 días hasta su fecha, así que la del cierre del periodo es la que lo representa (sumarlas contaría
 * varias veces los mismos días). La variación se da en la unidad del KPI y en porcentaje, y la tendencia dice si
 * mejora o empeora según su sentido (criterio de aceptación 2).
 *
 * <p>Si el periodo anterior no tiene ninguna fotografía con valor, no se calcula la variación y se indica «sin datos
 * para comparar» (criterio de aceptación 3).
 */
public record ComparacionKpi(LocalDate anteriorDesde, LocalDate anteriorHasta, Valor actual, Valor anterior,
                             BigDecimal variacion, BigDecimal variacionPorcentual, Tendencia tendencia,
                             boolean comparable, String motivo) {

    public enum Tendencia { MEJORA, EMPEORA, IGUAL }

    static final String SIN_DATOS_ACTUAL = "Sin datos en el periodo";
    static final String SIN_DATOS_ANTERIOR = "Sin datos para comparar";

    /** Valor de un periodo: la fotografía más reciente con valor y su fecha. */
    public record Valor(LocalDate fecha, BigDecimal valor) {
    }

    /** Periodo anterior de igual duración que {@code [desde, hasta]}, que termina el día antes de {@code desde}. */
    static LocalDate[] periodoAnterior(LocalDate desde, LocalDate hasta) {
        long dias = ChronoUnit.DAYS.between(desde, hasta) + 1;
        return new LocalDate[]{desde.minusDays(dias), desde.minusDays(1)};
    }

    static ComparacionKpi calcular(LocalDate desde, LocalDate hasta, String sentido, List<Punto> serieActual,
                                   List<Punto> serieAnterior) {
        LocalDate[] anterior = periodoAnterior(desde, hasta);
        Optional<Valor> actual = ultimoConValor(serieActual);
        Optional<Valor> previo = ultimoConValor(serieAnterior);
        if (actual.isEmpty() || previo.isEmpty()) {
            return new ComparacionKpi(anterior[0], anterior[1], actual.orElse(null), previo.orElse(null), null, null,
                    null, false, actual.isEmpty() ? SIN_DATOS_ACTUAL : SIN_DATOS_ANTERIOR);
        }
        BigDecimal valorActual = actual.get().valor();
        BigDecimal valorAnterior = previo.get().valor();
        BigDecimal variacion = valorActual.subtract(valorAnterior).setScale(2, RoundingMode.HALF_UP);
        BigDecimal porcentual = valorAnterior.signum() == 0 ? null
                : variacion.multiply(BigDecimal.valueOf(100)).divide(valorAnterior.abs(), 2, RoundingMode.HALF_UP);
        return new ComparacionKpi(anterior[0], anterior[1], actual.get(), previo.get(), variacion, porcentual,
                tendencia(sentido, variacion), true, null);
    }

    static Tendencia tendencia(String sentido, BigDecimal variacion) {
        if (variacion.signum() == 0) {
            return Tendencia.IGUAL;
        }
        boolean sube = variacion.signum() > 0;
        return sube == "SUBE".equals(sentido) ? Tendencia.MEJORA : Tendencia.EMPEORA;
    }

    private static Optional<Valor> ultimoConValor(List<Punto> serie) {
        return serie.stream().filter(p -> p.valor() != null).max(Comparator.comparing(Punto::fecha))
                .map(p -> new Valor(p.fecha(), p.valor()));
    }
}
