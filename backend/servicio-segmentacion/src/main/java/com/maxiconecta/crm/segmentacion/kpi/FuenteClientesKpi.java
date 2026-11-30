package com.maxiconecta.crm.segmentacion.kpi;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

/**
 * Clientes del numerador de cada KPI (SCRUM-733, SCRUM-714), de la consulta interna del servicio que tiene sus datos:
 * K1 a K4 en servicio-comportamiento, K5 en servicio-fidelizacion y K6 y K7 en servicio-interacciones. Si el servicio
 * no responde, el detalle se muestra como no disponible.
 */
@Component
public class FuenteClientesKpi {

    private static final Logger log = LoggerFactory.getLogger(FuenteClientesKpi.class);

    private final RestClient comportamiento;
    private final RestClient fidelizacion;
    private final RestClient interacciones;

    public FuenteClientesKpi(@Qualifier("comportamiento") RestClient comportamiento,
                             @Qualifier("fidelizacion") RestClient fidelizacion,
                             @Qualifier("interacciones") RestClient interacciones) {
        this.comportamiento = comportamiento;
        this.fidelizacion = fidelizacion;
        this.interacciones = interacciones;
    }

    public Optional<List<ClienteKpi>> clientes(CodigoKpi codigo, OffsetDateTime desde, OffsetDateTime hasta) {
        return clientes(codigo, desde, hasta, false);
    }

    public Optional<List<ClienteKpi>> clientes(CodigoKpi codigo, OffsetDateTime desde, OffsetDateTime hasta, boolean soloClientesDelPeriodo) {
        RestClient cliente;
        String servicio;
        switch (codigo) {
            case K1, K2, K3, K4 -> { cliente = comportamiento; servicio = "comportamiento"; }
            case K5 -> { cliente = fidelizacion; servicio = "fidelizacion"; }
            default -> { cliente = interacciones; servicio = "interacciones"; }
        }
        try {
            return Optional.ofNullable(cliente.get()
                    .uri(uri -> {
                        var ruta = uri.path("/api/" + servicio + "/reportes/kpis/" + codigo.name() + "/clientes")
                                .queryParam("desde", desde).queryParam("hasta", hasta);
                        if (soloClientesDelPeriodo) ruta.queryParam("soloClientesDelPeriodo", true);
                        return ruta.build();
                    })
                    .retrieve().body(new ParameterizedTypeReference<List<ClienteKpi>>() { }));
        } catch (RestClientException ex) {
            log.warn("No se pudieron consultar los clientes de {} en {} ({})", codigo, servicio,
                    ex.getClass().getSimpleName());
            return Optional.empty();
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ClienteKpi(long clienteId, BigDecimal valor) {
    }
}
