package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.Locale;

/**
 * Clientes que componen un KPI (SCRUM-733, SCRUM-714): {@code GET /api/segmentacion/reportes/kpis/{codigo}/clientes}.
 * Sin fechas, los 30 días que cierran ayer, como la serie de los KPIs. Está bajo los reportes: exige
 * {@code REPORTES_CONSULTAR} en el Gateway y en {@code PermisoReportes}.
 */
@RestController
@RequestMapping("/api/segmentacion/reportes/kpis")
public class ClientesKpiController {

    static final int TAMANIO_MAXIMO = 100;

    private final ClientesKpi clientes;
    private final Clock reloj;
    private final ZoneId zona;

    public ClientesKpiController(ClientesKpi clientes, Clock reloj, @Value("${crm.kpis.zona}") ZoneId zona) {
        this.clientes = clientes;
        this.reloj = reloj;
        this.zona = zona;
    }

    @GetMapping("/{codigo}/clientes")
    public ClientesKpi.Detalle clientes(@PathVariable String codigo,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate desde,
                                        @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate hasta,
                                        @RequestParam(required = false) String segmento,
                                        @RequestParam(defaultValue = "0") int pagina,
                                        @RequestParam(defaultValue = "20") int tamanio,
                                        @RequestParam(defaultValue = "false") boolean soloClientesDelPeriodo) {
        CodigoKpi kpi;
        try {
            kpi = CodigoKpi.valueOf(codigo.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe el KPI " + codigo);
        }
        LocalDate fin = hasta != null ? hasta : LocalDate.now(reloj.withZone(zona)).minusDays(1);
        LocalDate inicio = desde != null ? desde : fin.minusDays(29);
        if (inicio.isAfter(fin) || ChronoUnit.DAYS.between(inicio, fin) >= ConsultaKpis.MAX_DIAS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Periodo inválido: hasta " + ConsultaKpis.MAX_DIAS
                    + " días y la fecha inicial no posterior a la final");
        }
        if (pagina < 0 || tamanio < 1 || tamanio > TAMANIO_MAXIMO) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Paginación inválida");
        }
        String filtro = segmento == null || segmento.isBlank() ? null : segmento.strip();
        return soloClientesDelPeriodo ? clientes.consultar(kpi, inicio, fin, filtro, pagina, tamanio, true)
                : clientes.consultar(kpi, inicio, fin, filtro, pagina, tamanio);
    }
}
