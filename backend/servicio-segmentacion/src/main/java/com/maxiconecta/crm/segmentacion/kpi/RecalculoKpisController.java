package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Arrays;

/** SCRUM-761: administración de fotografías; PermisoReportes exige identidad y REPORTES_CONSULTAR. */
@RestController
@RequestMapping("/api/segmentacion/reportes/kpis/recalculo")
public class RecalculoKpisController {
    private final RecalculoKpis servicio;

    public RecalculoKpisController(RecalculoKpis servicio) { this.servicio = servicio; }

    @GetMapping
    public RecalculoKpis.Limites limites(@RequestHeader(value = "X-Usuario-Rol", required = false) String rol,
                                        @RequestHeader(value = "X-Usuario-Permisos", required = false) String permisos) {
        exigirAdministrador(rol, permisos);
        return servicio.limites();
    }

    @PostMapping
    public RecalculoKpis.Resultado recalcular(@RequestBody Solicitud solicitud,
                                             @RequestHeader("X-Usuario") String usuario,
                                             @RequestHeader(value = "X-Usuario-Rol", required = false) String rol,
                                             @RequestHeader(value = "X-Usuario-Permisos", required = false) String permisos) {
        exigirAdministrador(rol, permisos);
        return servicio.recalcular(solicitud.fecha(), usuario);
    }

    private static void exigirAdministrador(String rol, String permisos) {
        if (!"ADMINISTRADOR_CRM".equals(rol) || permisos == null
                || Arrays.stream(permisos.split(",")).map(String::strip).noneMatch("KPI_METAS_CONFIGURAR"::equals)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Solo el Administrador de CRM con permiso de configurar KPIs puede recalcularlos");
        }
    }

    public record Solicitud(LocalDate fecha) { }
}
