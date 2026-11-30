package com.maxiconecta.crm.comportamiento.reporte;

import com.maxiconecta.crm.comportamiento.inactividad.CriterioInactividad;
import com.maxiconecta.crm.comportamiento.periodo.AgregadoConsumoPeriodo;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.OffsetDateTime;

/**
 * Clientes activos y nuevos de una ventana para el dashboard de clientes (SCRUM-668, SCRUM-661):
 * <ul>
 *   <li><b>activos</b> al cierre de la ventana ({@code hasta}): con alguna compra vigente vinculada en los últimos
 *       {@code umbralDias} días, la misma regla del panel de indicadores y de los clientes inactivos (SCRUM-295);</li>
 *   <li><b>nuevos</b>: cuya primera compra vigente vinculada cae en {@code [desde, hasta)}.</li>
 * </ul>
 * Es una consulta interna de servicio-segmentacion: el Gateway la deniega a los usuarios, como los clientes activos
 * del panel (SCRUM-475).
 */
@RestController
@RequestMapping("/api/comportamiento/reportes")
public class ClientesDashboardController {

    private static final String NUEVOS = """
            SELECT count(*) FROM (
                SELECT c.id_cliente, min(c.fecha) AS primera FROM comportamiento.compra c
                 WHERE c.id_cliente IS NOT NULL AND c.monto_total - c.monto_revertido > 0 AND c.fecha < :hasta
                   AND %s
                 GROUP BY c.id_cliente) p
             WHERE p.primera >= :desde
            """.formatted(AlcanceClientes.condicion("c.id_cliente"));

    private final AgregadoConsumoPeriodo agregado;
    private final CriterioInactividad criterio;
    private final NamedParameterJdbcTemplate jdbc;

    public ClientesDashboardController(AgregadoConsumoPeriodo agregado, CriterioInactividad criterio,
                                       NamedParameterJdbcTemplate jdbc) {
        this.agregado = agregado;
        this.criterio = criterio;
        this.jdbc = jdbc;
    }

    @GetMapping("/clientes-dashboard")
    @Transactional(readOnly = true)
    public ClientesDashboard clientes(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta) {
        return filtrados(desde, hasta, new AlcanceClientes(null));
    }

    @PostMapping("/clientes-dashboard")
    @Transactional(readOnly = true)
    public ClientesDashboard filtrados(
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime desde,
            @RequestParam @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) OffsetDateTime hasta,
            @RequestBody AlcanceClientes alcance) {
        if (!desde.isBefore(hasta)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "desde debe ser anterior a hasta");
        }
        int umbral = criterio.umbralDias();
        long activos = jdbc.queryForObject("SELECT count(DISTINCT c.id_cliente) FROM comportamiento.compra c "
                + "WHERE c.id_cliente IS NOT NULL AND c.monto_total - c.monto_revertido > 0 "
                + "AND c.fecha >= :activosDesde AND c.fecha < :hasta AND " + AlcanceClientes.condicion("c.id_cliente"),
                alcance.parametros(new MapSqlParameterSource("activosDesde", hasta.minusDays(umbral)).addValue("hasta", hasta)), Long.class);
        Long nuevos = jdbc.queryForObject(NUEVOS, alcance.parametros(new MapSqlParameterSource("desde", desde).addValue("hasta", hasta)),
                Long.class);
        return new ClientesDashboard(activos, nuevos == null ? 0 : nuevos, umbral);
    }

    public record ClientesDashboard(long activos, long nuevos, int umbralDias) {
    }
}
