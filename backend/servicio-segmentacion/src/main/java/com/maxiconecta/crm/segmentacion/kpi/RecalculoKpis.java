package com.maxiconecta.crm.segmentacion.kpi;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** SCRUM-761: reemplazo de las fotografías y auditoría en una sola transacción. */
@Service
public class RecalculoKpis {
    private final ProcesoDiarioKpis proceso;
    private final FotografiasKpi fotografias;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock reloj;
    private final ZoneId zona;

    public RecalculoKpis(ProcesoDiarioKpis proceso, FotografiasKpi fotografias, JdbcTemplate jdbc,
                        ObjectMapper json, Clock reloj, @Value("${crm.kpis.zona}") ZoneId zona) {
        this.proceso = proceso;
        this.fotografias = fotografias;
        this.jdbc = jdbc;
        this.json = json;
        this.reloj = reloj;
        this.zona = zona;
    }

    /** Límites del negocio, independientes del huso horario del navegador. Ambos extremos son válidos. */
    public Limites limites() {
        LocalDate hoy = LocalDate.now(reloj.withZone(zona));
        return new Limites(hoy.minusDays(366), hoy, hoy.minusDays(1));
    }

    @Transactional
    public Resultado recalcular(LocalDate fecha, String usuario) {
        Limites limites = limites();
        if (fecha == null || fecha.isBefore(limites.desde()) || fecha.isAfter(limites.hasta())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Indique una fecha entre " + limites.desde() + " y " + limites.hasta() + " (inclusive)");
        }
        fotografias.bloquearDia(fecha);
        var anteriores = fotografias.entre(fecha, fecha).stream()
                .collect(Collectors.toMap(FotografiaKpi::codigo, Function.identity()));
        List<FotografiaKpi> nuevas = proceso.calcularDia(fecha);
        List<CodigoKpi> cambiados = nuevas.stream().filter(n -> cambio(anteriores.get(n.codigo()), n))
                .map(FotografiaKpi::codigo).toList();
        var detalle = json.createObjectNode().put("fecha", fecha.toString())
                .put("kpisCalculados", nuevas.size()).put("kpisCambiados", cambiados.size());
        var codigos = detalle.putArray("codigosCambiados");
        cambiados.forEach(c -> codigos.add(c.name()));
        jdbc.update("""
                INSERT INTO auditoria.evento(usuario, operacion, entidad, entidad_id, detalle)
                VALUES (?, 'KPIS_RECALCULADOS', 'KPI_FOTOGRAFIA', ?, ?)
                """, usuario, fecha.toString(), detalle.toString());
        return new Resultado(fecha, nuevas.size(), cambiados.size(), cambiados);
    }

    // PostgreSQL devuelve escalas y zonas normalizadas: se comparan números e instantes, no representaciones.
    private static boolean cambio(FotografiaKpi anterior, FotografiaKpi nueva) {
        return anterior == null || !igual(anterior.valor(), nueva.valor())
                || !igual(anterior.numerador(), nueva.numerador())
                || !igual(anterior.denominador(), nueva.denominador()) || anterior.motivo() != nueva.motivo()
                || !Objects.equals(anterior.ventanaDesde().toInstant(), nueva.ventanaDesde().toInstant())
                || !Objects.equals(anterior.ventanaHasta().toInstant(), nueva.ventanaHasta().toInstant());
    }

    private static boolean igual(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    public record Limites(LocalDate desde, LocalDate hasta, LocalDate sugerida) { }
    public record Resultado(LocalDate fecha, int kpisCalculados, int kpisCambiados,
                            List<CodigoKpi> codigosCambiados) { }
}
