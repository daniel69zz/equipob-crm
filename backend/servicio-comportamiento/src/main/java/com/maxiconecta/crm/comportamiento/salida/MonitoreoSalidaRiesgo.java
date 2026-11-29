package com.maxiconecta.crm.comportamiento.salida;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Métricas de la salida de RIO-CRM-08 ({@code comportamiento.salida_riesgo_abandono}) para el panel de monitoreo de
 * la integración (SCRUM-729, SCRUM-713). Cuenta los avisos creados en un día de la zona del CRM:
 * <ul>
 *   <li><b>publicados</b> y <b>pendientes</b> (aún sin primer intento);</li>
 *   <li><b>fallidos</b>: con error y menos de {@code maxIntentos} intentos, que el publicador reintenta;</li>
 *   <li><b>mensajesMuertos</b>: con error y {@code maxIntentos} intentos o más (el máximo de SCRUM-712). Hasta que
 *       SCRUM-712 los aparte, el publicador los sigue intentando cada hora como máximo.</li>
 * </ul>
 */
@Service
public class MonitoreoSalidaRiesgo {

    private final JdbcTemplate jdbc;
    private final ZoneId zona;
    private final int maxIntentos;

    public MonitoreoSalidaRiesgo(JdbcTemplate jdbc,
                                 @Value("${comportamiento.monitoreo.zona:America/La_Paz}") String zona,
                                 @Value("${comportamiento.monitoreo.max-intentos:5}") int maxIntentos) {
        if (maxIntentos < 1) {
            throw new IllegalArgumentException("El máximo de intentos del monitoreo debe ser positivo");
        }
        this.jdbc = jdbc;
        this.zona = ZoneId.of(zona);
        this.maxIntentos = maxIntentos;
    }

    public LocalDate hoy() {
        return LocalDate.now(zona);
    }

    public Resumen resumen(LocalDate dia) {
        Resumen.Conteos conteos = jdbc.queryForObject("""
                SELECT count(*) AS generados,
                       count(*) FILTER (WHERE estado = 'PUBLICADO') AS publicados,
                       count(*) FILTER (WHERE estado = 'PENDIENTE') AS pendientes,
                       count(*) FILTER (WHERE estado = 'ERROR' AND intentos < ?) AS fallidos,
                       count(*) FILTER (WHERE estado = 'ERROR' AND intentos >= ?) AS muertos
                FROM comportamiento.salida_riesgo_abandono WHERE creado_en >= ? AND creado_en < ?
                """, (r, n) -> new Resumen.Conteos(r.getLong("generados"), r.getLong("publicados"),
                r.getLong("pendientes"), r.getLong("fallidos"), r.getLong("muertos")),
                maxIntentos, maxIntentos, inicio(dia), inicio(dia.plusDays(1)));
        OffsetDateTime ultimo = jdbc.queryForObject(
                "SELECT max(publicado_en) FROM comportamiento.salida_riesgo_abandono", OffsetDateTime.class);
        return new Resumen(dia, conteos, ultimo, maxIntentos);
    }

    /** Avisos del día con error, el más reciente primero. */
    public List<Aviso> conError(LocalDate dia, int limite) {
        return jdbc.query("SELECT " + COLUMNAS + " FROM comportamiento.salida_riesgo_abandono WHERE estado = 'ERROR' "
                + "AND creado_en >= ? AND creado_en < ? ORDER BY secuencia DESC LIMIT ?",
                (r, n) -> aviso(r), inicio(dia), inicio(dia.plusDays(1)), limite);
    }

    public Optional<Detalle> detalle(long secuencia) {
        return jdbc.query("SELECT " + COLUMNAS + ", contenido::text AS contenido "
                        + "FROM comportamiento.salida_riesgo_abandono WHERE secuencia = ?",
                (r, n) -> new Detalle(aviso(r), r.getString("contenido")), secuencia).stream().findFirst();
    }

    /**
     * Adelanta el próximo intento de un aviso con error para que el publicador lo envíe en su siguiente ciclo
     * (criterio 3 de SCRUM-713). Conserva el mismo {@code idEvento}, así que el destino no lo duplica.
     *
     * @return si el aviso estaba con error
     */
    public boolean reprocesar(long secuencia, String usuario) {
        return jdbc.update("""
                UPDATE comportamiento.salida_riesgo_abandono SET proximo_intento = now(), reprocesado_por = ?,
                    reprocesado_en = now() WHERE secuencia = ? AND estado = 'ERROR'
                """, usuario, secuencia) == 1;
    }

    private static final String COLUMNAS = "secuencia, id_evento, cliente_id, estado, intentos, creado_en, "
            + "proximo_intento, publicado_en, ultimo_error, reprocesado_por, reprocesado_en";

    private Aviso aviso(java.sql.ResultSet r) throws java.sql.SQLException {
        String estado = r.getString("estado");
        int intentos = r.getInt("intentos");
        String situacion = !"ERROR".equals(estado) ? null : intentos >= maxIntentos ? "MENSAJE_MUERTO" : "REINTENTANDO";
        return new Aviso(r.getLong("secuencia"), r.getObject("id_evento", UUID.class), r.getLong("cliente_id"), estado,
                situacion, intentos, r.getObject("creado_en", OffsetDateTime.class),
                r.getObject("proximo_intento", OffsetDateTime.class), r.getObject("publicado_en", OffsetDateTime.class),
                r.getString("ultimo_error"), r.getString("reprocesado_por"),
                r.getObject("reprocesado_en", OffsetDateTime.class));
    }

    private OffsetDateTime inicio(LocalDate dia) {
        return dia.atStartOfDay(zona).toOffsetDateTime();
    }

    /** Conteos del día de RIO-CRM-08 y la última publicación confirmada. */
    public record Resumen(LocalDate dia, Conteos conteos, OffsetDateTime ultimoPublicado, int maxIntentos) {

        public record Conteos(long generados, long publicados, long pendientes, long fallidos, long mensajesMuertos) { }
    }

    /** {@code situacion} solo con error: {@code REINTENTANDO} o {@code MENSAJE_MUERTO}. */
    public record Aviso(long secuencia, UUID idEvento, long clienteId, String estado, String situacion, int intentos,
                        OffsetDateTime creadoEn, OffsetDateTime proximoIntento, OffsetDateTime publicadoEn,
                        String ultimoError, String reprocesadoPor, OffsetDateTime reprocesadoEn) { }

    /** El aviso con el mensaje que se publica. */
    public record Detalle(Aviso aviso, String contenido) { }
}
