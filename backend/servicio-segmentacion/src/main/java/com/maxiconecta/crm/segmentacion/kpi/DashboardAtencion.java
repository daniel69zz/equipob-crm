package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.DashboardClientes.Periodo;
import com.maxiconecta.crm.segmentacion.kpi.DashboardClientes.Sentido;
import com.maxiconecta.crm.segmentacion.kpi.DashboardClientes.Tarjeta;
import com.maxiconecta.crm.segmentacion.kpi.FotografiaKpi.Motivo;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardAtencion.Carga;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardAtencion.Datos;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * Dashboard de atención del Supervisor de Atención (SCRUM-688, SCRUM-664): equilibrar la carga y mejorar la atención.
 * <ul>
 *   <li>Tarjetas de CSAT (K6, criterio 1) y tiempo promedio de resolución en horas (K7, criterio 2) del periodo de
 *       {@code crm.kpis.ventana-dias} días, con su variación frente al anterior; y las interacciones abiertas hoy.</li>
 *   <li>La carga actual por agente y por tipo, del agente más cargado al menos (criterio 3).</li>
 * </ul>
 * Los reclamos creados por una calificación baja cuentan en el tiempo de resolución como cualquier reclamo (criterio
 * 4); {@code reclamosPorCalificacion} dice cuántos fueron.
 */
@Service
public class DashboardAtencion {

    static final String SIN_ASIGNAR = "Sin asignar";

    private final FuenteDashboardAtencion fuente;
    private final ZoneId zona;
    private final int ventanaDias;

    public DashboardAtencion(FuenteDashboardAtencion fuente, @Value("${crm.kpis.zona}") ZoneId zona,
                             @Value("${crm.kpis.ventana-dias}") int ventanaDias) {
        this.fuente = fuente;
        this.zona = zona;
        this.ventanaDias = ventanaDias;
    }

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
        List<Agente> agentes = agentes(actual.map(Datos::carga).orElse(List.of()));
        Long abiertas = actual.map(d -> agentes.stream().mapToLong(Agente::total).sum()).orElse(null);
        List<Tarjeta> tarjetas = List.of(
                tarjeta("K6", "Satisfacción (CSAT)", "PORCENTAJE", Sentido.SUBE, actual, anterior, DashboardAtencion::csat,
                        d -> BigDecimal.valueOf(d.satisfaccion().calificaciones())),
                tarjeta("K7", "Tiempo promedio de resolución", "HORAS", Sentido.BAJA, actual, anterior,
                        DashboardAtencion::horasPromedio, d -> BigDecimal.valueOf(d.resolucion().cerradas())),
                // La carga es la de hoy: no tiene periodo anterior.
                Tarjeta.de("ABIERTAS", "Interacciones abiertas", "INTERACCIONES", Sentido.BAJA,
                        abiertas == null ? null : BigDecimal.valueOf(abiertas), null,
                        abiertas == null ? null : BigDecimal.valueOf(agentes.size()),
                        actual.isEmpty() ? Motivo.NO_DISPONIBLE : null));
        return new Dashboard(fecha, new Periodo(inicio, fecha), new Periodo(filtro.anterior().desde(),
                anteriorFin), actual.isPresent(), tarjetas, agentes,
                actual.map(d -> d.resolucion().porCalificacion()).orElse(0L));
    }

    private static Tarjeta tarjeta(String codigo, String nombre, String unidad, Sentido sentido, Optional<Datos> actual,
                                   Optional<Datos> anterior, Function<Datos, BigDecimal> valor,
                                   Function<Datos, BigDecimal> cantidad) {
        BigDecimal ahora = actual.map(valor).orElse(null);
        Motivo motivo = actual.isEmpty() ? Motivo.NO_DISPONIBLE : ahora == null ? Motivo.SIN_DATOS : null;
        return Tarjeta.de(codigo, nombre, unidad, sentido, ahora, anterior.map(valor).orElse(null),
                actual.map(cantidad).orElse(null), motivo);
    }

    /** K6: calificaciones de 4 y 5 por cada 100; sin calificaciones, sin valor. */
    static BigDecimal csat(Datos d) {
        long total = d.satisfaccion().calificaciones();
        return total == 0 ? null : BigDecimal.valueOf(d.satisfaccion().satisfechas()).multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    /** K7: horas de resolución entre consultas y reclamos cerrados; sin cerradas, sin valor. */
    static BigDecimal horasPromedio(Datos d) {
        long cerradas = d.resolucion().cerradas();
        return cerradas == 0 ? null : d.resolucion().horas().divide(BigDecimal.valueOf(cerradas), 2, RoundingMode.HALF_UP);
    }

    /** Agrupa la carga por agente, con su detalle por tipo, del más cargado al menos; sin asignar, al final. */
    static List<Agente> agentes(List<Carga> carga) {
        Map<String, Map<String, PorTipo>> porAgente = new LinkedHashMap<>();
        for (Carga fila : carga) {
            String agente = fila.responsable() == null ? SIN_ASIGNAR : fila.responsable();
            porAgente.computeIfAbsent(agente, a -> new LinkedHashMap<>())
                    .put(fila.tipo(), new PorTipo(fila.tipo(), fila.abiertas(), fila.enProceso()));
        }
        List<Agente> agentes = new ArrayList<>();
        porAgente.forEach((agente, tipos) -> agentes.add(new Agente(agente, !SIN_ASIGNAR.equals(agente),
                List.copyOf(tipos.values()), tipos.values().stream().mapToLong(t -> t.abiertas() + t.enProceso()).sum())));
        agentes.sort(Comparator.comparing(Agente::asignado).reversed()
                .thenComparing(Agente::total, Comparator.reverseOrder()).thenComparing(Agente::agente));
        return agentes;
    }

    public record PorTipo(String tipo, long abiertas, long enProceso) {
    }

    public record Agente(String agente, boolean asignado, List<PorTipo> porTipo, long total) {
    }

    public record Dashboard(LocalDate fecha, Periodo periodo, Periodo periodoAnterior, boolean disponible,
                            List<Tarjeta> tarjetas, List<Agente> carga, long reclamosPorCalificacion) {
    }
}
