package com.maxiconecta.crm.comportamiento.salida;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.google.cloud.spring.pubsub.core.PubSubTemplate;
import com.google.cloud.spring.pubsub.core.publisher.PubSubPublisherOperations;
import com.google.protobuf.ByteString;
import com.google.pubsub.v1.PubsubMessage;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * SCRUM-656: entrega al menos una vez con UUID estable y una transacción por mensaje confirmado. SCRUM-712: cada fallo
 * espera el doble que el anterior (5, 10, 20 y 40 s) y en el intento {@code max-intentos} (5) el aviso pasa a
 * mensajes muertos ({@code MUERTO}) con el motivo en {@code ultimo_error}; ya no se intenta ni detiene los avisos
 * siguientes del cliente, y solo vuelve a publicarse si el administrador lo reprocesa.
 */
@Component
@ConditionalOnProperty(name = "comportamiento.salida-riesgo.enabled", havingValue = "true")
public class PublicadorRiesgoPubSub {
    public static final String RUTA = "cliente.riesgo.alto";
    private final JdbcTemplate jdbc;
    private final PubSubPublisherOperations pubsub;
    private final ObjectMapper json;
    private final ContextoClienteRiesgo contexto;
    private final TransactionTemplate transaccion;
    private final String topico;
    private final int lote;
    private final long esperaSegundos;
    private final int maxIntentos;

    public PublicadorRiesgoPubSub(JdbcTemplate jdbc, PubSubTemplate pubsub,
                                 ObjectProvider<DestinoRiesgoExterno> externo, ObjectMapper json,
                                 ContextoClienteRiesgo contexto, PlatformTransactionManager gestor,
                                 @Value("${comportamiento.salida-riesgo.topico:ucb-sis323-sub-b}") String topico,
                                 @Value("${comportamiento.salida-riesgo.lote:20}") int lote,
                                 @Value("${comportamiento.salida-riesgo.espera-segundos:10}") long esperaSegundos,
                                 @Value("${comportamiento.salida-riesgo.max-intentos:5}") int maxIntentos,
                                 @Value("${comportamiento.salida-riesgo.permitir-publicador-interno:false}") boolean permitirInterno) {
        if (topico.isBlank() || lote < 1 || esperaSegundos < 1 || maxIntentos < 1) {
            throw new IllegalArgumentException("Configuracion de salida de riesgo Pub/Sub invalida");
        }
        this.jdbc = jdbc;
        DestinoRiesgoExterno destino = externo.getIfAvailable();
        if (destino == null && !permitirInterno) {
            throw new IllegalArgumentException("Defina RIESGO_SALIDA_PROYECTO y credenciales para publicar en Google Cloud real; "
                    + "el publicador interno solo se permite explicitamente en pruebas");
        }
        this.pubsub = destino == null ? pubsub : destino.publicador();
        this.json = json;
        this.contexto = contexto;
        this.transaccion = new TransactionTemplate(gestor);
        this.transaccion.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.topico = topico;
        this.lote = lote;
        this.esperaSegundos = esperaSegundos;
        this.maxIntentos = maxIntentos;
    }

    @Scheduled(fixedDelayString = "${comportamiento.salida-riesgo.intervalo-ms:5000}",
            initialDelayString = "${comportamiento.salida-riesgo.intervalo-ms:5000}")
    public void publicarPendientes() {
        for (int i = 0; i < lote && !Thread.currentThread().isInterrupted(); i++) {
            if (!Boolean.TRUE.equals(transaccion.execute(estado -> publicarUno()))) {
                return;
            }
        }
    }

    private boolean publicarUno() {
        List<Pendiente> filas = jdbc.query("""
                SELECT s.secuencia, s.id_evento, s.cliente_id, s.contenido::text, s.intentos,
                       s.contextualizado_en IS NOT NULL AS contextualizado
                FROM comportamiento.salida_riesgo_abandono s
                WHERE s.publicado_en IS NULL AND s.estado <> 'MUERTO' AND s.proximo_intento <= now()
                  AND NOT EXISTS (SELECT 1 FROM comportamiento.salida_riesgo_abandono anterior
                      WHERE anterior.cliente_id = s.cliente_id AND anterior.secuencia < s.secuencia
                        AND anterior.publicado_en IS NULL AND anterior.estado <> 'MUERTO')
                ORDER BY s.secuencia LIMIT 1 FOR UPDATE OF s SKIP LOCKED
                """, (r, n) -> new Pendiente(r.getLong("secuencia"), r.getObject("id_evento", UUID.class),
                r.getLong("cliente_id"), r.getString("contenido"), r.getInt("intentos"), r.getBoolean("contextualizado")));
        if (filas.isEmpty()) {
            return false;
        }
        Pendiente evento = filas.get(0);
        String idMensaje;
        try {
            ObjectNode cuerpo = (ObjectNode) json.readTree(evento.contenido());
            cuerpo.put("secuencia", evento.secuencia());
            if (!evento.contextualizado()) {
                var datos = contexto.obtener(evento.cliente());
                OffsetDateTime ahora = OffsetDateTime.now(ZoneOffset.UTC);
                cuerpo.put("idCliente", datos.idCliente());
                cuerpo.put("segmento", datos.segmento());
                cuerpo.put("nivelFidelizacion", datos.nivelFidelizacion());
                cuerpo.put("contextualizadoEn", ahora.toString());
                jdbc.update("""
                        UPDATE comportamiento.salida_riesgo_abandono SET contenido = ?::jsonb,
                            contextualizado_en = ? WHERE secuencia = ?
                        """, cuerpo.toString(), ahora, evento.secuencia());
            }
            PubsubMessage mensaje = PubsubMessage.newBuilder().setData(ByteString.copyFromUtf8(cuerpo.toString()))
                    .putAttributes("ruta", RUTA).putAttributes("idEvento", evento.id().toString())
                    .putAttributes("contentType", "application/json").build();
            idMensaje = pubsub.publish(topico, mensaje).get(esperaSegundos, TimeUnit.SECONDS);
        } catch (Exception ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            long demora = Math.min(3600L, 5L * (1L << Math.min(evento.intentos(), 10)));
            String error = ex.getClass().getSimpleName() + ": " + ex.getMessage();
            boolean muerto = evento.intentos() + 1 >= maxIntentos;
            String estado = muerto ? "MUERTO" : "ERROR";
            jdbc.update("""
                    UPDATE comportamiento.salida_riesgo_abandono SET estado = ?, intentos = intentos + 1,
                        ultimo_error = ?, proximo_intento = now() + (? * interval '1 second'),
                        muerto_en = CASE WHEN ? THEN now() END,
                        resultado_reproceso = CASE WHEN reprocesado_en IS NOT NULL AND resultado_reproceso IS NULL
                            THEN ? ELSE resultado_reproceso END
                    WHERE secuencia = ?
                    """, estado, error.substring(0, Math.min(1000, error.length())), demora, muerto, estado,
                    evento.secuencia());
            return true;
        }
        // Una caída de BD después del envío revierte la fila: se reentregará con el mismo idEvento.
        jdbc.update("""
                UPDATE comportamiento.salida_riesgo_abandono SET estado = 'PUBLICADO', publicado_en = now(),
                    id_mensaje = ?, intentos = intentos + 1, ultimo_error = NULL,
                    resultado_reproceso = CASE WHEN reprocesado_en IS NOT NULL AND resultado_reproceso IS NULL
                        THEN 'PUBLICADO' ELSE resultado_reproceso END
                WHERE secuencia = ?
                """, idMensaje, evento.secuencia());
        return true;
    }

    private record Pendiente(long secuencia, UUID id, long cliente, String contenido, int intentos,
                             boolean contextualizado) { }
}
