package com.maxiconecta.crm.segmentacion.kpi;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;

/**
 * Valor de un KPI en un día cerrado (SCRUM-634, tabla {@code segmentacion.kpi_fotografia}). Un KPI sin datos
 * guarda {@code valor} nulo y su {@code motivo}, nunca 0 (criterio de aceptación 3).
 */
public record FotografiaKpi(LocalDate fecha, CodigoKpi codigo, BigDecimal valor, BigDecimal numerador,
                            BigDecimal denominador, Motivo motivo, OffsetDateTime ventanaDesde,
                            OffsetDateTime ventanaHasta) {

    /** Por qué un KPI quedó sin valor. */
    public enum Motivo {
        /** El denominador es 0: no hubo actividad en la ventana. */
        SIN_DATOS,
        /** El servicio que da sus datos no respondió; se recalcula si el proceso vuelve a correr. */
        NO_DISPONIBLE,
        /** Todavía no existe el dato de origen. Se usó para K6 hasta que llegaron las calificaciones (SCRUM-643). */
        FUENTE_PENDIENTE
    }

    public boolean sinDatos() {
        return valor == null;
    }

    /**
     * Valor a partir de numerador y denominador: porcentaje con dos decimales o promedio con dos decimales,
     * según la unidad del KPI. Con denominador 0 queda sin datos.
     */
    static FotografiaKpi calcular(LocalDate fecha, CodigoKpi codigo, BigDecimal numerador, BigDecimal denominador,
                                  OffsetDateTime desde, OffsetDateTime hasta) {
        if (denominador == null || denominador.signum() == 0) {
            return new FotografiaKpi(fecha, codigo, null, numerador, denominador, Motivo.SIN_DATOS, desde, hasta);
        }
        BigDecimal base = codigo.unidad() == CodigoKpi.Unidad.PORCENTAJE
                ? numerador.multiply(BigDecimal.valueOf(100)) : numerador;
        BigDecimal valor = base.divide(denominador, 2, RoundingMode.HALF_UP);
        return new FotografiaKpi(fecha, codigo, valor, numerador, denominador, null, desde, hasta);
    }

    static FotografiaKpi sinValor(LocalDate fecha, CodigoKpi codigo, Motivo motivo, OffsetDateTime desde,
                                  OffsetDateTime hasta) {
        return new FotografiaKpi(fecha, codigo, null, null, null, motivo, desde, hasta);
    }
}
