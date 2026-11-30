package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Dashboard de atención (SCRUM-688, SCRUM-664) al cierre de {@code fecha}; sin fecha, el último día cerrado. Está bajo
 * {@code /api/segmentacion/reportes/**}: el Gateway exige {@code REPORTES_CONSULTAR} y {@code PermisoReportes} lo
 * vuelve a comprobar. Cada consulta queda en la auditoría ({@code DASHBOARD_ATENCION_CONSULTADO}).
 */
@RestController
@RequestMapping("/api/segmentacion/reportes")
public class DashboardAtencionController {

    static final String OPERACION = "DASHBOARD_ATENCION_CONSULTADO";

    private final DashboardAtencion dashboard;
    private final JdbcTemplate jdbc;
    private final Clock reloj;
    private final ZoneId zona;

    public DashboardAtencionController(DashboardAtencion dashboard, JdbcTemplate jdbc, Clock reloj,
                                       @Value("${crm.kpis.zona}") ZoneId zona) {
        this.dashboard = dashboard;
        this.jdbc = jdbc;
        this.reloj = reloj;
        this.zona = zona;
    }

    @GetMapping("/dashboard-atencion")
    public DashboardAtencion.Dashboard dashboardAtencion(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate fecha,
            @RequestHeader("X-Usuario") String usuario) {
        LocalDate dia = fecha != null ? fecha : LocalDate.now(reloj.withZone(zona)).minusDays(1);
        DashboardAtencion.Dashboard resultado = dashboard.consultar(dia);
        jdbc.update("INSERT INTO auditoria.evento(usuario, operacion, entidad, entidad_id, detalle) VALUES (?, ?, ?, ?, ?)",
                usuario, OPERACION, "REPORTE", "DASHBOARD_ATENCION", "{\"fecha\":\"" + dia + "\"}");
        return resultado;
    }
}
