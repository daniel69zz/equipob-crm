package com.maxiconecta.crm.segmentacion.kpi;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;

/**
 * Datos de puntos del dashboard de fidelización (SCRUM-681): la consulta interna de servicio-fidelizacion
 * (SCRUM-680). Si no responde, el dashboard muestra sus indicadores como no disponibles.
 */
@Component
public class FuenteDashboardFidelizacion {

    private static final Logger log = LoggerFactory.getLogger(FuenteDashboardFidelizacion.class);

    private final RestClient fidelizacion;
    private final ZoneId zona;

    public FuenteDashboardFidelizacion(@Qualifier("fidelizacion") RestClient fidelizacion,
                                       @Value("${crm.kpis.zona}") ZoneId zona) {
        this.fidelizacion = fidelizacion;
        this.zona = zona;
    }

    public Optional<Datos> consultar(OffsetDateTime desde, OffsetDateTime hasta) {
        try {
            return Optional.ofNullable(fidelizacion.get()
                    .uri(uri -> uri.path("/api/fidelizacion/reportes/dashboard-fidelizacion")
                            .queryParam("desde", desde).queryParam("hasta", hasta).queryParam("zona", zona.getId())
                            .build())
                    .retrieve().body(Datos.class));
        } catch (RestClientException ex) {
            log.warn("No se pudo consultar el dashboard de fidelización en fidelizacion ({})",
                    ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public Optional<Datos> consultar(OffsetDateTime desde, OffsetDateTime hasta, List<Long> clientes) {
        try {
            return Optional.ofNullable(fidelizacion.post()
                    .uri(uri -> uri.path("/api/fidelizacion/reportes/dashboard-fidelizacion")
                            .queryParam("desde", desde).queryParam("hasta", hasta).queryParam("zona", zona.getId()).build())
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body(new AlcanceDashboard.Clientes(clientes)).retrieve().body(Datos.class));
        } catch (RestClientException ex) {
            log.warn("Fuente filtrada no disponible: {}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Datos(Movimientos totales, List<Mes> meses, List<ConteoNivel> niveles) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Mes(String mes, Movimientos movimientos) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Movimientos(long emitidos, long redimidos, long revertidos, long caducados, Ajustes ajustes) {

        static final Movimientos NINGUNO = new Movimientos(0, 0, 0, 0, new Ajustes(0, 0, 0));
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Ajustes(long cantidad, long sumados, long restados) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ConteoNivel(String nivel, long clientes) {
    }
}
