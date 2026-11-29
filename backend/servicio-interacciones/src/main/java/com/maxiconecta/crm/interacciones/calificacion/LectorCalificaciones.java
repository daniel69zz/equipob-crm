package com.maxiconecta.crm.interacciones.calificacion;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Component;

import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.UUID;

/**
 * Lee y valida el JSON de una calificación post-compra RIO-CRM-07 (SCRUM-646). Aplica las reglas del contrato
 * (docs/contratos-eventos/RIO-CRM-07-calificacion-compra.md); los campos desconocidos se ignoran.
 */
@Component
public class LectorCalificaciones {

    static final String TIPO_EVENTO = "COMPRA_CALIFICADA";
    static final int LARGO_ID = 64;
    static final int LARGO_COMENTARIO = 500;

    private final ObjectMapper json;

    public LectorCalificaciones(ObjectMapper json) {
        this.json = json;
    }

    /** @throws EventoInvalidoException con la regla incumplida */
    public EventoCalificacion leer(String contenido) {
        JsonNode raiz;
        try {
            raiz = json.readTree(contenido);
        } catch (JsonProcessingException ex) {
            throw new EventoInvalidoException("El mensaje no es un JSON válido");
        }
        if (raiz == null || !raiz.isObject()) {
            throw new EventoInvalidoException("El mensaje no es un JSON válido");
        }
        String idEvento = texto(raiz, "idEvento", LARGO_ID);
        try {
            UUID.fromString(idEvento);
        } catch (IllegalArgumentException ex) {
            throw new EventoInvalidoException("idEvento debe ser un UUID");
        }
        if (!TIPO_EVENTO.equals(texto(raiz, "tipoEvento", LARGO_ID))) {
            throw new EventoInvalidoException("tipoEvento debe ser " + TIPO_EVENTO);
        }
        fecha(raiz, "fechaEmision");
        JsonNode calificacion = raiz.get("calificacion");
        if (calificacion == null || !calificacion.isObject()) {
            throw new EventoInvalidoException("Falta calificacion");
        }
        String idCompra = texto(calificacion, "calificacion.idCompra", LARGO_ID);
        String idCliente = texto(calificacion, "calificacion.idCliente", LARGO_ID);
        JsonNode puntaje = calificacion.get("puntaje");
        if (puntaje == null || !puntaje.isIntegralNumber()) {
            throw new EventoInvalidoException("calificacion.puntaje debe ser un entero de 1 a 5");
        }
        if (puntaje.asInt() < 1 || puntaje.asInt() > 5) {
            throw new EventoInvalidoException("El puntaje debe estar entre 1 y 5 (llegó " + puntaje.asText() + ")");
        }
        return new EventoCalificacion(idEvento, idCompra, idCliente, puntaje.asInt(), comentario(calificacion),
                fecha(calificacion, "calificacion.fecha"));
    }

    private static String texto(JsonNode nodo, String campo, int largo) {
        JsonNode valor = nodo.get(campo.substring(campo.lastIndexOf('.') + 1));
        if (valor == null || !valor.isTextual() || valor.asText().isBlank()) {
            throw new EventoInvalidoException("Falta " + campo);
        }
        if (valor.asText().length() > largo) {
            throw new EventoInvalidoException(campo + " supera los " + largo + " caracteres");
        }
        return valor.asText().strip();
    }

    private static String comentario(JsonNode calificacion) {
        JsonNode valor = calificacion.get("comentario");
        if (valor == null || valor.isNull()) {
            return null;
        }
        if (!valor.isTextual()) {
            throw new EventoInvalidoException("calificacion.comentario debe ser texto");
        }
        String comentario = valor.asText().strip();
        if (comentario.length() > LARGO_COMENTARIO) {
            throw new EventoInvalidoException("calificacion.comentario supera los " + LARGO_COMENTARIO + " caracteres");
        }
        return comentario.isEmpty() ? null : comentario;
    }

    private static OffsetDateTime fecha(JsonNode nodo, String campo) {
        String valor = texto(nodo, campo, LARGO_ID);
        try {
            return OffsetDateTime.parse(valor);
        } catch (DateTimeParseException ex) {
            throw new EventoInvalidoException(campo + " debe ser una fecha ISO-8601 con zona");
        }
    }
}
