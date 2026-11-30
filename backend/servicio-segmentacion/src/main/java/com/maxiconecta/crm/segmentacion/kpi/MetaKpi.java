package com.maxiconecta.crm.segmentacion.kpi;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Meta y umbral de alerta de un KPI del catálogo (SCRUM-665, tabla {@code segmentacion.kpi_meta}). Un KPI sin meta
 * configurada trae {@code meta}, {@code umbralAlerta} y {@code version} nulos: el dashboard lo muestra en gris.
 *
 * <p>{@code sentido} decide cómo se lee el umbral: si el KPI mejora al SUBIR, por debajo del umbral está en rojo; si
 * mejora al BAJAR, por encima.
 */
public record MetaKpi(String codigo, String nombre, String unidad, String sentido, BigDecimal meta,
                      BigDecimal umbralAlerta, Integer version, String actualizadoPor, OffsetDateTime actualizadoEn) {

    public boolean configurada() {
        return meta != null;
    }
}
