package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.AlertasKpi.Alerta;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Correo de una alerta de KPI en rojo a los gerentes (SCRUM-701, criterio 4 de SCRUM-666): los usuarios activos con
 * rol {@code GERENTE_COMERCIAL} que tienen correo ({@code seguridad.usuario}, administrados en el Gateway). Van en copia
 * oculta. Un fallo del servidor de correo no detiene el cálculo: queda en la alerta ({@code correo_error}) y la alerta
 * se ve igual en la campana.
 */
@Component
public class NotificadorAlertasKpi {

    private static final Logger log = LoggerFactory.getLogger(NotificadorAlertasKpi.class);
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final JdbcTemplate jdbc;
    private final JavaMailSender correo;
    private final String remitente;
    private final String urlCrm;

    public NotificadorAlertasKpi(JdbcTemplate jdbc, JavaMailSender correo,
                                 @Value("${crm.alertas.correo.remitente:crm@maxiconecta.bo}") String remitente,
                                 @Value("${crm.alertas.url-crm:http://localhost:4200}") String urlCrm) {
        this.jdbc = jdbc;
        this.correo = correo;
        this.remitente = remitente;
        this.urlCrm = urlCrm;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void notificar(Alerta alerta) {
        List<String> gerentes = jdbc.queryForList("""
                SELECT u.correo FROM seguridad.usuario u JOIN seguridad.rol r ON r.id = u.rol_id
                 WHERE r.codigo = 'GERENTE_COMERCIAL' AND u.activo AND u.correo IS NOT NULL
                 ORDER BY u.correo
                """, String.class);
        if (gerentes.isEmpty()) {
            registrar(alerta.id(), 0, "No hay gerentes con correo configurado");
            log.warn("Alerta {} sin correo: no hay gerentes con correo configurado", alerta.id());
            return;
        }
        SimpleMailMessage mensaje = new SimpleMailMessage();
        mensaje.setFrom(remitente);
        mensaje.setBcc(gerentes.toArray(String[]::new));
        mensaje.setSubject("KPI en rojo: " + alerta.codigo() + " " + alerta.nombre());
        mensaje.setText(texto(alerta));
        try {
            correo.send(mensaje);
            registrar(alerta.id(), gerentes.size(), null);
        } catch (MailException ex) {
            String error = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            registrar(alerta.id(), 0, error.substring(0, Math.min(500, error.length())));
            log.warn("No se pudo enviar el correo de la alerta {}: {}", alerta.id(), ex.getMessage());
        }
    }

    String texto(Alerta alerta) {
        return """
                El KPI %s %s quedó en rojo en el cálculo del %s.

                Valor: %s
                Meta: %s
                Umbral de alerta: %s

                Revise los indicadores en %s/analisis/kpis antes del siguiente cierre.
                """.formatted(alerta.codigo(), alerta.nombre(), FECHA.format(alerta.fecha()),
                alerta.valor().toPlainString(), alerta.meta().toPlainString(), alerta.umbralAlerta().toPlainString(),
                urlCrm);
    }

    private void registrar(long alerta, int destinatarios, String error) {
        jdbc.update("UPDATE segmentacion.alerta_kpi SET correo_enviado_en = CASE WHEN ? THEN now() END, "
                + "correo_destinatarios = ?, correo_error = ? WHERE id = ?", error == null, destinatarios, error, alerta);
    }
}
