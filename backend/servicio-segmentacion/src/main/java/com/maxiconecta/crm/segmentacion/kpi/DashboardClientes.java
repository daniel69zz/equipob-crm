package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.FotografiaKpi.Motivo;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * Dashboard de clientes del Gerente Comercial (SCRUM-668, SCRUM-661): si la base de clientes crece o se pierde.
 * <ul>
 *   <li>Tarjetas de clientes activos, nuevos, tasa de retención (K1) y tasa de riesgo de abandono (K2), cada una con
 *       su variación frente al periodo anterior de {@code crm.kpis.ventana-dias} días (criterio 1). K1 y K2 salen de
 *       las fotografías diarias (SCRUM-634): el último día con valor de cada periodo. Activos y nuevos se consultan a
 *       servicio-comportamiento para cada ventana.</li>
 *   <li>La retención de los últimos 6 meses, con el último valor de cada mes (criterio 2).</li>
 * </ul>
 */
@Service
public class DashboardClientes {

    static final int MESES_TENDENCIA = 6;

    private final FotografiasKpi fotografias;
    private final FuentesKpis fuentes;
    private final ZoneId zona;
    private final int ventanaDias;

    public DashboardClientes(FotografiasKpi fotografias, FuentesKpis fuentes, @Value("${crm.kpis.zona}") ZoneId zona,
                             @Value("${crm.kpis.ventana-dias}") int ventanaDias) {
        this.fotografias = fotografias;
        this.fuentes = fuentes;
        this.zona = zona;
        this.ventanaDias = ventanaDias;
    }

    /** El dashboard al cierre de {@code fecha}, un día ya calculado. */
    @Transactional(readOnly = true)
    public Dashboard consultar(LocalDate fecha) {
        LocalDate inicio = fecha.minusDays(ventanaDias - 1L);
        LocalDate anteriorFin = inicio.minusDays(1);
        LocalDate anteriorInicio = anteriorFin.minusDays(ventanaDias - 1L);
        LocalDate desdeTendencia = YearMonth.from(fecha).minusMonths(MESES_TENDENCIA - 1L).atDay(1);
        List<FotografiaKpi> fotos = fotografias.entre(desdeTendencia.isBefore(anteriorInicio) ? desdeTendencia
                : anteriorInicio, fecha);

        OffsetDateTime hasta = fecha.plusDays(1).atStartOfDay(zona).toOffsetDateTime();
        OffsetDateTime desde = hasta.minusDays(ventanaDias);
        Optional<FuentesKpis.Clientes> actuales = fuentes.clientes(desde, hasta);
        Optional<FuentesKpis.Clientes> anteriores = fuentes.clientes(desde.minusDays(ventanaDias), desde);

        List<Tarjeta> tarjetas = List.of(
                deClientes("ACTIVOS", "Clientes activos", actuales.map(c -> c.activos()), anteriores.map(c -> c.activos())),
                deClientes("NUEVOS", "Clientes nuevos", actuales.map(c -> c.nuevos()), anteriores.map(c -> c.nuevos())),
                deKpi(CodigoKpi.K1, "Tasa de retención", Sentido.SUBE, fotos, inicio, fecha, anteriorInicio, anteriorFin),
                deKpi(CodigoKpi.K2, "Tasa de riesgo de abandono", Sentido.BAJA, fotos, inicio, fecha, anteriorInicio,
                        anteriorFin));
        return new Dashboard(fecha, new Periodo(inicio, fecha), new Periodo(anteriorInicio, anteriorFin), tarjetas,
                tendencia(fotos, fecha));
    }

    /** SCRUM-705: para un rango arbitrario se recalcula K1; nunca se filtran fotografías globales por segmento. */
    public Dashboard consultar(FiltroDashboard filtro, List<Long> clientes) {
        OffsetDateTime desde = filtro.desde().atStartOfDay(zona).toOffsetDateTime();
        OffsetDateTime hasta = filtro.hasta().plusDays(1).atStartOfDay(zona).toOffsetDateTime();
        OffsetDateTime anterior = filtro.anterior().desde().atStartOfDay(zona).toOffsetDateTime();
        var actuales = fuentes.clientes(desde, hasta, clientes);
        var anteriores = fuentes.clientes(anterior, desde, clientes);
        var ahora = fuentes.comportamiento(desde, hasta, clientes);
        var antes = fuentes.comportamiento(anterior, desde, clientes);
        List<Tarjeta> tarjetas = List.of(
                deClientes("ACTIVOS", "Clientes activos", actuales.map(FuentesKpis.Clientes::activos), anteriores.map(FuentesKpis.Clientes::activos)),
                deClientes("NUEVOS", "Clientes nuevos", actuales.map(FuentesKpis.Clientes::nuevos), anteriores.map(FuentesKpis.Clientes::nuevos)),
                fraccion("K1", "Tasa de retención", Sentido.SUBE, ahora.map(FuentesKpis.Comportamiento::retencion), antes.map(FuentesKpis.Comportamiento::retencion)),
                fraccion("K2", "Tasa de riesgo de abandono", Sentido.BAJA, ahora.map(FuentesKpis.Comportamiento::riesgoAbandono), antes.map(FuentesKpis.Comportamiento::riesgoAbandono)));
        List<PuntoMes> meses = new ArrayList<>();
        for (YearMonth mes = YearMonth.from(filtro.desde()); !mes.isAfter(YearMonth.from(filtro.hasta())); mes = mes.plusMonths(1)) {
            LocalDate inicio = mes.atDay(1).isBefore(filtro.desde()) ? filtro.desde() : mes.atDay(1);
            LocalDate fin = mes.atEndOfMonth().isAfter(filtro.hasta()) ? filtro.hasta() : mes.atEndOfMonth();
            var datos = fuentes.comportamiento(inicio.atStartOfDay(zona).toOffsetDateTime(),
                    fin.plusDays(1).atStartOfDay(zona).toOffsetDateTime(), clientes);
            meses.add(new PuntoMes(mes.toString(), datos.map(FuentesKpis.Comportamiento::retencion).map(DashboardClientes::porcentaje).orElse(null), fin));
        }
        return new Dashboard(filtro.hasta(), new Periodo(filtro.desde(), filtro.hasta()),
                new Periodo(filtro.anterior().desde(), filtro.anterior().hasta()), tarjetas, meses);
    }

    private static BigDecimal porcentaje(FuentesKpis.Fraccion f) {
        return f.denominador().signum() == 0 ? null : f.numerador().multiply(BigDecimal.valueOf(100))
                .divide(f.denominador(), 2, RoundingMode.HALF_UP);
    }
    private static Tarjeta fraccion(String codigo, String nombre, Sentido sentido,
                                    Optional<FuentesKpis.Fraccion> actual, Optional<FuentesKpis.Fraccion> anterior) {
        return Tarjeta.de(codigo, nombre, "PORCENTAJE", sentido, actual.map(DashboardClientes::porcentaje).orElse(null),
                anterior.map(DashboardClientes::porcentaje).orElse(null), actual.map(FuentesKpis.Fraccion::numerador).orElse(null),
                actual.isEmpty() ? Motivo.NO_DISPONIBLE : actual.get().denominador().signum() == 0 ? Motivo.SIN_DATOS : null);
    }

    private static Tarjeta deClientes(String codigo, String nombre, Optional<Long> actual, Optional<Long> anterior) {
        BigDecimal valor = actual.map(BigDecimal::valueOf).orElse(null);
        BigDecimal previo = anterior.map(BigDecimal::valueOf).orElse(null);
        return Tarjeta.de(codigo, nombre, "CLIENTES", Sentido.SUBE, valor, previo, valor,
                actual.isEmpty() ? Motivo.NO_DISPONIBLE : null);
    }

    private static Tarjeta deKpi(CodigoKpi kpi, String nombre, Sentido sentido, List<FotografiaKpi> fotos,
                                 LocalDate inicio, LocalDate fin, LocalDate anteriorInicio, LocalDate anteriorFin) {
        Optional<FotografiaKpi> actual = ultimoConValor(fotos, kpi, inicio, fin);
        Optional<FotografiaKpi> anterior = ultimoConValor(fotos, kpi, anteriorInicio, anteriorFin);
        Motivo motivo = actual.isPresent() ? null : fotos.stream()
                .filter(f -> f.codigo() == kpi && !f.fecha().isBefore(inicio) && !f.fecha().isAfter(fin))
                .max(Comparator.comparing(FotografiaKpi::fecha)).map(FotografiaKpi::motivo).orElse(Motivo.SIN_DATOS);
        return Tarjeta.de(kpi.name(), nombre, kpi.unidad().name(), sentido,
                actual.map(FotografiaKpi::valor).orElse(null), anterior.map(FotografiaKpi::valor).orElse(null),
                actual.map(FotografiaKpi::numerador).orElse(null), motivo);
    }

    private static List<PuntoMes> tendencia(List<FotografiaKpi> fotos, LocalDate fecha) {
        List<PuntoMes> puntos = new ArrayList<>();
        YearMonth ultimo = YearMonth.from(fecha);
        for (YearMonth mes = ultimo.minusMonths(MESES_TENDENCIA - 1L); !mes.isAfter(ultimo); mes = mes.plusMonths(1)) {
            LocalDate fin = mes.equals(ultimo) ? fecha : mes.atEndOfMonth();
            Optional<FotografiaKpi> foto = ultimoConValor(fotos, CodigoKpi.K1, mes.atDay(1), fin);
            puntos.add(new PuntoMes(mes.toString(), foto.map(FotografiaKpi::valor).orElse(null),
                    foto.map(FotografiaKpi::fecha).orElse(null)));
        }
        return puntos;
    }

    private static Optional<FotografiaKpi> ultimoConValor(List<FotografiaKpi> fotos, CodigoKpi kpi, LocalDate desde,
                                                         LocalDate hasta) {
        return fotos.stream().filter(f -> f.codigo() == kpi && f.valor() != null && !f.fecha().isBefore(desde)
                && !f.fecha().isAfter(hasta)).max(Comparator.comparing(FotografiaKpi::fecha));
    }

    public enum Sentido { SUBE, BAJA }

    public enum Tendencia { MEJORA, EMPEORA, IGUAL }

    public record Periodo(LocalDate desde, LocalDate hasta) {
    }

    public record Dashboard(LocalDate fecha, Periodo periodo, Periodo periodoAnterior, List<Tarjeta> tarjetas,
                            List<PuntoMes> retencionMensual) {
    }

    /**
     * Una tarjeta con su valor, el del periodo anterior y la variación. {@code cantidad}: clientes que cuenta (en K2,
     * los clientes en riesgo alto). Sin valor, {@code motivo} dice por qué; sin anterior, no hay variación.
     */
    public record Tarjeta(String codigo, String nombre, String unidad, Sentido sentido, BigDecimal valor,
                          BigDecimal anterior, BigDecimal variacion, BigDecimal variacionPorcentual,
                          Tendencia tendencia, BigDecimal cantidad, Motivo motivo) {

        static Tarjeta de(String codigo, String nombre, String unidad, Sentido sentido, BigDecimal valor,
                          BigDecimal anterior, BigDecimal cantidad, Motivo motivo) {
            if (valor == null || anterior == null) {
                return new Tarjeta(codigo, nombre, unidad, sentido, valor, anterior, null, null, null, cantidad, motivo);
            }
            BigDecimal variacion = valor.subtract(anterior);
            BigDecimal porcentual = anterior.signum() == 0 ? null
                    : variacion.multiply(BigDecimal.valueOf(100)).divide(anterior.abs(), 2, RoundingMode.HALF_UP);
            Tendencia tendencia = variacion.signum() == 0 ? Tendencia.IGUAL
                    : (variacion.signum() > 0) == (sentido == Sentido.SUBE) ? Tendencia.MEJORA : Tendencia.EMPEORA;
            return new Tarjeta(codigo, nombre, unidad, sentido, valor, anterior, variacion, porcentual, tendencia,
                    cantidad, motivo);
        }
    }

    /** Retención de un mes ({@code AAAA-MM}): el último día del mes con valor, o vacío si no hubo. */
    public record PuntoMes(String mes, BigDecimal valor, LocalDate fecha) {
    }
}
