package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Duration;
import java.time.LocalDate;

/**
 * Registro de los envíos del resumen semanal (SCRUM-747, tabla {@code segmentacion.resumen_kpi_envio}). Cada método
 * se confirma solo (sin transacción alrededor): la marca de «reclamado» tiene que estar guardada antes de llamar al
 * servidor de correo, para que un reintento en paralelo o posterior no vuelva a enviarlo (criterio 3 de SCRUM-717).
 */
@Repository
public class EnviosResumenKpis {

    /** Tiempo tras el cual un envío que quedó en ENVIANDO (el proceso se cayó) se puede reintentar. */
    static final Duration RECLAMO_VENCIDO = Duration.ofMinutes(15);

    private final JdbcTemplate jdbc;

    public EnviosResumenKpis(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * Reclama el envío de la semana para el usuario. Devuelve {@code true} si le toca enviarlo: es la primera vez, el
     * anterior falló o su reclamo venció. Devuelve {@code false} si ya se envió o si otro proceso lo está enviando.
     */
    public boolean reclamar(LocalDate semana, String usuario, String correo) {
        return jdbc.update("""
                INSERT INTO segmentacion.resumen_kpi_envio AS e (semana, usuario, correo, estado)
                VALUES (?, ?, ?, 'ENVIANDO')
                ON CONFLICT (semana, usuario) DO UPDATE
                   SET estado = 'ENVIANDO', correo = EXCLUDED.correo, intentos = e.intentos + 1, reclamado_en = now(),
                       error = NULL
                 WHERE e.estado = 'ERROR'
                    OR (e.estado = 'ENVIANDO' AND e.reclamado_en < now() - make_interval(mins => ?))
                """, semana, usuario, correo, (int) RECLAMO_VENCIDO.toMinutes()) > 0;
    }

    public void marcarEnviado(LocalDate semana, String usuario) {
        jdbc.update("""
                UPDATE segmentacion.resumen_kpi_envio SET estado = 'ENVIADO', enviado_en = now(), error = NULL
                 WHERE semana = ? AND usuario = ?
                """, semana, usuario);
    }

    public void marcarError(LocalDate semana, String usuario, String error) {
        jdbc.update("""
                UPDATE segmentacion.resumen_kpi_envio SET estado = 'ERROR', error = ? WHERE semana = ? AND usuario = ?
                """, error.substring(0, Math.min(500, error.length())), semana, usuario);
    }
}
