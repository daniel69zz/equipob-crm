package com.maxiconecta.crm.interacciones.calificacion;

import com.maxiconecta.crm.interacciones.calificacion.RegistroCalificaciones.Calificacion;
import com.maxiconecta.crm.interacciones.comun.IdentidadGateway;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Calificaciones post-compra de un cliente para su ficha (SCRUM-649, criterio de aceptación 5 de SCRUM-643): la
 * más reciente primero, con su comentario y el reclamo que creó si fue baja. Las ve quien consulta las interacciones
 * ({@code INTERACCIONES_CONSULTAR}).
 */
@RestController
@RequestMapping("/api/interacciones/clientes/{clienteId}/calificaciones")
public class CalificacionesController {

    static final int LIMITE_MAXIMO = 50;

    private final RegistroCalificaciones calificaciones;

    public CalificacionesController(RegistroCalificaciones calificaciones) {
        this.calificaciones = calificaciones;
    }

    @GetMapping
    public List<Calificacion> calificaciones(@PathVariable long clienteId,
                                             @RequestParam(defaultValue = "5") int limite, HttpServletRequest http) {
        IdentidadGateway.consulta(http);
        if (limite < 1 || limite > LIMITE_MAXIMO) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El límite debe estar entre 1 y " + LIMITE_MAXIMO);
        }
        return calificaciones.delCliente(clienteId, limite);
    }
}
