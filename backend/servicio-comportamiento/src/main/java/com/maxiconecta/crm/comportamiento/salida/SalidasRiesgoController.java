package com.maxiconecta.crm.comportamiento.salida;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/** SCRUM-657: consulta operativa, bajo el mismo permiso de la bitácora de eventos en el Gateway. */
@RestController
@RequestMapping("/api/comportamiento/eventos/salidas-riesgo")
public class SalidasRiesgoController {
    private final JdbcTemplate jdbc;

    public SalidasRiesgoController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    @Transactional(readOnly = true)
    public Pagina buscar(@RequestParam(required = false) String estado,
                         @RequestParam(required = false) Long clienteId,
                         @RequestParam(defaultValue = "0") int pagina,
                         @RequestParam(defaultValue = "20") int tamanio,
                         HttpServletRequest solicitud) {
        String usuario = solicitud.getHeader("X-Usuario");
        String permisos = solicitud.getHeader("X-Usuario-Permisos");
        if (usuario == null || usuario.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Se requiere la identidad del Gateway");
        }
        if (permisos == null || Arrays.stream(permisos.split(",")).map(String::strip)
                .noneMatch("EVENTOS_REPROCESAR"::equals)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Su rol no permite consultar la salida de eventos");
        }
        if (pagina < 0 || tamanio < 1 || tamanio > 100 || (clienteId != null && clienteId < 1)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Paginacion o cliente invalido");
        }
        String filtro = " WHERE 1=1";
        List<Object> parametros = new ArrayList<>();
        if (estado != null) {
            String normalizado = estado.strip().toUpperCase(Locale.ROOT);
            if (!List.of("PENDIENTE", "ERROR", "PUBLICADO").contains(normalizado)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Estado de publicacion invalido");
            }
            filtro += " AND estado = ?";
            parametros.add(normalizado);
        }
        if (clienteId != null) {
            filtro += " AND cliente_id = ?";
            parametros.add(clienteId);
        }
        Long total = jdbc.queryForObject("SELECT count(*) FROM comportamiento.salida_riesgo_abandono" + filtro,
                Long.class, parametros.toArray());
        parametros.add(tamanio);
        parametros.add((long) pagina * tamanio);
        List<Salida> filas = jdbc.query("SELECT * FROM comportamiento.salida_riesgo_abandono" + filtro
                        + " ORDER BY secuencia DESC LIMIT ? OFFSET ?",
                (r, n) -> new Salida(r.getLong("secuencia"), r.getObject("id_evento", UUID.class),
                        r.getLong("cliente_id"), r.getString("estado"), r.getInt("intentos"),
                        r.getObject("creado_en", OffsetDateTime.class), r.getObject("proximo_intento", OffsetDateTime.class),
                        r.getObject("publicado_en", OffsetDateTime.class), r.getString("id_mensaje"),
                        r.getString("ultimo_error")), parametros.toArray());
        return new Pagina(filas, pagina, tamanio, total == null ? 0 : total);
    }

    public record Pagina(List<Salida> content, int pagina, int tamanio, long total) { }
    public record Salida(long secuencia, UUID idEvento, long clienteId, String estado, int intentos,
                         OffsetDateTime creadoEn, OffsetDateTime proximoIntento, OffsetDateTime publicadoEn,
                         String idMensaje, String ultimoError) { }
}
