package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** SCRUM-705: días inclusivos; el mismo alcance para tarjetas, gráficos y PDF. */
public record FiltroDashboard(LocalDate desde, LocalDate hasta, String segmento) {
    public FiltroDashboard {
        if (desde == null || hasta == null || desde.isAfter(hasta)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La fecha inicial no puede ser posterior a la final; indique ambas fechas");
        }
        if (ChronoUnit.DAYS.between(desde, hasta) >= 366) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El periodo no puede superar 366 días");
        }
        segmento = segmento == null || segmento.isBlank() ? null : segmento.strip();
        if (segmento != null && segmento.length() > 100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El segmento no puede superar 100 caracteres");
        }
    }
    public long dias() { return ChronoUnit.DAYS.between(desde, hasta) + 1; }
    public FiltroDashboard anterior() { return new FiltroDashboard(desde.minusDays(dias()), desde.minusDays(1), segmento); }
}
