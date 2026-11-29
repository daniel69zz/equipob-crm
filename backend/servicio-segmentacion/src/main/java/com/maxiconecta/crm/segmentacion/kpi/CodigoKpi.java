package com.maxiconecta.crm.segmentacion.kpi;

/**
 * Los 7 KPIs del CRM (SCRUM-634). El nombre, la fórmula y la fuente están en el catálogo
 * {@code segmentacion.kpi_definicion}; aquí solo la unidad, que decide cómo se calcula el valor.
 */
public enum CodigoKpi {
    K1(Unidad.PORCENTAJE),
    K2(Unidad.PORCENTAJE),
    K3(Unidad.BOLIVIANOS),
    K4(Unidad.BOLIVIANOS),
    K5(Unidad.PORCENTAJE),
    K6(Unidad.PORCENTAJE),
    K7(Unidad.HORAS);

    public enum Unidad { PORCENTAJE, BOLIVIANOS, HORAS }

    private final Unidad unidad;

    CodigoKpi(Unidad unidad) {
        this.unidad = unidad;
    }

    public Unidad unidad() {
        return unidad;
    }
}
