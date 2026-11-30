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
import java.util.Optional;

/**
 * Datos de los KPIs que guardan los otros servicios (SCRUM-636): compras y riesgo de abandono de
 * servicio-comportamiento, puntos de servicio-fidelizacion y resolución de servicio-interacciones. Son
 * consultas internas por la red de servicios, como las del panel de indicadores (SCRUM-471). Si un servicio
 * no responde, sus KPIs quedan como no disponibles y los demás se calculan igual.
 */
@Component
public class FuentesKpis {

    private static final Logger log = LoggerFactory.getLogger(FuentesKpis.class);

    private final RestClient comportamiento;
    private final RestClient fidelizacion;
    private final RestClient interacciones;

    public FuentesKpis(@Qualifier("comportamiento") RestClient comportamiento,
                       @Qualifier("fidelizacion") RestClient fidelizacion,
                       @Qualifier("interacciones") RestClient interacciones) {
        this.comportamiento = comportamiento;
        this.fidelizacion = fidelizacion;
        this.interacciones = interacciones;
    }

    public Optional<Comportamiento> comportamiento(OffsetDateTime desde, OffsetDateTime hasta) {
        return consultar(comportamiento, "/api/comportamiento/reportes/kpis", desde, hasta, Comportamiento.class);
    }

    public Optional<Fidelizacion> fidelizacion(OffsetDateTime desde, OffsetDateTime hasta) {
        return consultar(fidelizacion, "/api/fidelizacion/reportes/kpis", desde, hasta, Fidelizacion.class);
    }

    public Optional<Interacciones> interacciones(OffsetDateTime desde, OffsetDateTime hasta) {
        return consultar(interacciones, "/api/interacciones/reportes/kpis", desde, hasta, Interacciones.class);
    }

    /** SCRUM-668: clientes activos al cierre de la ventana y nuevos en ella, para el dashboard de clientes. */
    public Optional<Clientes> clientes(OffsetDateTime desde, OffsetDateTime hasta) {
        return consultar(comportamiento, "/api/comportamiento/reportes/clientes-dashboard", desde, hasta, Clientes.class);
    }

    private <T> Optional<T> consultar(RestClient cliente, String ruta, OffsetDateTime desde, OffsetDateTime hasta,
                                      Class<T> tipo) {
        try {
            return Optional.ofNullable(cliente.get()
                    .uri(uri -> uri.path(ruta).queryParam("desde", desde).queryParam("hasta", hasta).build())
                    .retrieve().body(tipo));
        } catch (RestClientException ex) {
            log.warn("No se pudo consultar {}; sus KPIs quedarán como no disponibles ({})", ruta,
                    ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public Optional<Clientes> clientes(OffsetDateTime desde, OffsetDateTime hasta, java.util.List<Long> clientes) {
        return filtrados("/api/comportamiento/reportes/clientes-dashboard", desde, hasta, clientes, Clientes.class);
    }
    public Optional<Comportamiento> comportamiento(OffsetDateTime desde, OffsetDateTime hasta, java.util.List<Long> clientes) {
        return filtrados("/api/comportamiento/reportes/kpis", desde, hasta, clientes, Comportamiento.class);
    }
    private <T> Optional<T> filtrados(String ruta, OffsetDateTime desde, OffsetDateTime hasta,
                                     java.util.List<Long> clientes, Class<T> tipo) {
        try {
            return Optional.ofNullable(comportamiento.post()
                    .uri(uri -> uri.path(ruta).queryParam("desde", desde).queryParam("hasta", hasta).build())
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body(new AlcanceDashboard.Clientes(clientes)).retrieve().body(tipo));
        } catch (RestClientException ex) {
            log.warn("Fuente filtrada no disponible: {}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Fraccion(BigDecimal numerador, BigDecimal denominador) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Comportamiento(Fraccion retencion, Fraccion riesgoAbandono, Fraccion ticketPromedio,
                                 Fraccion valorPorCliente) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Fidelizacion(long puntosEmitidos, long puntosRedimidos) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Interacciones(long cerradas, BigDecimal horasResolucion, long satisfechas, long calificaciones) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Clientes(long activos, long nuevos, int umbralDias) {
    }
}
