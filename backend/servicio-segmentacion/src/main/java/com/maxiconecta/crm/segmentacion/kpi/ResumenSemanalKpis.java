package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.SerieKpis;
import com.maxiconecta.crm.segmentacion.kpi.PlantillaResumenSemanal.Correo;
import com.maxiconecta.crm.segmentacion.kpi.SuscripcionesResumenKpis.Destinatario;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.MailException;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.List;

/**
 * Proceso semanal del resumen de KPIs (SCRUM-747, SCRUM-717). Los lunes a las 08:00 de la zona del negocio envía a cada
 * suscriptor un correo con cada KPI de la semana que acaba de cerrar (lunes a domingo), su semáforo y la variación
 * frente a la semana anterior (criterio 1). Los datos son los de la API de KPIs ({@link ConsultaKpis}), así que el
 * correo dice lo mismo que el CRM.
 *
 * <p>Se reintenta solo: el mismo lunes vuelve a correr cada hora hasta el mediodía ({@code crm.kpis.resumen-semanal.cron})
 * y envía únicamente lo que falta. Cada envío se registra en {@link EnviosResumenKpis}, así que un reintento o una
 * ejecución a mano nunca manda dos veces el mismo resumen a la misma persona (criterio 3). Un correo que falla no
 * detiene a los demás.
 */
@Component
public class ResumenSemanalKpis {

    private static final Logger log = LoggerFactory.getLogger(ResumenSemanalKpis.class);

    private final ConsultaKpis consulta;
    private final SuscripcionesResumenKpis suscripciones;
    private final EnviosResumenKpis envios;
    private final PlantillaResumenSemanal plantilla;
    private final JavaMailSender correo;
    private final Clock reloj;
    private final ZoneId zona;
    private final String remitente;
    private final String urlCrm;

    public ResumenSemanalKpis(ConsultaKpis consulta, SuscripcionesResumenKpis suscripciones, EnviosResumenKpis envios,
                              PlantillaResumenSemanal plantilla, JavaMailSender correo, Clock reloj,
                              @Value("${crm.kpis.zona}") ZoneId zona,
                              @Value("${crm.alertas.correo.remitente:crm@maxiconecta.bo}") String remitente,
                              @Value("${crm.alertas.url-crm:http://localhost:4200}") String urlCrm) {
        this.consulta = consulta;
        this.suscripciones = suscripciones;
        this.envios = envios;
        this.plantilla = plantilla;
        this.correo = correo;
        this.reloj = reloj;
        this.zona = zona;
        this.remitente = remitente;
        this.urlCrm = urlCrm;
    }

    @Scheduled(cron = "${crm.kpis.resumen-semanal.cron}", zone = "${crm.kpis.zona}")
    public void ejecutar() {
        enviar(LocalDate.now(reloj.withZone(zona)).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)));
    }

    /**
     * Envía el resumen del lunes {@code semana}: la semana del lunes al domingo anteriores, comparada con la previa.
     * Solo a los suscriptores que todavía no lo recibieron.
     */
    public Resultado enviar(LocalDate semana) {
        if (semana.getDayOfWeek() != DayOfWeek.MONDAY) {
            throw new IllegalArgumentException("El resumen semanal se identifica por su lunes: " + semana);
        }
        List<Destinatario> destinatarios = suscripciones.destinatarios();
        if (destinatarios.isEmpty()) {
            log.info("Resumen semanal de KPIs del {}: no hay suscriptores con correo", semana);
            return new Resultado(0, 0, 0);
        }
        SerieKpis serie = consulta.consultar(semana.minusDays(7), semana.minusDays(1));
        int enviados = 0;
        int omitidos = 0;
        int fallidos = 0;
        for (Destinatario destinatario : destinatarios) {
            if (!envios.reclamar(semana, destinatario.usuario(), destinatario.correo())) {
                omitidos++;
                continue;
            }
            try {
                correo.send(mensaje(serie, destinatario));
                envios.marcarEnviado(semana, destinatario.usuario());
                enviados++;
            } catch (MailException | MessagingException ex) {
                envios.marcarError(semana, destinatario.usuario(), ex.getClass().getSimpleName() + ": " + ex.getMessage());
                log.warn("No se pudo enviar el resumen semanal del {} a {}: {}", semana, destinatario.usuario(),
                        ex.getMessage());
                fallidos++;
            }
        }
        log.info("Resumen semanal de KPIs del {}: {} enviados, {} ya enviados antes, {} con error", semana, enviados,
                omitidos, fallidos);
        return new Resultado(enviados, omitidos, fallidos);
    }

    private MimeMessage mensaje(SerieKpis serie, Destinatario destinatario) throws MessagingException {
        String urlBaja = urlCrm + "/api/segmentacion/resumen-semanal/baja?token=" + destinatario.token();
        Correo contenido = plantilla.generar(serie, urlBaja);
        MimeMessage mensaje = correo.createMimeMessage();
        MimeMessageHelper ayudante = new MimeMessageHelper(mensaje, true, "UTF-8");
        ayudante.setFrom(remitente);
        ayudante.setTo(destinatario.correo());
        ayudante.setSubject(contenido.asunto());
        ayudante.setText(contenido.texto(), contenido.html());
        // Botón «Cancelar suscripción» de los clientes de correo (RFC 2369 y RFC 8058).
        mensaje.setHeader("List-Unsubscribe", "<" + urlBaja + ">");
        mensaje.setHeader("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
        return mensaje;
    }

    /** Cuántos correos se enviaron, cuántos ya se habían enviado antes y cuántos fallaron (se reintentan). */
    public record Resultado(int enviados, int omitidos, int fallidos) {
    }
}
