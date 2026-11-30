package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

@RestController
public class FiltrosDashboardsController {
    private final AlcanceDashboard alcance;
    private final Clock reloj;
    private final ZoneId zona;
    private final int dias;
    public FiltrosDashboardsController(AlcanceDashboard alcance, Clock reloj,
                                       @Value("${crm.kpis.zona}") ZoneId zona,
                                       @Value("${crm.kpis.ventana-dias}") int dias) {
        this.alcance = alcance; this.reloj = reloj; this.zona = zona; this.dias = dias;
    }
    @GetMapping("/api/segmentacion/reportes/dashboard-filtros")
    public Opciones opciones() {
        LocalDate hasta = LocalDate.now(reloj.withZone(zona)).minusDays(1);
        return new Opciones(hasta.minusDays(dias - 1L), hasta, alcance.segmentos());
    }
    public record Opciones(LocalDate desde, LocalDate hasta, List<String> segmentos) { }
}
