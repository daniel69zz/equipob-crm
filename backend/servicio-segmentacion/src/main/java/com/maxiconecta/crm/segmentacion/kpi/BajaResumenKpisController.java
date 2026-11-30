package com.maxiconecta.crm.segmentacion.kpi;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.util.HtmlUtils;

import java.util.Optional;
import java.util.UUID;

/**
 * Baja del resumen semanal desde el enlace del correo (SCRUM-749, criterio 2 de SCRUM-717). Es pública en el Gateway:
 * quien abre el correo puede no tener sesión en el CRM. El {@code token} de la suscripción identifica al suscriptor.
 *
 * <ul>
 *   <li>{@code GET} muestra una página con el botón «Darme de baja»: los antivirus y las vistas previas del correo abren
 *       los enlaces, y no deben dar de baja a nadie sin que lo pida.</li>
 *   <li>{@code POST} da de baja. También lo usan los clientes de correo con el botón de baja en un clic
 *       ({@code List-Unsubscribe-Post}, RFC 8058).</li>
 * </ul>
 */
@RestController
@RequestMapping("/api/segmentacion/resumen-semanal/baja")
public class BajaResumenKpisController {

    private final SuscripcionesResumenKpis suscripciones;

    public BajaResumenKpisController(SuscripcionesResumenKpis suscripciones) {
        this.suscripciones = suscripciones;
    }

    @GetMapping(produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> confirmar(@RequestParam(required = false) String token) {
        if (leer(token).filter(suscripciones::existeToken).isEmpty()) {
            return invalido();
        }
        return ResponseEntity.ok(pagina("Dejar de recibir el resumen semanal", """
                <p>Ya no recibirá cada lunes el correo con el estado de los KPIs del CRM.</p>
                <form method="post" action="baja?token=%s"><button type="submit">Darme de baja</button></form>
                """.formatted(HtmlUtils.htmlEscape(token.strip()))));
    }

    @PostMapping(produces = MediaType.TEXT_HTML_VALUE)
    @Transactional
    public ResponseEntity<String> darDeBaja(@RequestParam(required = false) String token) {
        Optional<String> usuario = leer(token).flatMap(suscripciones::darDeBajaPorToken);
        if (usuario.isEmpty()) {
            return invalido();
        }
        return ResponseEntity.ok(pagina("Se dio de baja", """
                <p>No recibirá más el resumen semanal de KPIs. Puede volver a suscribirse desde
                Análisis › Indicadores clave en el CRM.</p>
                """));
    }

    private static Optional<UUID> leer(String token) {
        try {
            return token == null || token.isBlank() ? Optional.empty() : Optional.of(UUID.fromString(token.strip()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static ResponseEntity<String> invalido() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).contentType(MediaType.TEXT_HTML)
                .body(pagina("Enlace no válido", """
                        <p>El enlace para darse de baja no es válido. Puede darse de baja desde
                        Análisis › Indicadores clave en el CRM.</p>
                        """));
    }

    private static String pagina(String titulo, String cuerpo) {
        return """
                <!doctype html>
                <html lang="es"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
                <title>%s</title></head>
                <body style="font-family:Arial,Helvetica,sans-serif;max-width:560px;margin:48px auto;padding:0 16px;color:#111827">
                <h1 style="font-size:20px">%s</h1>
                %s</body></html>
                """.formatted(titulo, titulo, cuerpo);
    }
}
