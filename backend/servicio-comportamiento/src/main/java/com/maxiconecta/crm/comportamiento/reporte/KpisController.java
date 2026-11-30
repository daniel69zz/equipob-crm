package com.maxiconecta.crm.comportamiento.reporte;

import com.maxiconecta.crm.comportamiento.reporte.BaseKpisComportamiento.KpisComportamiento;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;

/**
 * Datos de los KPIs de compras para el cálculo diario de servicio-segmentacion (SCRUM-636, SCRUM-634).
 * Es una consulta interna: el Gateway la deniega a los usuarios, como los clientes activos del panel
 * (SCRUM-475), y por eso no lleva el control de {@link PermisoReportes}.
 */
@RestController
@RequestMapping("/api/comportamiento/reportes")
public class KpisController {

    private final BaseKpisComportamiento base;

    public KpisController(BaseKpisComportamiento base) {
        this.base = base;
    }

    @GetMapping("/kpis")
    public KpisComportamiento kpis(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                                   @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta) {
        if (!desde.isBefore(hasta)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "desde debe ser anterior a hasta");
        }
        return base.calcular(desde, hasta);
    }

    @PostMapping("/kpis")
    public KpisComportamiento filtrados(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                                        @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta,
                                        @RequestBody AlcanceClientes alcance) {
        if (!desde.isBefore(hasta)) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Periodo invalido");
        return base.filtrados(desde, hasta, alcance);
    }
}
