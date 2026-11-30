package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Campana de alertas de KPIs en rojo (SCRUM-702, criterio 3 de SCRUM-666): las alertas recientes con si el usuario ya
 * las leyó, cuántas le faltan leer, y marcar una como leída. Está bajo {@code /api/segmentacion/reportes/**}: exige
 * {@code REPORTES_CONSULTAR} en el Gateway y en {@code PermisoReportes}. Cada usuario marca sus propias lecturas.
 */
@RestController
@RequestMapping("/api/segmentacion/reportes/alertas-kpi")
public class AlertasKpiController {

    static final int LIMITE_MAXIMO = 50;

    private static final String COLUMNAS = """
            a.id, a.codigo, d.nombre, d.unidad, a.fecha, a.valor, a.meta, a.umbral_alerta, a.creada_en, a.resuelta_en,
            l.leida_en
            """;

    private final JdbcTemplate jdbc;

    public AlertasKpiController(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping
    public List<AlertaVista> listar(@RequestParam(defaultValue = "20") int limite,
                                    @RequestParam(defaultValue = "false") boolean soloNoLeidas,
                                    @RequestHeader("X-Usuario") String usuario) {
        if (limite < 1 || limite > LIMITE_MAXIMO) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El límite debe estar entre 1 y " + LIMITE_MAXIMO);
        }
        return jdbc.query("SELECT " + COLUMNAS + """
                FROM segmentacion.alerta_kpi a
                JOIN segmentacion.kpi_definicion d ON d.codigo = a.codigo
                LEFT JOIN segmentacion.alerta_kpi_lectura l ON l.alerta_id = a.id AND l.usuario = ?
                WHERE NOT ? OR l.leida_en IS NULL
                ORDER BY a.creada_en DESC, a.id DESC LIMIT ?
                """, (r, n) -> new AlertaVista(r.getLong("id"), r.getString("codigo"), r.getString("nombre"),
                r.getString("unidad"), r.getObject("fecha", LocalDate.class), r.getBigDecimal("valor"),
                r.getBigDecimal("meta"), r.getBigDecimal("umbral_alerta"), r.getObject("creada_en", OffsetDateTime.class),
                r.getObject("resuelta_en") == null, r.getObject("leida_en", OffsetDateTime.class)),
                usuario, soloNoLeidas, limite);
    }

    @GetMapping("/no-leidas")
    public NoLeidas noLeidas(@RequestHeader("X-Usuario") String usuario) {
        Long cantidad = jdbc.queryForObject("""
                SELECT count(*) FROM segmentacion.alerta_kpi a
                WHERE NOT EXISTS (SELECT 1 FROM segmentacion.alerta_kpi_lectura l
                                   WHERE l.alerta_id = a.id AND l.usuario = ?)
                """, Long.class, usuario);
        return new NoLeidas(cantidad == null ? 0 : cantidad);
    }

    /** Marca la alerta como leída para este usuario; repetirlo no cambia la fecha de la primera lectura. */
    @PostMapping("/{id}/leida")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void marcarLeida(@PathVariable long id, @RequestHeader("X-Usuario") String usuario) {
        Boolean existe = jdbc.queryForObject("SELECT EXISTS (SELECT 1 FROM segmentacion.alerta_kpi WHERE id = ?)",
                Boolean.class, id);
        if (!Boolean.TRUE.equals(existe)) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe la alerta " + id);
        }
        jdbc.update("INSERT INTO segmentacion.alerta_kpi_lectura (alerta_id, usuario) VALUES (?, ?) "
                + "ON CONFLICT DO NOTHING", id, usuario);
    }

    /** {@code abierta}: el KPI sigue en rojo. {@code leidaEn}: nula si este usuario no la leyó. */
    public record AlertaVista(long id, String codigo, String nombre, String unidad, LocalDate fecha, BigDecimal valor,
                              BigDecimal meta, BigDecimal umbralAlerta, OffsetDateTime creadaEn, boolean abierta,
                              OffsetDateTime leidaEn) {
    }

    public record NoLeidas(long cantidad) {
    }
}
