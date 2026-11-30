package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.reporte.AuditoriaReportes;
import com.maxiconecta.crm.segmentacion.reporte.AuditoriaReportes.CambioMetaKpi;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

/**
 * API de las metas y umbrales de los KPIs (SCRUM-693, docs/segmentacion/kpis.md). Vive bajo
 * {@code /api/segmentacion/reportes}, así que {@code reporte.PermisoReportes} ya exige {@code REPORTES_CONSULTAR}
 * para todo; cambiar o quitar una meta exige además {@code KPI_METAS_CONFIGURAR}, que el Gateway también comprueba.
 */
@RestController
@RequestMapping("/api/segmentacion/reportes/kpis/metas")
public class MetasKpiController {

    static final String PERMISO = "KPI_METAS_CONFIGURAR";

    private final ConfiguracionMetasKpi configuracion;
    private final AuditoriaReportes auditoria;

    public MetasKpiController(ConfiguracionMetasKpi configuracion, AuditoriaReportes auditoria) {
        this.configuracion = configuracion;
        this.auditoria = auditoria;
    }

    @GetMapping
    public List<MetaKpi> listar() {
        return configuracion.listar();
    }

    /** Los últimos cambios de las metas, del más reciente al más antiguo, leídos de la auditoría. */
    @GetMapping("/historial")
    public List<CambioMetaKpi> historial() {
        return auditoria.cambiosMetasKpi(50);
    }

    /**
     * SCRUM-752: el historial de la meta y el umbral de un KPI (SCRUM-718), del más reciente al más antiguo, para
     * saber por qué cambió su semáforo.
     */
    @GetMapping("/{codigo}/historial")
    public List<CambioMetaKpi> historialKpi(@PathVariable String codigo,
                                            @RequestParam(defaultValue = "100") int limite) {
        return configuracion.historial(codigo, limite);
    }

    @PutMapping("/{codigo}")
    public MetaKpi guardar(@PathVariable String codigo, @RequestBody SolicitudMetaKpi solicitud,
                           @RequestHeader("X-Usuario") String usuario,
                           @RequestHeader(value = "X-Usuario-Permisos", required = false) String permisos) {
        exigirPermiso(permisos);
        return configuracion.guardar(codigo, solicitud.meta(), solicitud.umbralAlerta(), solicitud.version(), usuario);
    }

    @DeleteMapping("/{codigo}")
    public MetaKpi eliminar(@PathVariable String codigo, @RequestParam(required = false) Integer version,
                            @RequestHeader("X-Usuario") String usuario,
                            @RequestHeader(value = "X-Usuario-Permisos", required = false) String permisos) {
        exigirPermiso(permisos);
        return configuracion.eliminar(codigo, version, usuario);
    }

    private static void exigirPermiso(String permisos) {
        if (permisos == null || Arrays.stream(permisos.split(",")).map(String::strip).noneMatch(PERMISO::equals)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Su rol no tiene permiso para configurar las metas de los KPIs");
        }
    }

    /** Meta y umbral de alerta en la unidad del KPI; {@code version}, la que se vio al cargar la pantalla. */
    public record SolicitudMetaKpi(BigDecimal meta, BigDecimal umbralAlerta, Integer version) {
    }
}
