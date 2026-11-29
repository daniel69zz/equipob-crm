package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.SerieKpis;
import com.maxiconecta.crm.segmentacion.reporte.AuditoriaReportes;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Consulta de los KPIs por rango de fechas (SCRUM-638, docs/segmentacion/kpis.md). Vive bajo
 * {@code /api/segmentacion/reportes}, así que tiene el permiso de los reportes ({@code REPORTES_CONSULTAR}):
 * el Gateway lo exige y el servicio lo vuelve a comprobar en {@code reporte.PermisoReportes}. Sin fechas
 * devuelve los últimos 30 días cerrados.
 */
@RestController
@RequestMapping("/api/segmentacion/reportes")
public class KpisController {

    private final ConsultaKpis consulta;
    private final AuditoriaReportes auditoria;
    private final Clock reloj;
    private final ZoneId zona;

    public KpisController(ConsultaKpis consulta, AuditoriaReportes auditoria, Clock reloj,
                          @Value("${crm.kpis.zona}") ZoneId zona) {
        this.consulta = consulta;
        this.auditoria = auditoria;
        this.reloj = reloj;
        this.zona = zona;
    }

    @GetMapping("/kpis")
    public SerieKpis kpis(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                          @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                          @RequestHeader("X-Usuario") String usuario) {
        LocalDate fin = hasta != null ? hasta : LocalDate.now(reloj.withZone(zona)).minusDays(1);
        LocalDate inicio = desde != null ? desde : fin.minusDays(29);
        SerieKpis serie = consulta.consultar(inicio, fin);
        auditoria.registrarKpis(usuario, inicio, fin);
        return serie;
    }
}
