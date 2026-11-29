package com.maxiconecta.crm.interacciones.reporte;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Tiempo de resolución (K7) del cálculo diario de KPIs (SCRUM-636, SCRUM-634): las consultas y reclamos
 * cerrados en la ventana y las horas que pasaron entre su registro y su cierre. Las notas no cuentan porque
 * no se resuelven. La satisfacción (K6) cuenta las calificaciones post-compra RIO-CRM-07 de la ventana (SCRUM-643):
 * satisfechas son las de 4 y 5 estrellas.
 *
 * <p>Es una consulta interna que hace servicio-segmentacion: el Gateway deniega
 * {@code /api/interacciones/reportes/**} a los usuarios.
 */
@RestController
@RequestMapping("/api/interacciones/reportes")
public class KpisInteraccionesController {

    private static final String RESOLUCION = """
            SELECT count(*) AS cerradas,
                   coalesce(sum(extract(epoch FROM estado_actualizado_en - registrado_en)) / 3600, 0) AS horas
              FROM interacciones.interaccion
             WHERE tipo IN ('CONSULTA', 'RECLAMO') AND estado = 'CERRADA'
               AND estado_actualizado_en >= :desde AND estado_actualizado_en < :hasta
            """;

    private static final String SATISFACCION = """
            SELECT count(*) FILTER (WHERE puntaje >= 4) AS satisfechas, count(*) AS calificaciones
              FROM interacciones.calificacion_compra
             WHERE calificada_en >= :desde AND calificada_en < :hasta
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public KpisInteraccionesController(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping("/kpis")
    public KpisInteracciones kpis(@RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
                                  @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta) {
        if (!desde.isBefore(hasta)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "desde debe ser anterior a hasta");
        }
        MapSqlParameterSource ventana = new MapSqlParameterSource("desde", desde).addValue("hasta", hasta);
        long[] satisfaccion = jdbc.queryForObject(SATISFACCION, ventana,
                (fila, i) -> new long[]{fila.getLong("satisfechas"), fila.getLong("calificaciones")});
        return jdbc.queryForObject(RESOLUCION, ventana, (fila, i) -> new KpisInteracciones(fila.getLong("cerradas"),
                fila.getBigDecimal("horas"), satisfaccion[0], satisfaccion[1]));
    }

    /**
     * {@code horasResolucion}: suma de las horas de resolución de las {@code cerradas}. {@code satisfechas}:
     * calificaciones de 4 y 5 entre las {@code calificaciones} de la ventana.
     */
    public record KpisInteracciones(long cerradas, BigDecimal horasResolucion, long satisfechas, long calificaciones) {
    }
}
