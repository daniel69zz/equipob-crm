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
    private final DashboardClientes dashboard;
    private final AuditoriaReportes auditoria;
    private final Clock reloj;
    private final ConsultaDashboards filtrados;
    private final ZoneId zona;

    public KpisController(ConsultaKpis consulta, DashboardClientes dashboard, AuditoriaReportes auditoria, Clock reloj,
                          @Value("${crm.kpis.zona}") ZoneId zona, ConsultaDashboards filtrados) {
        this.consulta = consulta;
        this.dashboard = dashboard;
        this.auditoria = auditoria;
        this.reloj = reloj;
        this.zona = zona;
        this.filtrados = filtrados;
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

    /**
     * SCRUM-668: dashboard de clientes (SCRUM-661) al cierre de {@code fecha}; sin fecha, el último día cerrado.
     * Exige {@code REPORTES_CONSULTAR}, como toda la ruta de reportes (criterio 4).
     */
    @GetMapping("/dashboard-clientes")
    public DashboardClientes.Dashboard dashboardClientes(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(required = false) String segmento,
            @RequestHeader("X-Usuario") String usuario) {
        LocalDate dia = fecha != null ? fecha : LocalDate.now(reloj.withZone(zona)).minusDays(1);
        if (desde != null || hasta != null || segmento != null) {
            FiltroDashboard filtro = new FiltroDashboard(desde, hasta, segmento);
            var resultado = (DashboardClientes.Dashboard) filtrados.consultar("clientes", filtro);
            filtrados.auditar("clientes", filtro, usuario);
            return resultado;
        }
        DashboardClientes.Dashboard resultado = dashboard.consultar(dia);
        auditoria.registrarDashboardClientes(usuario, dia);
        return resultado;
    }
}
