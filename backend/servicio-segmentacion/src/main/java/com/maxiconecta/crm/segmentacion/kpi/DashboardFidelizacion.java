package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.DashboardClientes.Periodo;
import com.maxiconecta.crm.segmentacion.kpi.DashboardClientes.Sentido;
import com.maxiconecta.crm.segmentacion.kpi.DashboardClientes.Tarjeta;
import com.maxiconecta.crm.segmentacion.kpi.FotografiaKpi.Motivo;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardFidelizacion.Ajustes;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardFidelizacion.ConteoNivel;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardFidelizacion.Datos;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardFidelizacion.Mes;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardFidelizacion.Movimientos;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Dashboard de fidelización del Gerente de Fidelización (SCRUM-681, SCRUM-663): si el programa de puntos funciona.
 * <ul>
 *   <li>Tarjetas de tasa de redención (K5: redimidos entre emitidos, criterio 1), puntos emitidos, redimidos y
 *       caducados del periodo de {@code crm.kpis.ventana-dias} días, con su variación frente al anterior.</li>
 *   <li>Los puntos emitidos, redimidos, revertidos y caducados de cada uno de los últimos 6 meses, con los meses sin
 *       movimientos en cero (criterio 2).</li>
 *   <li>Los clientes de cada nivel, siempre BRONCE, PLATA y ORO aunque no tengan clientes, y los que todavía no
 *       alcanzan un nivel (criterio 3).</li>
 * </ul>
 * Los ajustes manuales se muestran aparte y no cuentan como emitidos ni redimidos, así que no alteran la tasa
 * (criterio 4).
 */
@Service
public class DashboardFidelizacion {

    static final int MESES = 6;
    static final List<String> NIVELES = List.of("BRONCE", "PLATA", "ORO");

    private final FuenteDashboardFidelizacion fuente;
    private final ZoneId zona;
    private final int ventanaDias;

    public DashboardFidelizacion(FuenteDashboardFidelizacion fuente, @Value("${crm.kpis.zona}") ZoneId zona,
                                 @Value("${crm.kpis.ventana-dias}") int ventanaDias) {
        this.fuente = fuente;
        this.zona = zona;
        this.ventanaDias = ventanaDias;
    }

    /** El dashboard del periodo que cierra en {@code fecha}. */
    public Dashboard consultar(LocalDate fecha) {
        return consultar(new FiltroDashboard(fecha.minusDays(ventanaDias - 1L), fecha, null), null, false);
    }

    public Dashboard consultar(FiltroDashboard filtro, List<Long> clientes) {
        return consultar(filtro, clientes, true);
    }

    private Dashboard consultar(FiltroDashboard filtro, List<Long> clientes, boolean filtrado) {
        LocalDate fecha = filtro.hasta();
        LocalDate inicio = filtro.desde();
        LocalDate anteriorFin = inicio.minusDays(1);
        OffsetDateTime hasta = fecha.plusDays(1).atStartOfDay(zona).toOffsetDateTime();
        OffsetDateTime desde = inicio.atStartOfDay(zona).toOffsetDateTime();
        Optional<Datos> actual = filtrado ? fuente.consultar(desde, hasta, clientes) : fuente.consultar(desde, hasta);
        Optional<Datos> anterior = filtrado ? fuente.consultar(desde.minusDays(filtro.dias()), desde, clientes)
                : fuente.consultar(desde.minusDays(filtro.dias()), desde);
        YearMonth ultimoMes = YearMonth.from(fecha);
        YearMonth primerMes = filtrado ? YearMonth.from(inicio) : ultimoMes.minusMonths(MESES - 1L);
        Optional<Datos> historico = filtrado ? actual
                : fuente.consultar(primerMes.atDay(1).atStartOfDay(zona).toOffsetDateTime(), hasta);
        Optional<Movimientos> ahora = actual.map(Datos::totales);
        Optional<Movimientos> antes = anterior.map(Datos::totales);
        List<Tarjeta> tarjetas = List.of(
                tarjeta("K5", "Tasa de redención", "PORCENTAJE", Sentido.SUBE, ahora, antes,
                        DashboardFidelizacion::tasaRedencion, m -> BigDecimal.valueOf(m.emitidos())),
                tarjeta("EMITIDOS", "Puntos emitidos", "PUNTOS", Sentido.SUBE, ahora, antes,
                        m -> BigDecimal.valueOf(m.emitidos()), null),
                tarjeta("REDIMIDOS", "Puntos redimidos", "PUNTOS", Sentido.SUBE, ahora, antes,
                        m -> BigDecimal.valueOf(m.redimidos()), null),
                tarjeta("CADUCADOS", "Puntos caducados", "PUNTOS", Sentido.BAJA, ahora, antes,
                        m -> BigDecimal.valueOf(m.caducados()), null));
        List<ConteoNivel> niveles = actual.map(d -> niveles(d.niveles())).orElse(List.of());
        return new Dashboard(fecha, new Periodo(inicio, fecha), new Periodo(filtro.anterior().desde(),
                anteriorFin), actual.isPresent(), tarjetas,
                historico.map(d -> meses(d.meses(), primerMes, ultimoMes)).orElse(List.of()),
                niveles, niveles.stream().mapToLong(ConteoNivel::clientes).sum(),
                ahora.map(Movimientos::ajustes).orElse(null));
    }

    /** {@code cantidad} nula: la tarjeta no dice sobre cuántos se calculó (en K5, los puntos emitidos). */
    private static Tarjeta tarjeta(String codigo, String nombre, String unidad, Sentido sentido,
                                   Optional<Movimientos> actual, Optional<Movimientos> anterior,
                                   Function<Movimientos, BigDecimal> valor, Function<Movimientos, BigDecimal> cantidad) {
        BigDecimal ahora = actual.map(valor).orElse(null);
        Motivo motivo = actual.isEmpty() ? Motivo.NO_DISPONIBLE : ahora == null ? Motivo.SIN_DATOS : null;
        return Tarjeta.de(codigo, nombre, unidad, sentido, ahora, anterior.map(valor).orElse(null),
                cantidad == null ? null : actual.map(cantidad).orElse(null), motivo);
    }

    /** K5: puntos redimidos por cada 100 emitidos; sin emitidos, sin valor. Los ajustes no entran. */
    static BigDecimal tasaRedencion(Movimientos m) {
        return m.emitidos() == 0 ? null : BigDecimal.valueOf(m.redimidos()).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(m.emitidos()), 2, RoundingMode.HALF_UP);
    }

    /** Un punto por mes de {@code primero} a {@code ultimo}; el mes sin movimientos va en cero. */
    static List<PuntosMes> meses(List<Mes> filas, YearMonth primero, YearMonth ultimo) {
        Map<String, Movimientos> porMes = filas == null ? Map.of()
                : filas.stream().collect(Collectors.toMap(Mes::mes, Mes::movimientos, (a, b) -> a));
        List<PuntosMes> meses = new ArrayList<>();
        for (YearMonth mes = primero; !mes.isAfter(ultimo); mes = mes.plusMonths(1)) {
            Movimientos m = porMes.getOrDefault(mes.toString(), Movimientos.NINGUNO);
            meses.add(new PuntosMes(mes.toString(), m.emitidos(), m.redimidos(), m.revertidos(), m.caducados(),
                    m.ajustes() == null ? 0 : m.ajustes().sumados() - m.ajustes().restados()));
        }
        return meses;
    }

    /** BRONCE, PLATA y ORO siempre, en ese orden; después los que no tienen nivel, si los hay. */
    static List<ConteoNivel> niveles(List<ConteoNivel> conteos) {
        Map<String, Long> porNivel = conteos == null ? Map.of() : conteos.stream()
                .collect(Collectors.groupingBy(c -> c.nivel() == null ? "" : c.nivel(),
                        Collectors.summingLong(ConteoNivel::clientes)));
        List<ConteoNivel> niveles = new ArrayList<>();
        NIVELES.forEach(n -> niveles.add(new ConteoNivel(n, porNivel.getOrDefault(n, 0L))));
        long sinNivel = porNivel.entrySet().stream().filter(e -> !NIVELES.contains(e.getKey()))
                .mapToLong(Map.Entry::getValue).sum();
        if (sinNivel > 0) {
            niveles.add(new ConteoNivel(null, sinNivel));
        }
        return niveles;
    }

    /** {@code ajustesNetos}: lo que sumaron menos lo que restaron los ajustes manuales del mes, aparte. */
    public record PuntosMes(String mes, long emitidos, long redimidos, long revertidos, long caducados,
                            long ajustesNetos) {
    }

    /**
     * {@code disponible}: si servicio-fidelizacion respondió. {@code niveles}: {@code nivel} nulo son los clientes con
     * puntos sin nivel. {@code ajustes}: los manuales del periodo, que no entran en la tasa.
     */
    public record Dashboard(LocalDate fecha, Periodo periodo, Periodo periodoAnterior, boolean disponible,
                            List<Tarjeta> tarjetas, List<PuntosMes> meses, List<ConteoNivel> niveles,
                            long clientesConPuntos, Ajustes ajustes) {
    }
}
