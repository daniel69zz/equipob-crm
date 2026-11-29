package com.maxiconecta.crm.comportamiento.salida;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Objects;

/** SCRUM-656: ningún fallo remoto se interpreta como un cliente sin segmento o sin nivel. */
@Component
public class ContextoClienteRiesgo {
    private final RestClient perfiles;
    private final RestClient segmentos;
    private final RestClient fidelizacion;

    public ContextoClienteRiesgo(@Qualifier("restClientePerfil") RestClient perfiles,
                                @Qualifier("restClienteSegmentacion") RestClient segmentos,
                                @Qualifier("restClienteFidelizacion") RestClient fidelizacion) {
        this.perfiles = perfiles;
        this.segmentos = segmentos;
        this.fidelizacion = fidelizacion;
    }

    public Contexto obtener(long clienteId) {
        Perfil perfil = perfiles.get().uri("/api/perfil/clientes/{id}", clienteId).retrieve().body(Perfil.class);
        if (perfil == null || perfil.id() == null || perfil.id() != clienteId || perfil.idClienteConsolidado() != null) {
            throw new IllegalStateException("Perfil no disponible o consolidado");
        }
        List<String> ids = perfil == null || perfil.identificadoresOrigen() == null ? List.of()
                : perfil.identificadoresOrigen().stream().filter(Objects::nonNull).map(Identificador::idCliente)
                    .filter(id -> id != null && !id.isBlank()).distinct().toList();
        if (ids.size() != 1) {
            throw new IllegalStateException("Se requiere un identificador unico de Marketplace y Ventas");
        }
        Segmento segmento = segmentos.get().uri("/api/segmentacion/clientes/{id}/segmento", clienteId)
                .retrieve().body(Segmento.class);
        if (segmento == null || segmento.sinDatos() == null || (!segmento.sinDatos()
                && (segmento.segmento() == null || segmento.segmento().isBlank()))) {
            throw new IllegalStateException("Respuesta de Segmentacion incompleta");
        }
        Nivel nivel = fidelizacion.get().uri("/api/fidelizacion/clientes/{id}/puntos", clienteId)
                .retrieve().body(Nivel.class);
        if (nivel == null || nivel.sinDatos() == null || (nivel.nivel() != null
                && !List.of("BRONCE", "PLATA", "ORO").contains(nivel.nivel()))) {
            throw new IllegalStateException("Respuesta de Fidelizacion incompleta");
        }
        return new Contexto(ids.get(0), segmento.sinDatos() ? null : segmento.segmento(),
                nivel.sinDatos() ? null : nivel.nivel());
    }

    public record Contexto(String idCliente, String segmento, String nivelFidelizacion) { }
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Perfil(Long id, Long idClienteConsolidado, List<Identificador> identificadoresOrigen) { }
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Identificador(String idCliente) { }
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Segmento(String segmento, Boolean sinDatos) { }
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Nivel(String nivel, Boolean sinDatos) { }
}
