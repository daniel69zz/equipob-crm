package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDate;

@RestController
public class ExportacionDashboardsController {
    private final ExportacionDashboards exportaciones;
    public ExportacionDashboardsController(ExportacionDashboards exportaciones) { this.exportaciones = exportaciones; }
    @GetMapping("/api/segmentacion/reportes/dashboard-{tipo}/exportar")
    public ResponseEntity<byte[]> exportar(@PathVariable String tipo,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
            @RequestParam(required = false) String segmento, @RequestHeader("X-Usuario") String usuario) {
        var archivo = exportaciones.exportar(tipo, new FiltroDashboard(desde, hasta, segmento), usuario);
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_PDF)
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(archivo.nombre()).build().toString())
                .header(HttpHeaders.CACHE_CONTROL, "no-store").body(archivo.contenido());
    }
}
