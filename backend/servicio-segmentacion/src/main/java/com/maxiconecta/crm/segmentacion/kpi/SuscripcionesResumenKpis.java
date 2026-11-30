package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Suscripciones al resumen semanal de KPIs (SCRUM-749, tabla {@code segmentacion.resumen_kpi_suscripcion}). El correo
 * de cada suscriptor se lee de {@code seguridad.usuario}, administrado en el Gateway, como en las alertas (SCRUM-701).
 */
@Repository
public class SuscripcionesResumenKpis {

    private final JdbcTemplate jdbc;

    public SuscripcionesResumenKpis(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** La suscripción del usuario con su correo vigente; vacío si nunca se suscribió. */
    public Optional<Suscripcion> buscar(String usuario) {
        return jdbc.query("""
                SELECT s.usuario, s.token, s.activa, s.suscrita_en, s.baja_en, u.correo
                  FROM segmentacion.resumen_kpi_suscripcion s
                  LEFT JOIN seguridad.usuario u ON u.nombre_usuario = s.usuario
                 WHERE s.usuario = ?
                """, (fila, i) -> leer(fila.getString("usuario"), fila.getObject("token", UUID.class),
                fila.getBoolean("activa"), fila.getObject("suscrita_en", OffsetDateTime.class),
                fila.getObject("baja_en", OffsetDateTime.class), fila.getString("correo")), usuario)
                .stream().findFirst();
    }

    /** Correo del usuario en {@code seguridad.usuario}, o vacío si no tiene. */
    public Optional<String> correo(String usuario) {
        return jdbc.queryForList("SELECT correo FROM seguridad.usuario WHERE nombre_usuario = ? AND correo IS NOT NULL",
                String.class, usuario).stream().findFirst();
    }

    /** Suscribe al usuario o reactiva su suscripción, conservando su enlace de baja. */
    public void suscribir(String usuario) {
        jdbc.update("""
                INSERT INTO segmentacion.resumen_kpi_suscripcion (usuario, token) VALUES (?, ?)
                ON CONFLICT (usuario) DO UPDATE SET activa = TRUE, baja_en = NULL, suscrita_en = now()
                 WHERE NOT segmentacion.resumen_kpi_suscripcion.activa
                """, usuario, UUID.randomUUID());
    }

    /** Da de baja al usuario. Devuelve si tenía una suscripción activa. */
    public boolean darDeBaja(String usuario) {
        return jdbc.update("""
                UPDATE segmentacion.resumen_kpi_suscripcion SET activa = FALSE, baja_en = now()
                 WHERE usuario = ? AND activa
                """, usuario) > 0;
    }

    /** Si el enlace de baja corresponde a una suscripción (activa o no). */
    public boolean existeToken(UUID token) {
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT EXISTS (SELECT 1 FROM segmentacion.resumen_kpi_suscripcion WHERE token = ?)", Boolean.class, token));
    }

    /**
     * Da de baja desde el enlace del correo. Devuelve el usuario si el enlace existe (aunque ya estuviera de baja: abrir
     * dos veces el enlace no es un error), o vacío si no corresponde a ninguna suscripción.
     */
    public Optional<String> darDeBajaPorToken(UUID token) {
        List<String> usuario = jdbc.queryForList(
                "SELECT usuario FROM segmentacion.resumen_kpi_suscripcion WHERE token = ? FOR UPDATE", String.class, token);
        if (usuario.isEmpty()) {
            return Optional.empty();
        }
        darDeBaja(usuario.get(0));
        return Optional.of(usuario.get(0));
    }

    /**
     * Quienes reciben el resumen: suscripción activa, usuario activo con correo y un rol que todavía puede consultar
     * los reportes ({@code REPORTES_CONSULTAR}); quien perdió el permiso deja de recibirlo sin darse de baja.
     */
    public List<Destinatario> destinatarios() {
        return jdbc.query("""
                SELECT s.usuario, u.correo, s.token
                  FROM segmentacion.resumen_kpi_suscripcion s
                  JOIN seguridad.usuario u ON u.nombre_usuario = s.usuario
                 WHERE s.activa AND u.activo AND u.correo IS NOT NULL
                   AND EXISTS (SELECT 1 FROM seguridad.rol_permiso rp JOIN seguridad.permiso p ON p.id = rp.permiso_id
                                WHERE rp.rol_id = u.rol_id AND p.codigo = 'REPORTES_CONSULTAR')
                 ORDER BY s.usuario
                """, (fila, i) -> new Destinatario(fila.getString("usuario"), fila.getString("correo"),
                fila.getObject("token", UUID.class)));
    }

    private static Suscripcion leer(String usuario, UUID token, boolean activa, OffsetDateTime suscritaEn,
                                    OffsetDateTime bajaEn, String correo) {
        return new Suscripcion(usuario, token, activa, suscritaEn, bajaEn, correo);
    }

    public record Suscripcion(String usuario, UUID token, boolean activa, OffsetDateTime suscritaEn,
                              OffsetDateTime bajaEn, String correo) {
    }

    /** Un suscriptor al que se le envía el resumen, con su enlace de baja. */
    public record Destinatario(String usuario, String correo, UUID token) {
    }
}
