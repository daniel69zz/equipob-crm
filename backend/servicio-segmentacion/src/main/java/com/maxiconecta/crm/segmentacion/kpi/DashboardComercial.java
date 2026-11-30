package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.DashboardClientes.Periodo;
import com.maxiconecta.crm.segmentacion.kpi.DashboardClientes.Sentido;
import com.maxiconecta.crm.segmentacion.kpi.DashboardClientes.Tarjeta;
import com.maxiconecta.crm.segmentacion.kpi.FotografiaKpi.Motivo;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardComercial.ClienteValor;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardComercial.Datos;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardComercial.VentaCategoria;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * Dashboard comercial del Analista Comercial (SCRUM-674, SCRUM-662): qué impulsa los ingresos.
 * <ul>
 *   <li>Tarjetas de ticket promedio (K3), valor promedio por cliente (K4) y frecuencia promedio de compra, con la
 *       misma fórmula que los KPIs, frente al periodo anterior de {@code crm.kpis.ventana-dias} días (criterio 1,
 *       SCRUM-677). Sin compras en el periodo, la tarjeta queda sin valor con {@code SIN_DATOS}, nunca en 0
 *       (criterio 4).</li>
 *   <li>Ventas por categoría de mayor a menor (criterio 2) y los 10 clientes de mayor valor del periodo.</li>
 * </ul>
 * Las compras anuladas no cuentan (criterio 3): servicio-comportamiento aplica la regla de compra vigente.
 */
@Service
public class DashboardComercial {

    private final FuenteDashboardComercial fuente;
    private final ZoneId zona;
    private final int ventanaDias;

    public DashboardComercial(FuenteDashboardComercial fuente, @Value("${crm.kpis.zona}") ZoneId zona,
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
        List<Tarjeta> tarjetas = List.of(
                tarjeta("K3", "Ticket promedio", "BOLIVIANOS", actual, anterior, DashboardComercial::ticket,
                        d -> BigDecimal.valueOf(d.ventana().compras())),
                tarjeta("K4", "Valor promedio por cliente", "BOLIVIANOS", actual, anterior, DashboardComercial::valorPorCliente,
                        d -> BigDecimal.valueOf(d.acumulado().clientes())),
                tarjeta("FRECUENCIA", "Frecuencia promedio de compra", "COMPRAS_POR_CLIENTE", actual, anterior,
                        DashboardComercial::frecuencia, d -> BigDecimal.valueOf(d.ventana().clientes())));
        return new Dashboard(fecha, new Periodo(inicio, fecha), new Periodo(filtro.anterior().desde(),
                anteriorFin), actual.isPresent(), tarjetas,
                actual.map(Datos::categorias).orElse(List.of()), actual.map(Datos::clientesTop).orElse(List.of()),
                actual.map(Datos::comprasAnuladas).orElse(0L));
    }

    private static Tarjeta tarjeta(String codigo, String nombre, String unidad, Optional<Datos> actual,
                                   Optional<Datos> anterior, Function<Datos, BigDecimal> valor,
                                   Function<Datos, BigDecimal> cantidad) {
        BigDecimal ahora = actual.map(valor).orElse(null);
        Motivo motivo = actual.isEmpty() ? Motivo.NO_DISPONIBLE : ahora == null ? Motivo.SIN_DATOS : null;
        return Tarjeta.de(codigo, nombre, unidad, Sentido.SUBE, ahora, anterior.map(valor).orElse(null),
                actual.map(cantidad).orElse(null), motivo);
    }

    /** K3: monto vigente entre compras vigentes; sin compras, sin valor. */
    static BigDecimal ticket(Datos d) {
        return cociente(d.ventana().monto(), d.ventana().compras());
    }

    /** K4: monto acumulado entre clientes con compras hasta el cierre. */
    static BigDecimal valorPorCliente(Datos d) {
        return cociente(d.acumulado().monto(), d.acumulado().clientes());
    }

    /** Compras vigentes por cliente que compró en el periodo. */
    static BigDecimal frecuencia(Datos d) {
        return cociente(BigDecimal.valueOf(d.ventana().compras()), d.ventana().clientes());
    }

    private static BigDecimal cociente(BigDecimal numerador, long denominador) {
        return denominador == 0 ? null : numerador.divide(BigDecimal.valueOf(denominador), 2, RoundingMode.HALF_UP);
    }

    /**
     * {@code disponible}: si servicio-comportamiento respondió. {@code comprasAnuladas}: las del periodo que no
     * cuentan.
     */
    public record Dashboard(LocalDate fecha, Periodo periodo, Periodo periodoAnterior, boolean disponible,
                            List<Tarjeta> tarjetas, List<VentaCategoria> categorias, List<ClienteValor> clientesTop,
                            long comprasAnuladas) {
    }
}
