package com.maxiconecta.crm.interacciones.monitoreo;

import com.maxiconecta.crm.interacciones.calificacion.IngestaCalificaciones;
import com.maxiconecta.crm.interacciones.comun.IdentidadGateway;
import com.maxiconecta.crm.interacciones.comun.IdentidadGateway.Identidad;
import com.maxiconecta.crm.interacciones.monitoreo.MonitoreoCalificaciones.Detalle;
import com.maxiconecta.crm.interacciones.monitoreo.MonitoreoCalificaciones.Entrega;
import com.maxiconecta.crm.interacciones.monitoreo.MonitoreoCalificaciones.Resumen;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDate;
import java.util.List;

/**
 * Monitoreo de los eventos RIO-CRM-07 recibidos de Marketplace y Ventas (SCRUM-729, SCRUM-713): resumen del día,
 * entregas fallidas pendientes, el detalle con el motivo y el mensaje original, y el reproceso. Exige
 * {@code EVENTOS_REPROCESAR}, como la bitácora de eventos de venta.
 */
@RestController
@RequestMapping("/api/interacciones/eventos/calificaciones")
public class MonitoreoCalificacionesController {

    static final int LIMITE_MAXIMO = 100;

    private static final Logger log = LoggerFactory.getLogger(MonitoreoCalificacionesController.class);

    private final MonitoreoCalificaciones monitoreo;
    private final IngestaCalificaciones ingesta;

    public MonitoreoCalificacionesController(MonitoreoCalificaciones monitoreo, IngestaCalificaciones ingesta) {
        this.monitoreo = monitoreo;
        this.ingesta = ingesta;
    }

    @GetMapping("/resumen")
    public Resumen resumen(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dia,
                           HttpServletRequest http) {
        IdentidadGateway.eventos(http);
        return monitoreo.resumen(dia == null ? monitoreo.hoy() : dia);
    }

    @GetMapping("/fallidos")
    public List<Entrega> fallidos(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate dia,
                                  @RequestParam(defaultValue = "50") int limite, HttpServletRequest http) {
        IdentidadGateway.eventos(http);
        if (limite < 1 || limite > LIMITE_MAXIMO) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El límite debe estar entre 1 y " + LIMITE_MAXIMO);
        }
        return monitoreo.fallidas(dia == null ? monitoreo.hoy() : dia, limite);
    }

    @GetMapping("/{id}")
    public Detalle detalle(@PathVariable long id, HttpServletRequest http) {
        IdentidadGateway.eventos(http);
        return buscar(id);
    }

    /**
     * Vuelve a procesar el mensaje original de una entrega fallida pendiente (criterio 3). La idempotencia de la
     * ingesta impide duplicar la calificación o el reclamo. Responde la entrega nueva con su resultado.
     */
    @PostMapping("/{id}/reprocesar")
    public Detalle reprocesar(@PathVariable long id, HttpServletRequest http) {
        Identidad identidad = IdentidadGateway.eventos(http);
        Detalle fallida = buscar(id);
        if (!fallida.entrega().pendiente()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Solo se reprocesa una entrega fallida que aún no se resolvió");
        }
        long nueva = ingesta.reprocesar(id, fallida.contenido(), identidad.usuario());
        log.info("{} reprocesó la calificación {} como la entrega {}", identidad.usuario(), id, nueva);
        return buscar(nueva);
    }

    private Detalle buscar(long id) {
        return monitoreo.detalle(id).orElseThrow(() ->
                new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe la entrega " + id));
    }
}
