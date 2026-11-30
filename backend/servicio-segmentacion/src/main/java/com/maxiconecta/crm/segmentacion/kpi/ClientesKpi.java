package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.consulta.PerfilesClientes;
import com.maxiconecta.crm.segmentacion.consulta.PerfilesClientes.NombresClientes;
import com.maxiconecta.crm.segmentacion.kpi.FuenteClientesKpi.ClienteKpi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Detalle de un KPI (SCRUM-733, SCRUM-714): los clientes que forman su numerador en el periodo {@code [desde, hasta]}
 * (días de la zona del CRM), paginados del que más aporta al que menos (criterio 1), filtrados por el segmento actual
 * del cliente si se pide (criterio 2). Sin clientes, la lista llega vacía con {@code total} 0 (criterio 3). Los nombres
 * se toman de servicio-perfil solo para la página.
 */
@Service
public class ClientesKpi {

    /** Qué mide el {@code valor} de cada cliente según el KPI. */
    static final Map<CodigoKpi, String> VALOR = Map.of(
            CodigoKpi.K1, "Monto del periodo (Bs)",
            CodigoKpi.K2, "Puntaje de riesgo",
            CodigoKpi.K3, "Monto del periodo (Bs)",
            CodigoKpi.K4, "Monto acumulado (Bs)",
            CodigoKpi.K5, "Puntos redimidos",
            CodigoKpi.K6, "Calificaciones de 4 y 5",
            CodigoKpi.K7, "Horas promedio de resolución");

    private final FuenteClientesKpi fuente;
    private final PerfilesClientes perfiles;
    private final NamedParameterJdbcTemplate jdbc;
    private final ZoneId zona;

    public ClientesKpi(FuenteClientesKpi fuente, PerfilesClientes perfiles, NamedParameterJdbcTemplate jdbc,
                       @Value("${crm.kpis.zona}") ZoneId zona) {
        this.fuente = fuente;
        this.perfiles = perfiles;
        this.jdbc = jdbc;
        this.zona = zona;
    }

    public Detalle consultar(CodigoKpi codigo, LocalDate desde, LocalDate hasta, String segmento, int pagina,
                             int tamanio) {
        return consultar(codigo, desde, hasta, segmento, pagina, tamanio, false);
    }

    public Detalle consultar(CodigoKpi codigo, LocalDate desde, LocalDate hasta, String segmento, int pagina,
                             int tamanio, boolean soloClientesDelPeriodo) {
        OffsetDateTime inicio = desde.atStartOfDay(zona).toOffsetDateTime();
        OffsetDateTime fin = hasta.plusDays(1).atStartOfDay(zona).toOffsetDateTime();
        String nombre = jdbc.queryForObject("SELECT nombre FROM segmentacion.kpi_definicion WHERE codigo = :codigo",
                new MapSqlParameterSource("codigo", codigo.name()), String.class);
        List<String> segmentos = jdbc.queryForList(
                "SELECT DISTINCT segmento FROM segmentacion.segmento_cliente ORDER BY segmento", Map.of(), String.class);
        Optional<List<ClienteKpi>> clientes = soloClientesDelPeriodo ? fuente.clientes(codigo, inicio, fin, true) : fuente.clientes(codigo, inicio, fin);
        if (clientes.isEmpty()) {
            return new Detalle(codigo.name(), nombre, VALOR.get(codigo), desde, hasta, segmento, segmentos, false, 0,
                    pagina, tamanio, List.of(), true);
        }
        Map<Long, String> segmentoDe = segmentos(clientes.get().stream().map(ClienteKpi::clienteId)
                .collect(Collectors.toSet()));
        List<ClienteKpi> filtrados = segmento == null ? clientes.get() : clientes.get().stream()
                .filter(c -> segmento.equals(segmentoDe.get(c.clienteId()))).toList();
        List<ClienteKpi> pag = filtrados.stream().skip((long) pagina * tamanio).limit(tamanio).toList();
        NombresClientes nombres = perfiles.buscar(pag.stream().map(ClienteKpi::clienteId).toList());
        List<Fila> filas = pag.stream().map(c -> {
            PerfilesClientes.Nombre n = nombres.de(c.clienteId());
            String completo = n.nombres() == null ? null
                    : (n.nombres() + (n.apellidos() == null ? "" : " " + n.apellidos())).strip();
            return new Fila(c.clienteId(), completo, segmentoDe.get(c.clienteId()), c.valor());
        }).toList();
        return new Detalle(codigo.name(), nombre, VALOR.get(codigo), desde, hasta, segmento, segmentos, true,
                filtrados.size(), pagina, tamanio, filas, nombres.disponibles());
    }

    /** Nombres pedidos a servicio-perfil de a este tamaño, para no armar una URL demasiado larga. */
    static final int LOTE_NOMBRES = 100;

    /**
     * SCRUM-738: todos los clientes del numerador con el filtro, sin paginar, para exportarlos a Excel o CSV
     * (SCRUM-715). Los nombres se piden a servicio-perfil por lotes.
     */
    public Detalle todos(CodigoKpi codigo, LocalDate desde, LocalDate hasta, String segmento,
                         boolean soloClientesDelPeriodo) {
        OffsetDateTime inicio = desde.atStartOfDay(zona).toOffsetDateTime();
        OffsetDateTime fin = hasta.plusDays(1).atStartOfDay(zona).toOffsetDateTime();
        String nombre = jdbc.queryForObject("SELECT nombre FROM segmentacion.kpi_definicion WHERE codigo = :codigo",
                new MapSqlParameterSource("codigo", codigo.name()), String.class);
        Optional<List<ClienteKpi>> clientes = soloClientesDelPeriodo ? fuente.clientes(codigo, inicio, fin, true)
                : fuente.clientes(codigo, inicio, fin);
        if (clientes.isEmpty()) {
            return new Detalle(codigo.name(), nombre, VALOR.get(codigo), desde, hasta, segmento, List.of(), false, 0,
                    0, 0, List.of(), true);
        }
        Map<Long, String> segmentoDe = segmentos(clientes.get().stream().map(ClienteKpi::clienteId)
                .collect(Collectors.toSet()));
        List<ClienteKpi> filtrados = segmento == null ? clientes.get() : clientes.get().stream()
                .filter(c -> segmento.equals(segmentoDe.get(c.clienteId()))).toList();
        List<Fila> filas = new java.util.ArrayList<>(filtrados.size());
        boolean nombresDisponibles = true;
        for (int i = 0; i < filtrados.size(); i += LOTE_NOMBRES) {
            List<ClienteKpi> lote = filtrados.subList(i, Math.min(filtrados.size(), i + LOTE_NOMBRES));
            NombresClientes nombres = perfiles.buscar(lote.stream().map(ClienteKpi::clienteId).toList());
            nombresDisponibles &= nombres.disponibles();
            for (ClienteKpi c : lote) {
                PerfilesClientes.Nombre n = nombres.de(c.clienteId());
                String completo = n.nombres() == null ? null
                        : (n.nombres() + (n.apellidos() == null ? "" : " " + n.apellidos())).strip();
                filas.add(new Fila(c.clienteId(), completo, segmentoDe.get(c.clienteId()), c.valor()));
            }
        }
        return new Detalle(codigo.name(), nombre, VALOR.get(codigo), desde, hasta, segmento, List.of(), true,
                filtrados.size(), 0, filtrados.size(), filas, nombresDisponibles);
    }

    private Map<Long, String> segmentos(Set<Long> ids) {
        Map<Long, String> porCliente = new HashMap<>();
        if (ids.isEmpty()) {
            return porCliente;
        }
        jdbc.query("SELECT cliente_id, segmento FROM segmentacion.segmento_cliente WHERE cliente_id IN (:ids)",
                new MapSqlParameterSource("ids", ids), r -> {
                    porCliente.put(r.getLong("cliente_id"), r.getString("segmento"));
                });
        return porCliente;
    }

    /** Un cliente del numerador con su segmento actual y lo que aporta. {@code nombre} nulo si Perfil no respondió. */
    public record Fila(long clienteId, String nombre, String segmento, BigDecimal valor) {
    }

    /**
     * {@code disponible}: si el servicio del KPI respondió. {@code segmentos}: los que hay para filtrar.
     * {@code nombresDisponibles}: si servicio-perfil respondió.
     */
    public record Detalle(String codigo, String nombre, String valor, LocalDate desde, LocalDate hasta, String segmento,
                          List<String> segmentos, boolean disponible, long total, int pagina, int tamanio,
                          List<Fila> clientes, boolean nombresDisponibles) {
    }
}
