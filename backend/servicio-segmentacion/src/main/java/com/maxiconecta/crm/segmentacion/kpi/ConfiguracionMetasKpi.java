package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.reporte.AuditoriaReportes;
import com.maxiconecta.crm.segmentacion.reporte.AuditoriaReportes.CambioMetaKpi;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.List;

/**
 * Configuración de la meta y el umbral de alerta de cada KPI (SCRUM-693, SCRUM-665). Valida la coherencia con el
 * sentido del KPI antes de guardar (criterio 2) y registra cada cambio en la auditoría compartida con el usuario, la
 * fecha y los valores anterior y nuevo, en la misma transacción (criterio 1): si la auditoría falla, el cambio no
 * queda.
 */
@Service
public class ConfiguracionMetasKpi {

    /** Cambios que se devuelven como máximo en el historial de un KPI. */
    static final int MAX_HISTORIAL = 500;

    private final MetasKpi metas;
    private final AuditoriaReportes auditoria;

    public ConfiguracionMetasKpi(MetasKpi metas, AuditoriaReportes auditoria) {
        this.metas = metas;
        this.auditoria = auditoria;
    }

    @Transactional(readOnly = true)
    public List<MetaKpi> listar() {
        return metas.listar();
    }

    /**
     * SCRUM-752: los cambios de la meta y el umbral de un KPI, del más reciente al más antiguo (SCRUM-718), con el
     * valor anterior, el nuevo, el usuario y la fecha. 404 si el KPI no existe.
     */
    @Transactional(readOnly = true)
    public List<CambioMetaKpi> historial(String codigo, int limite) {
        if (limite < 1 || limite > MAX_HISTORIAL) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El límite del historial debe estar entre 1 y " + MAX_HISTORIAL);
        }
        MetaKpi kpi = metas.buscar(normalizar(codigo))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe el KPI " + codigo));
        return auditoria.cambiosMetaKpi(kpi.codigo(), limite);
    }

    /**
     * Crea o cambia la meta de un KPI. {@code version} es la que vio el usuario: si otro la cambió mientras tanto
     * responde 409 para no pisar su cambio. Es opcional al crear la primera meta.
     */
    @Transactional
    public MetaKpi guardar(String codigo, BigDecimal meta, BigDecimal umbral, Integer version, String usuario) {
        MetaKpi actual = buscar(codigo);
        ReglasMetaKpi.validar(actual.codigo(), actual.nombre(), actual.unidad(), actual.sentido(), meta, umbral)
                .ifPresent(motivo -> {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST, motivo);
                });
        comprobarVersion(actual, version);
        metas.guardar(actual.codigo(), meta, umbral, usuario);
        MetaKpi nueva = buscar(codigo);
        auditoria.registrarMetaKpi(usuario, actual, nueva);
        return nueva;
    }

    /** Quita la meta de un KPI: se muestra en gris, sin semáforo (criterio 4). */
    @Transactional
    public MetaKpi eliminar(String codigo, Integer version, String usuario) {
        MetaKpi actual = buscar(codigo);
        if (!actual.configurada()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, actual.codigo() + " no tiene una meta configurada");
        }
        comprobarVersion(actual, version);
        metas.eliminar(actual.codigo());
        MetaKpi sinMeta = buscar(codigo);
        auditoria.registrarMetaKpi(usuario, actual, sinMeta);
        return sinMeta;
    }

    private MetaKpi buscar(String codigo) {
        return metas.buscarParaCambiar(normalizar(codigo))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No existe el KPI " + codigo));
    }

    private static String normalizar(String codigo) {
        return codigo == null ? "" : codigo.strip().toUpperCase();
    }

    private static void comprobarVersion(MetaKpi actual, Integer version) {
        if (version != null && !version.equals(actual.version())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Otro usuario cambió la meta de " + actual.codigo() + " mientras tanto; vuelva a cargarla");
        }
    }
}
