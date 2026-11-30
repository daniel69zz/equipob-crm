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
 * Datos de compras del dashboard comercial (SCRUM-674): la consulta interna de servicio-comportamiento. Si no
 * responde, el dashboard muestra sus indicadores como no disponibles.
 */
@Component
public class FuenteDashboardComercial {

    private static final Logger log = LoggerFactory.getLogger(FuenteDashboardComercial.class);

    private final RestClient comportamiento;

    public FuenteDashboardComercial(@Qualifier("comportamiento") RestClient comportamiento) {
        this.comportamiento = comportamiento;
    }

    public Optional<Datos> consultar(OffsetDateTime desde, OffsetDateTime hasta) {
        try {
            return Optional.ofNullable(comportamiento.get()
                    .uri(uri -> uri.path("/api/comportamiento/reportes/dashboard-comercial")
                            .queryParam("desde", desde).queryParam("hasta", hasta).build())
                    .retrieve().body(Datos.class));
        } catch (RestClientException ex) {
            log.warn("No se pudo consultar el dashboard comercial en comportamiento ({})", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    public Optional<Datos> consultar(OffsetDateTime desde, OffsetDateTime hasta, List<Long> clientes) {
        try {
            return Optional.ofNullable(comportamiento.post()
                    .uri(uri -> uri.path("/api/comportamiento/reportes/dashboard-comercial")
                            .queryParam("desde", desde).queryParam("hasta", hasta).build())
                    .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                    .body(new AlcanceDashboard.Clientes(clientes)).retrieve().body(Datos.class));
        } catch (RestClientException ex) {
            log.warn("Fuente filtrada no disponible: {}", ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Datos(Ventana ventana, Acumulado acumulado, List<VentaCategoria> categorias,
                        List<ClienteValor> clientesTop, long comprasAnuladas) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Ventana(long compras, BigDecimal monto, long clientes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Acumulado(BigDecimal monto, long clientes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VentaCategoria(String categoria, long compras, BigDecimal monto, boolean sinCategoria) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ClienteValor(long clienteId, long compras, BigDecimal monto) {
    }
}
