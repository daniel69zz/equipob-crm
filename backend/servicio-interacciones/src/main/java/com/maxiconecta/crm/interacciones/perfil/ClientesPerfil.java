package com.maxiconecta.crm.interacciones.perfil;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Consulta el perfil del cliente en servicio-perfil ({@code GET /api/perfil/clientes/{id}}): comprueba que exista
 * antes de guardar una interacción (SCRUM-432) y da sus identificadores en Marketplace y Ventas para buscar sus
 * compras (SCRUM-53).
 */
@Component
public class ClientesPerfil {

    private final RestClient http;

    public ClientesPerfil(@Qualifier("perfil") RestClient http) {
        this.http = http;
    }

    /**
     * @return si el cliente existe
     * @throws ResponseStatusException 503 si el servicio de Perfil no responde: la interacción no se guarda
     */
    public boolean existe(long clienteId) {
        return identificadores(clienteId).isPresent();
    }

    /**
     * @return los identificadores del cliente en Marketplace y Ventas (vacía si no tiene), o vacío si el cliente no
     *         existe
     * @throws ResponseStatusException 503 si el servicio de Perfil no responde
     */
    public Optional<List<String>> identificadores(long clienteId) {
        try {
            Perfil perfil = http.get().uri("/api/perfil/clientes/{id}", clienteId).retrieve().body(Perfil.class);
            List<Identificador> vinculos = perfil == null || perfil.identificadoresOrigen() == null
                    ? List.of() : perfil.identificadoresOrigen();
            return Optional.of(vinculos.stream().map(Identificador::idCliente).filter(Objects::nonNull)
                    .filter(id -> !id.isBlank()).toList());
        } catch (HttpClientErrorException.NotFound ex) {
            return Optional.empty();
        } catch (RestClientException ex) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "No se pudo consultar el cliente en el servicio de Perfil; intente de nuevo en unos minutos");
        }
    }

    /**
     * El cliente del CRM con ese identificador en Marketplace y Ventas, para las calificaciones post-compra
     * RIO-CRM-07 (SCRUM-646). Usa la misma búsqueda que servicio-comportamiento al vincular una compra.
     *
     * @return su id, o vacío si no está registrado
     * @throws IllegalStateException si el servicio de Perfil no responde: es un error transitorio y el evento se
     *                               reintenta
     */
    public Optional<Long> buscarPorOrigen(String idClienteOrigen) {
        try {
            Pagina pagina = http.get()
                    .uri(builder -> builder.path("/api/perfil/clientes").queryParam("idClienteOrigen", "{cliente}")
                            .build(idClienteOrigen))
                    .retrieve().body(Pagina.class);
            if (pagina != null && pagina.total() == 1 && pagina.clientes() != null && pagina.clientes().size() == 1) {
                Long id = pagina.clientes().get(0).id();
                return id != null && id > 0 ? Optional.of(id) : Optional.empty();
            }
            return Optional.empty();
        } catch (RestClientException ex) {
            throw new IllegalStateException("No se pudo consultar el servicio de Perfil (" + ex.getClass().getSimpleName()
                    + ")", ex);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Perfil(List<Identificador> identificadoresOrigen) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Pagina(long total, List<Resumen> clientes) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Resumen(Long id) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Identificador(String idCliente) {
    }
}
