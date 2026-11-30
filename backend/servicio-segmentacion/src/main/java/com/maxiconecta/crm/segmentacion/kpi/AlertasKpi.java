package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.SemaforoKpi.Color;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Alertas de KPIs en rojo (SCRUM-700, SCRUM-666). Al terminar el cálculo diario se evalúa el semáforo de cada KPI con
 * su meta y su umbral (SCRUM-665):
 * <ul>
 *   <li>en rojo y sin alerta abierta: se crea una con el KPI, el valor y la meta (criterio 1) y se avisa por correo a
 *       los gerentes (criterio 4);</li>
 *   <li>en rojo con una alerta abierta: no se crea otra (criterio 2);</li>
 *   <li>en verde o amarillo: se cierra la alerta abierta, y si vuelve a rojo habrá una nueva;</li>
 *   <li>en gris (sin meta o sin datos): no cambia nada.</li>
 * </ul>
 * Recalcular el mismo día no duplica: la clave única parcial de {@code alerta_kpi} admite una sola abierta por KPI.
 */
@Service
public class AlertasKpi {

    private static final Logger log = LoggerFactory.getLogger(AlertasKpi.class);

    private final JdbcTemplate jdbc;
    private final MetasKpi metas;
    private final NotificadorAlertasKpi notificador;

    public AlertasKpi(JdbcTemplate jdbc, MetasKpi metas, NotificadorAlertasKpi notificador) {
        this.jdbc = jdbc;
        this.metas = metas;
        this.notificador = notificador;
    }

    /** @return las alertas creadas en esta evaluación */
    public List<Alerta> evaluar(LocalDate fecha, List<FotografiaKpi> fotografias) {
        Map<String, MetaKpi> porCodigo = metas.listar().stream().collect(Collectors.toMap(MetaKpi::codigo,
                Function.identity()));
        List<Alerta> nuevas = new ArrayList<>();
        for (FotografiaKpi foto : fotografias) {
            MetaKpi meta = porCodigo.get(foto.codigo().name());
            if (meta == null) {
                continue;
            }
            SemaforoKpi semaforo = SemaforoKpi.evaluar(meta.sentido(), foto.fecha(), foto.valor(), meta.meta(),
                    meta.umbralAlerta());
            if (semaforo.color() == Color.ROJO) {
                abrir(foto, meta).ifPresent(nuevas::add);
            } else if (semaforo.color() == Color.VERDE || semaforo.color() == Color.AMARILLO) {
                cerrar(foto.codigo().name(), fecha);
            }
        }
        // El correo va después de guardar: si el servidor de correo falla, la alerta ya está en la campana.
        if (!nuevas.isEmpty() && TransactionSynchronizationManager.isActualTransactionActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    nuevas.forEach(notificador::notificar);
                }
            });
        } else {
            nuevas.forEach(notificador::notificar);
        }
        return nuevas;
    }

    private java.util.Optional<Alerta> abrir(FotografiaKpi foto, MetaKpi meta) {
        List<Alerta> creada = jdbc.query("""
                INSERT INTO segmentacion.alerta_kpi (codigo, fecha, valor, meta, umbral_alerta)
                VALUES (?, ?, ?, ?, ?)
                ON CONFLICT (codigo) WHERE resuelta_en IS NULL DO NOTHING
                RETURNING id, codigo, fecha, valor, meta, umbral_alerta, creada_en
                """, (r, n) -> new Alerta(r.getLong("id"), r.getString("codigo"), meta.nombre(), meta.unidad(),
                r.getObject("fecha", LocalDate.class), r.getBigDecimal("valor"), r.getBigDecimal("meta"),
                r.getBigDecimal("umbral_alerta"), r.getObject("creada_en", OffsetDateTime.class)),
                foto.codigo().name(), foto.fecha(), foto.valor(), meta.meta(), meta.umbralAlerta());
        if (creada.isEmpty()) {
            log.debug("{} sigue en rojo con una alerta abierta; no se crea otra", foto.codigo());
            return java.util.Optional.empty();
        }
        log.info("Alerta {}: {} en rojo el {} ({} frente a la meta {})", creada.get(0).id(), foto.codigo(),
                foto.fecha(), foto.valor(), meta.meta());
        return java.util.Optional.of(creada.get(0));
    }

    private void cerrar(String codigo, LocalDate fecha) {
        int cerradas = jdbc.update("UPDATE segmentacion.alerta_kpi SET resuelta_en = now(), resuelta_fecha = ? "
                + "WHERE codigo = ? AND resuelta_en IS NULL", fecha, codigo);
        if (cerradas > 0) {
            log.info("{} salió del rojo el {}: su alerta se cierra", codigo, fecha);
        }
    }

    /** Una alerta con el KPI, el valor que lo dejó en rojo, la meta y el umbral. */
    public record Alerta(long id, String codigo, String nombre, String unidad, LocalDate fecha, BigDecimal valor,
                         BigDecimal meta, BigDecimal umbralAlerta, OffsetDateTime creadaEn) {
    }
}
