package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.SuscripcionesResumenKpis.Suscripcion;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.Optional;

/**
 * Suscripción del usuario actual al resumen semanal de KPIs (SCRUM-749, SCRUM-717). Vive bajo
 * {@code /api/segmentacion/reportes}, así que {@code reporte.PermisoReportes} exige {@code REPORTES_CONSULTAR}: quien
 * no puede ver los KPIs en el CRM tampoco los recibe por correo. Cada usuario solo maneja su propia suscripción, la
 * del usuario que pone el Gateway en {@code X-Usuario}.
 */
@RestController
@RequestMapping("/api/segmentacion/reportes/resumen-semanal/suscripcion")
public class SuscripcionResumenKpisController {

    private final SuscripcionesResumenKpis suscripciones;

    public SuscripcionResumenKpisController(SuscripcionesResumenKpis suscripciones) {
        this.suscripciones = suscripciones;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public EstadoSuscripcion consultar(@RequestHeader("X-Usuario") String usuario) {
        return estado(usuario);
    }

    /** Suscribe al usuario. Sin correo en su usuario no hay a dónde enviar el resumen: 409 con el motivo. */
    @PutMapping
    @Transactional
    public EstadoSuscripcion suscribir(@RequestHeader("X-Usuario") String usuario) {
        if (suscripciones.correo(usuario).isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Su usuario no tiene un correo registrado; pida al administrador del CRM que lo agregue");
        }
        suscripciones.suscribir(usuario);
        return estado(usuario);
    }

    @DeleteMapping
    @Transactional
    public EstadoSuscripcion darDeBaja(@RequestHeader("X-Usuario") String usuario) {
        suscripciones.darDeBaja(usuario);
        return estado(usuario);
    }

    private EstadoSuscripcion estado(String usuario) {
        Optional<Suscripcion> suscripcion = suscripciones.buscar(usuario);
        return new EstadoSuscripcion(suscripcion.map(Suscripcion::activa).orElse(false),
                suscripcion.map(Suscripcion::correo).or(() -> suscripciones.correo(usuario)).orElse(null),
                suscripcion.filter(Suscripcion::activa).map(Suscripcion::suscritaEn).orElse(null));
    }

    /** Si el usuario recibe el resumen, a qué correo y desde cuándo. */
    public record EstadoSuscripcion(boolean suscrito, String correo, OffsetDateTime suscritaEn) {
    }
}
