package com.maxiconecta.crm.segmentacion.kpi;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Color del KPI en los dashboards según su meta y su umbral de alerta (SCRUM-694, criterios 3 y 4 de SCRUM-665). Se
 * evalúa sobre el último valor del periodo consultado.
 *
 * <ul>
 *   <li>Mejora al SUBIR: verde si el valor llega a la meta, amarillo si está entre el umbral y la meta, rojo si está
 *       por debajo del umbral.</li>
 *   <li>Mejora al BAJAR: verde si no pasa de la meta, amarillo si está entre la meta y el umbral, rojo si pasa el
 *       umbral.</li>
 *   <li>Gris, sin semáforo: el KPI no tiene meta ({@code SIN_META}) o no tiene valor en el periodo
 *       ({@code SIN_DATOS}).</li>
 * </ul>
 *
 * El valor igual al umbral es amarillo: la alerta es «menor que» el umbral en un KPI que sube y «mayor que» en uno
 * que baja, como en docs/segmentacion/kpis.md.
 */
public record SemaforoKpi(Color color, LocalDate fecha, BigDecimal valor, BigDecimal meta, BigDecimal umbralAlerta,
                          Motivo motivo) {

    public enum Color { VERDE, AMARILLO, ROJO, GRIS }

    /** Por qué un KPI quedó en gris. */
    public enum Motivo { SIN_META, SIN_DATOS }

    public static SemaforoKpi evaluar(String sentido, LocalDate fecha, BigDecimal valor, BigDecimal meta,
                                      BigDecimal umbral) {
        if (meta == null || umbral == null) {
            return new SemaforoKpi(Color.GRIS, fecha, valor, null, null, Motivo.SIN_META);
        }
        if (valor == null) {
            return new SemaforoKpi(Color.GRIS, fecha, null, meta, umbral, Motivo.SIN_DATOS);
        }
        return new SemaforoKpi(color(sentido, valor, meta, umbral), fecha, valor, meta, umbral, null);
    }

    static Color color(String sentido, BigDecimal valor, BigDecimal meta, BigDecimal umbral) {
        // Un KPI que mejora al bajar se evalúa como uno que sube con los signos invertidos.
        int signo = "BAJA".equals(sentido) ? -1 : 1;
        BigDecimal v = valor.multiply(BigDecimal.valueOf(signo));
        if (v.compareTo(meta.multiply(BigDecimal.valueOf(signo))) >= 0) {
            return Color.VERDE;
        }
        return v.compareTo(umbral.multiply(BigDecimal.valueOf(signo))) >= 0 ? Color.AMARILLO : Color.ROJO;
    }
}
