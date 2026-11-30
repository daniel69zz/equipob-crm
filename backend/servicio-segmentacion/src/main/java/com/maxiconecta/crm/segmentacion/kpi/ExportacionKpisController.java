package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.Locale;

/**
 * Descarga de los KPIs en Excel o CSV (SCRUM-738, SCRUM-715). Están bajo los reportes: exigen
 * {@code REPORTES_CONSULTAR} y {@code REPORTES_EXPORTAR} en el Gateway y en {@code PermisoReportes}.
 */
@RestController
public class ExportacionKpisController {

    private final ExportacionKpis exportacion;

    public ExportacionKpisController(ExportacionKpis exportacion) {
        this.exportacion = exportacion;
    }

    @GetMapping("/api/segmentacion/reportes/kpis/exportar")
    public ResponseEntity<byte[]> serie(@RequestParam String formato,
                                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                                        @RequestParam(required = false) String segmento,
                                        @RequestHeader("X-Usuario") String usuario) {
        return descarga(exportacion.serie(new FiltroDashboard(desde, hasta, segmento), ExportacionKpis.Formato.de(formato),
                usuario));
    }

    @GetMapping("/api/segmentacion/reportes/kpis/{codigo}/clientes/exportar")
    public ResponseEntity<byte[]> clientes(@PathVariable String codigo, @RequestParam String formato,
                                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                           @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                                           @RequestParam(required = false) String segmento,
                                           @RequestParam(defaultValue = "false") boolean soloClientesDelPeriodo,
                                           @RequestHeader("X-Usuario") String usuario) {
        CodigoKpi kpi;
        try {
            kpi = CodigoKpi.valueOf(codigo.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe el KPI " + codigo);
        }
        return descarga(exportacion.clientes(kpi, new FiltroDashboard(desde, hasta, segmento),
                ExportacionKpis.Formato.de(formato), soloClientesDelPeriodo, usuario));
    }

    private static ResponseEntity<byte[]> descarga(ExportacionKpis.Archivo archivo) {
        return ResponseEntity.ok().contentType(archivo.formato().tipo())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(archivo.nombre()).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(archivo.contenido());
    }
}
