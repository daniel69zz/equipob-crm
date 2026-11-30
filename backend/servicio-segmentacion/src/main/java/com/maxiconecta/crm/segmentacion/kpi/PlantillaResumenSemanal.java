package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.Kpi;
import com.maxiconecta.crm.segmentacion.kpi.ConsultaKpis.SerieKpis;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.format.DateTimeFormatter;

/**
 * Correo del resumen semanal de KPIs (SCRUM-748, SCRUM-717): una fila por KPI con su valor al cierre de la semana, su
 * semáforo según la meta (SCRUM-694) y la variación frente a la semana anterior (SCRUM-720), más el enlace para darse
 * de baja. Se arma en HTML y en texto plano, para los clientes de correo que no muestran HTML.
 *
 * <p>Los números van con coma decimal, como en el CRM. La variación de un porcentaje se da en puntos porcentuales
 * ({@code pp}), igual que en el PDF de los dashboards (SCRUM-705).
 */
@Component
public class PlantillaResumenSemanal {

    private static final DateTimeFormatter DIA_MES = DateTimeFormatter.ofPattern("dd/MM");
    private static final DateTimeFormatter FECHA = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private final String urlCrm;

    public PlantillaResumenSemanal(@Value("${crm.alertas.url-crm:http://localhost:4200}") String urlCrm) {
        this.urlCrm = urlCrm;
    }

    /** Asunto, texto plano y HTML del resumen de {@code serie} para un suscriptor con su enlace de baja. */
    public Correo generar(SerieKpis serie, String urlBaja) {
        String asunto = "Resumen semanal de KPIs: " + DIA_MES.format(serie.desde()) + " al " + FECHA.format(serie.hasta());
        return new Correo(asunto, texto(serie, urlBaja), html(serie, urlBaja));
    }

    String texto(SerieKpis serie, String urlBaja) {
        StringBuilder texto = new StringBuilder()
                .append("Estado de los KPIs de la semana del ").append(FECHA.format(serie.desde())).append(" al ")
                .append(FECHA.format(serie.hasta())).append(", comparado con la semana anterior.\n\n");
        for (Kpi kpi : serie.kpis()) {
            texto.append(simbolo(kpi.semaforo())).append(' ').append(kpi.codigo()).append(' ').append(kpi.nombre())
                    .append('\n')
                    .append("   Valor: ").append(valor(kpi.unidad(), kpi.semaforo().valor())).append('\n')
                    .append("   Semáforo: ").append(semaforo(kpi.semaforo())).append('\n')
                    .append("   Frente a la semana anterior: ").append(variacion(kpi)).append("\n\n");
        }
        return texto.append("Vea el detalle en ").append(urlCrm).append("/analisis/kpis\n\n")
                .append("Recibe este correo porque está suscrito al resumen semanal de KPIs del CRM.\n")
                .append("Para dejar de recibirlo: ").append(urlBaja).append('\n')
                .toString();
    }

    String html(SerieKpis serie, String urlBaja) {
        StringBuilder filas = new StringBuilder();
        for (Kpi kpi : serie.kpis()) {
            SemaforoKpi s = kpi.semaforo();
            filas.append("""
                    <tr>
                      <td style="padding:8px;border-bottom:1px solid #e5e7eb"><strong>%s</strong> %s</td>
                      <td style="padding:8px;border-bottom:1px solid #e5e7eb;text-align:right;white-space:nowrap">%s</td>
                      <td style="padding:8px;border-bottom:1px solid #e5e7eb"><span style="display:inline-block;padding:2px 8px;border-radius:999px;color:#fff;background:%s">%s</span></td>
                      <td style="padding:8px;border-bottom:1px solid #e5e7eb;color:%s">%s</td>
                    </tr>
                    """.formatted(e(kpi.codigo()), e(kpi.nombre()), e(valor(kpi.unidad(), s.valor())), color(s), e(semaforo(s)),
                    colorTendencia(kpi.comparacion()), e(variacion(kpi))));
        }
        return """
                <!doctype html>
                <html lang="es"><body style="margin:0;padding:16px;font-family:Arial,Helvetica,sans-serif;color:#111827">
                <h1 style="font-size:18px;margin:0 0 4px">Resumen semanal de KPIs</h1>
                <p style="margin:0 0 16px;color:#4b5563">Semana del %s al %s, comparada con la semana anterior (%s al %s).</p>
                <table role="presentation" style="border-collapse:collapse;width:100%%;max-width:720px;font-size:14px">
                <thead><tr style="text-align:left;background:#f3f4f6">
                  <th style="padding:8px">KPI</th><th style="padding:8px;text-align:right">Valor</th>
                  <th style="padding:8px">Semáforo</th><th style="padding:8px">Frente a la semana anterior</th>
                </tr></thead>
                <tbody>
                %s</tbody>
                </table>
                <p style="margin:16px 0"><a href="%s/analisis/kpis">Ver los indicadores en el CRM</a></p>
                <p style="margin:24px 0 0;font-size:12px;color:#6b7280">Recibe este correo porque está suscrito al resumen
                semanal de KPIs del CRM. <a href="%s">Darse de baja</a>.</p>
                </body></html>
                """.formatted(FECHA.format(serie.desde()), FECHA.format(serie.hasta()),
                FECHA.format(serie.desde().minusDays(7)), FECHA.format(serie.hasta().minusDays(7)), filas,
                e(urlCrm), e(urlBaja));
    }

    /** Valor en la unidad del KPI: 62,5 %, Bs 350,00 o 48,0 h; «Sin datos» si no hubo valor en la semana. */
    static String valor(String unidad, BigDecimal valor) {
        if (valor == null) {
            return "Sin datos";
        }
        return switch (unidad) {
            case "PORCENTAJE" -> numero(valor, 1) + " %";
            case "BOLIVIANOS" -> "Bs " + numero(valor, 2);
            case "HORAS" -> numero(valor, 1) + " h";
            default -> numero(valor, 2);
        };
    }

    static String semaforo(SemaforoKpi semaforo) {
        return switch (semaforo.color()) {
            case VERDE -> "Verde: cumple la meta";
            case AMARILLO -> "Amarillo: entre la alerta y la meta";
            case ROJO -> "Rojo: pasa el umbral de alerta";
            case GRIS -> semaforo.motivo() == SemaforoKpi.Motivo.SIN_META ? "Sin meta" : "Sin datos";
        };
    }

    /** «▲ +2,5 pp (+4,17 %), mejora», o el motivo cuando no se puede comparar. */
    static String variacion(Kpi kpi) {
        ComparacionKpi c = kpi.comparacion();
        if (c == null || !c.comparable()) {
            return c == null ? ComparacionKpi.SIN_DATOS_ANTERIOR : c.motivo();
        }
        String flecha = c.variacion().signum() > 0 ? "▲" : c.variacion().signum() < 0 ? "▼" : "=";
        String signo = c.variacion().signum() > 0 ? "+" : c.variacion().signum() < 0 ? "−" : "";
        BigDecimal magnitud = c.variacion().abs();
        String enUnidad = switch (kpi.unidad()) {
            case "PORCENTAJE" -> signo + numero(magnitud, 1) + " pp";
            case "BOLIVIANOS" -> signo + "Bs " + numero(magnitud, 2);
            case "HORAS" -> signo + numero(magnitud, 1) + " h";
            default -> signo + numero(magnitud, 2);
        };
        String porcentual = c.variacionPorcentual() == null ? ""
                : " (" + (c.variacionPorcentual().signum() > 0 ? "+" : c.variacionPorcentual().signum() < 0 ? "−" : "")
                        + numero(c.variacionPorcentual().abs(), 2) + " %)";
        String tendencia = switch (c.tendencia()) {
            case MEJORA -> "mejora";
            case EMPEORA -> "empeora";
            case IGUAL -> "sin cambio";
        };
        return flecha + " " + enUnidad + porcentual + ", " + tendencia;
    }

    private static String simbolo(SemaforoKpi semaforo) {
        return switch (semaforo.color()) {
            case VERDE -> "[VERDE]";
            case AMARILLO -> "[AMARILLO]";
            case ROJO -> "[ROJO]";
            case GRIS -> "[GRIS]";
        };
    }

    private static String color(SemaforoKpi semaforo) {
        return switch (semaforo.color()) {
            case VERDE -> "#1a7f37";
            case AMARILLO -> "#b58105";
            case ROJO -> "#b42318";
            case GRIS -> "#6b7280";
        };
    }

    private static String colorTendencia(ComparacionKpi comparacion) {
        if (comparacion == null || !comparacion.comparable()) {
            return "#6b7280";
        }
        return switch (comparacion.tendencia()) {
            case MEJORA -> "#1a7f37";
            case EMPEORA -> "#b42318";
            case IGUAL -> "#4b5563";
        };
    }

    private static String numero(BigDecimal valor, int decimales) {
        DecimalFormatSymbols simbolos = new DecimalFormatSymbols();
        simbolos.setDecimalSeparator(',');
        simbolos.setGroupingSeparator('.');
        DecimalFormat formato = new DecimalFormat(decimales == 0 ? "#,##0" : "#,##0." + "0".repeat(decimales), simbolos);
        formato.setRoundingMode(RoundingMode.HALF_UP);
        return formato.format(valor);
    }

    private static String e(String texto) {
        return HtmlUtils.htmlEscape(texto == null ? "" : texto, "UTF-8");
    }

    /** El correo listo para enviar. */
    public record Correo(String asunto, String texto, String html) {
    }
}
