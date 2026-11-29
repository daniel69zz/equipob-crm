package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.FotografiaKpi.Motivo;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Comportamiento;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Fraccion;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Interacciones;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Calcula los 7 KPIs de un día cerrado (SCRUM-636, docs/segmentacion/kpis.md). La ventana termina al
 * empezar el día siguiente en la zona del negocio y dura {@code crm.kpis.ventana-dias} días: así cada
 * fotografía resume los últimos 30 días hasta el cierre de ese día. Cada servicio da numerador y
 * denominador; aquí se calcula el valor con la misma regla para todos.
 */
@Service
public class CalculoKpis {

    private final FuentesKpis fuentes;
    private final ZoneId zona;
    private final int ventanaDias;

    public CalculoKpis(FuentesKpis fuentes, @Value("${crm.kpis.zona}") ZoneId zona,
                       @Value("${crm.kpis.ventana-dias}") int ventanaDias) {
        this.fuentes = fuentes;
        this.zona = zona;
        this.ventanaDias = ventanaDias;
    }

    public List<FotografiaKpi> calcular(LocalDate fecha) {
        OffsetDateTime hasta = fecha.plusDays(1).atStartOfDay(zona).toOffsetDateTime();
        OffsetDateTime desde = hasta.minusDays(ventanaDias);
        List<FotografiaKpi> kpis = new ArrayList<>();

        Optional<Comportamiento> compras = fuentes.comportamiento(desde, hasta);
        kpis.add(deFraccion(fecha, CodigoKpi.K1, compras.map(Comportamiento::retencion), desde, hasta));
        kpis.add(deFraccion(fecha, CodigoKpi.K2, compras.map(Comportamiento::riesgoAbandono), desde, hasta));
        kpis.add(deFraccion(fecha, CodigoKpi.K3, compras.map(Comportamiento::ticketPromedio), desde, hasta));
        kpis.add(deFraccion(fecha, CodigoKpi.K4, compras.map(Comportamiento::valorPorCliente), desde, hasta));

        kpis.add(deFraccion(fecha, CodigoKpi.K5, fuentes.fidelizacion(desde, hasta).map(puntos -> new Fraccion(
                BigDecimal.valueOf(puntos.puntosRedimidos()), BigDecimal.valueOf(puntos.puntosEmitidos()))),
                desde, hasta));

        // K6 y K7 salen de servicio-interacciones: las calificaciones post-compra RIO-CRM-07 (SCRUM-643) y la
        // resolución de consultas y reclamos.
        Optional<Interacciones> atencion = fuentes.interacciones(desde, hasta);
        kpis.add(deFraccion(fecha, CodigoKpi.K6, atencion.map(a -> new Fraccion(
                BigDecimal.valueOf(a.satisfechas()), BigDecimal.valueOf(a.calificaciones()))), desde, hasta));
        kpis.add(deFraccion(fecha, CodigoKpi.K7, atencion.map(a -> new Fraccion(
                a.horasResolucion(), BigDecimal.valueOf(a.cerradas()))), desde, hasta));
        return kpis;
    }

    private static FotografiaKpi deFraccion(LocalDate fecha, CodigoKpi codigo, Optional<Fraccion> fraccion,
                                            OffsetDateTime desde, OffsetDateTime hasta) {
        return fraccion.map(f -> FotografiaKpi.calcular(fecha, codigo, f.numerador(), f.denominador(), desde, hasta))
                .orElseGet(() -> FotografiaKpi.sinValor(fecha, codigo, Motivo.NO_DISPONIBLE, desde, hasta));
    }
}
