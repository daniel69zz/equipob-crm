package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.FotografiaKpi.Motivo;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Serie diaria de cada KPI entre dos fechas (SCRUM-638, criterio de aceptación 4 de SCRUM-634), con su comparación
 * con el periodo anterior de igual duración (SCRUM-720). Devuelve los
 * 7 KPIs del catálogo aunque no tengan fotografías en el rango, con su serie vacía, para que los dashboards
 * siempre sepan qué KPIs existen.
 */
@Service
public class ConsultaKpis {

    static final int MAX_DIAS = 366;

    private final JdbcTemplate jdbc;
    private final FotografiasKpi fotografias;

    public ConsultaKpis(JdbcTemplate jdbc, FotografiasKpi fotografias) {
        this.jdbc = jdbc;
        this.fotografias = fotografias;
    }

    @Transactional(readOnly = true)
    public SerieKpis consultar(LocalDate desde, LocalDate hasta) {
        if (desde.isAfter(hasta)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "La fecha inicial no puede ser posterior a la final");
        }
        if (ChronoUnit.DAYS.between(desde, hasta) >= MAX_DIAS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "El rango no puede superar " + MAX_DIAS + " días");
        }
        // SCRUM-720: se traen también las fotografías del periodo anterior de igual duración para la comparación.
        LocalDate anteriorDesde = ComparacionKpi.periodoAnterior(desde, hasta)[0];
        Map<CodigoKpi, List<Punto>> series = new EnumMap<>(CodigoKpi.class);
        Map<CodigoKpi, List<Punto>> anteriores = new EnumMap<>(CodigoKpi.class);
        for (FotografiaKpi foto : fotografias.entre(anteriorDesde, hasta)) {
            (foto.fecha().isBefore(desde) ? anteriores : series)
                    .computeIfAbsent(foto.codigo(), c -> new ArrayList<>()).add(Punto.de(foto));
        }
        List<Kpi> kpis = jdbc.query("""
                SELECT codigo, nombre, formula, fuente, unidad, sentido FROM segmentacion.kpi_definicion ORDER BY orden
                """, (fila, i) -> {
            CodigoKpi codigo = CodigoKpi.valueOf(fila.getString("codigo"));
            List<Punto> serie = series.getOrDefault(codigo, List.of());
            String sentido = fila.getString("sentido");
            return new Kpi(codigo.name(), fila.getString("nombre"), fila.getString("formula"), fila.getString("fuente"),
                    fila.getString("unidad"), sentido, serie, ComparacionKpi.calcular(desde, hasta, sentido, serie,
                            anteriores.getOrDefault(codigo, List.of())));
        });
        return new SerieKpis(desde, hasta, kpis);
    }

    public record SerieKpis(LocalDate desde, LocalDate hasta, List<Kpi> kpis) {
    }

    /**
     * Un KPI del catálogo con su serie diaria y su comparación con el periodo anterior (SCRUM-711). {@code sentido}:
     * SUBE si mejora al subir, BAJA si mejora al bajar.
     */
    public record Kpi(String codigo, String nombre, String formula, String fuente, String unidad, String sentido,
                      List<Punto> serie, ComparacionKpi comparacion) {
    }

    /** Valor de un día. Sin datos: {@code valor} nulo y {@code motivo} con la causa, nunca 0. */
    public record Punto(LocalDate fecha, BigDecimal valor, BigDecimal numerador, BigDecimal denominador,
                        boolean sinDatos, Motivo motivo) {

        static Punto de(FotografiaKpi f) {
            return new Punto(f.fecha(), f.valor(), f.numerador(), f.denominador(), f.sinDatos(), f.motivo());
        }
    }
}
