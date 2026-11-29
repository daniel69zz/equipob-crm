package com.maxiconecta.crm.segmentacion.kpi;

import java.math.BigDecimal;
import java.util.Optional;

/**
 * Coherencia de la meta y el umbral de alerta de un KPI (SCRUM-693, criterio de aceptación 2 de SCRUM-665). Devuelve
 * el motivo del rechazo en palabras del usuario, o vacío si los valores son válidos. La base vuelve a comprobar el
 * sentido con el disparador de {@code V9__kpi_meta.sql}.
 */
public final class ReglasMetaKpi {

    static final BigDecimal CIEN = BigDecimal.valueOf(100);
    /** {@code NUMERIC(14,2)}: hasta 12 dígitos enteros. */
    static final BigDecimal MAXIMO = new BigDecimal("999999999999.99");

    private ReglasMetaKpi() {
    }

    public static Optional<String> validar(String codigo, String nombre, String unidad, String sentido,
                                           BigDecimal meta, BigDecimal umbral) {
        if (meta == null || umbral == null) {
            return Optional.of("Indique la meta y el umbral de alerta");
        }
        if (meta.signum() < 0 || umbral.signum() < 0) {
            return Optional.of("La meta y el umbral de alerta no pueden ser negativos");
        }
        if (meta.stripTrailingZeros().scale() > 2 || umbral.stripTrailingZeros().scale() > 2) {
            return Optional.of("Use como máximo 2 decimales en la meta y el umbral de alerta");
        }
        if (meta.compareTo(MAXIMO) > 0 || umbral.compareTo(MAXIMO) > 0) {
            return Optional.of("La meta y el umbral de alerta son demasiado grandes");
        }
        if ("PORCENTAJE".equals(unidad) && (meta.compareTo(CIEN) > 0 || umbral.compareTo(CIEN) > 0)) {
            return Optional.of(codigo + " " + nombre + " es un porcentaje: la meta y el umbral de alerta no pueden pasar "
                    + "de 100");
        }
        if ("SUBE".equals(sentido) && umbral.compareTo(meta) >= 0) {
            return Optional.of(codigo + " " + nombre + " mejora cuando sube: el umbral de alerta (" + umbral.toPlainString()
                    + ") debe ser menor que la meta (" + meta.toPlainString() + ")");
        }
        if ("BAJA".equals(sentido) && umbral.compareTo(meta) <= 0) {
            return Optional.of(codigo + " " + nombre + " mejora cuando baja: el umbral de alerta (" + umbral.toPlainString()
                    + ") debe ser mayor que la meta (" + meta.toPlainString() + ")");
        }
        return Optional.empty();
    }
}
