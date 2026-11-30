package com.maxiconecta.crm.segmentacion.kpi;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Datos de atención del dashboard (SCRUM-688): la consulta interna de servicio-interacciones. Si no responde, el
 * dashboard muestra sus indicadores como no disponibles.
 */
@Component
public class FuenteDashboardAtencion {

    private static final Logger log = LoggerFactory.getLogger(FuenteDashboardAtencion.class);

    private final RestClient interacciones;

    public FuenteDashboardAtencion(@Qualifier("interacciones") RestClient interacciones) {
        this.interacciones = interacciones;
    }

    public Optional<Datos> consultar(OffsetDateTime desde, OffsetDateTime hasta) {
        try {
            return Optional.ofNullable(interacciones.get()
                    .uri(uri -> uri.path("/api/interacciones/reportes/dashboard-atencion")
                            .queryParam("desde", desde).queryParam("hasta", hasta).build())
                    .retrieve().body(Datos.class));
        } catch (RestClientException ex) {
            log.warn("No se pudo consultar el dashboard de atención en interacciones ({})", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public Optional<Datos> consultar(OffsetDateTime desde, OffsetDateTime hasta, List<Long> clientes) {
        try {
            return Optional.ofNullable(interacciones.post()
                    .uri(uri -> uri.path("/api/interacciones/reportes/dashboard-atencion")
                            .queryParam("desde", desde).queryParam("hasta", hasta).build())
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body(new AlcanceDashboard.Clientes(clientes)).retrieve().body(Datos.class));
        } catch (RestClientException ex) {
            log.warn("Fuente filtrada no disponible: {}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Datos(Satisfaccion satisfaccion, Resolucion resolucion, List<Carga> carga) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Satisfaccion(long satisfechas, long calificaciones) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Resolucion(long cerradas, BigDecimal horas, long porCalificacion) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Carga(String responsable, String tipo, long abiertas, long enProceso) {
    }
}
