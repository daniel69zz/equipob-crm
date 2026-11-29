package com.maxiconecta.crm.interacciones.calificacion;

/**
 * Un evento RIO-CRM-07 que no cumple el contrato o que no se puede aplicar (cliente o compra inexistente). Repetirlo
 * no lo arregla: queda {@code FALLIDO} y pasa al respaldo sin reintentos (SCRUM-648).
 */
public class EventoInvalidoException extends RuntimeException {

    public EventoInvalidoException(String causa) {
        super(causa);
    }
}
