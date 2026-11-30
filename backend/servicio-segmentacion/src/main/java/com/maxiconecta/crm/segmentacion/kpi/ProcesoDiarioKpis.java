package com.maxiconecta.crm.segmentacion.kpi;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * Proceso diario de KPIs (SCRUM-637): a la 01:00 de la zona del negocio calcula los 7 KPIs del día que
 * acaba de cerrar y guarda su fotografía (criterio de aceptación 1 de SCRUM-634). Es idempotente: si corre
 * dos veces el mismo día, la segunda fotografía reemplaza a la primera (criterio 2); así un KPI que quedó
 * no disponible porque un servicio estaba caído se corrige volviendo a ejecutarlo.
 */
@Component
public class ProcesoDiarioKpis {

    private static final Logger log = LoggerFactory.getLogger(ProcesoDiarioKpis.class);

    private final CalculoKpis calculo;
    private final FotografiasKpi fotografias;
    private final AlertasKpi alertas;
    private final Clock reloj;
    private final ZoneId zona;

    public ProcesoDiarioKpis(CalculoKpis calculo, FotografiasKpi fotografias, AlertasKpi alertas, Clock reloj,
                             @Value("${crm.kpis.zona}") ZoneId zona) {
        this.calculo = calculo;
        this.fotografias = fotografias;
        this.alertas = alertas;
        this.reloj = reloj;
        this.zona = zona;
    }

    @Scheduled(cron = "${crm.kpis.cron}", zone = "${crm.kpis.zona}")
    @Transactional
    public void ejecutar() {
        calcularDia(LocalDate.now(reloj.withZone(zona)).minusDays(1));
    }

    /** Calcula y guarda los KPIs de {@code fecha}; reemplaza lo que hubiera de ese día. */
    @Transactional
    public List<FotografiaKpi> calcularDia(LocalDate fecha) {
        fotografias.bloquearDia(fecha);
        List<FotografiaKpi> kpis = calculo.calcular(fecha);
        fotografias.guardar(kpis);
        log.info("KPIs del {} guardados: {} con valor, {} sin datos", fecha,
                kpis.stream().filter(k -> !k.sinDatos()).count(), kpis.stream().filter(FotografiaKpi::sinDatos).count());
        // SCRUM-700: con las fotografías guardadas, las alertas de los KPIs que quedaron en rojo (SCRUM-666).
        alertas.evaluar(fecha, kpis);
        return kpis;
    }
}
