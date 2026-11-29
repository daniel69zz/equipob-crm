package com.maxiconecta.crm.interacciones.calificacion;

import com.maxiconecta.crm.interacciones.calificacion.BitacoraCalificaciones.Estado;
import com.maxiconecta.crm.interacciones.compras.ComprasCliente;
import com.maxiconecta.crm.interacciones.perfil.ClientesPerfil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/**
 * Procesa una calificación post-compra RIO-CRM-07 de Marketplace y Ventas (SCRUM-646, SCRUM-643). La recibe el
 * receptor de RabbitMQ o la suscripción de Pub/Sub, con el mismo tratamiento:
 * <ol>
 *   <li>la anota en la bitácora con el mensaje original;</li>
 *   <li>la valida contra el contrato y la descarta si el {@code idEvento} ya se procesó o la compra ya tiene
 *       calificación (idempotencia, criterio 2);</li>
 *   <li>comprueba que el cliente exista en el CRM y que la compra sea suya (criterio 4);</li>
 *   <li>guarda la calificación y, si es de 1 o 2, crea el reclamo automático, todo en una transacción
 *       (criterios 1 y 3).</li>
 * </ol>
 * Un evento inválido queda {@code FALLIDO} y se rechaza a mensajes muertos (el respaldo) sin reintentos. Un error
 * transitorio (Perfil, Comportamiento o la base no responden) queda {@code FALLIDO} en esa entrega y se propaga para
 * que el broker reintente con espera creciente; en el intento {@code crm.mensajeria.max-intentos} (5) la ingesta lo
 * rechaza a mensajes muertos con el motivo del último error (SCRUM-648, SCRUM-712). Cada entrega cuenta como un
 * intento, así que la regla es la misma en RabbitMQ y en Pub/Sub.
 */
@Service
public class IngestaCalificaciones {

    private static final Logger log = LoggerFactory.getLogger(IngestaCalificaciones.class);

    /** Inicio de la causa de un error transitorio, que el broker reintenta; el monitoreo lo distingue así. */
    public static final String CAUSA_TRANSITORIA = "Error transitorio; se reintentará: ";

    private final LectorCalificaciones lector;
    private final BitacoraCalificaciones bitacora;
    private final RegistroCalificaciones calificaciones;
    private final ReclamoPorCalificacion reclamos;
    private final ClientesPerfil perfiles;
    private final ComprasCliente compras;
    private final TransactionTemplate transaccion;
    private final int maxIntentos;

    public IngestaCalificaciones(LectorCalificaciones lector, BitacoraCalificaciones bitacora,
                                 RegistroCalificaciones calificaciones, ReclamoPorCalificacion reclamos,
                                 ClientesPerfil perfiles, ComprasCliente compras, TransactionTemplate transaccion,
                                 @Value("${crm.mensajeria.max-intentos:5}") int maxIntentos) {
        if (maxIntentos < 1) {
            throw new IllegalArgumentException("crm.mensajeria.max-intentos debe ser positivo");
        }
        this.maxIntentos = maxIntentos;
        this.lector = lector;
        this.bitacora = bitacora;
        this.calificaciones = calificaciones;
        this.reclamos = reclamos;
        this.perfiles = perfiles;
        this.compras = compras;
        this.transaccion = transaccion;
    }

    public void recibir(String contenido) {
        recibir(bitacora.recibido(contenido), contenido);
    }

    /**
     * Reproceso que pide el administrador desde el panel de monitoreo (SCRUM-713): una entrega nueva del mensaje
     * original, enlazada a la fallida, con el mismo tratamiento e idempotencia. No propaga el error, que queda en la
     * bitácora de la entrega nueva.
     *
     * @return el id de la entrega nueva en la bitácora
     */
    public long reprocesar(long fallida, String contenido, String usuario) {
        long id = bitacora.reproceso(fallida, contenido, usuario);
        try {
            recibir(id, contenido, true);
        } catch (RuntimeException ex) {
            log.info("Reproceso {} de la calificación {} sin éxito: {}", id, fallida, ex.getMessage());
        }
        return id;
    }

    private void recibir(long id, String contenido) {
        recibir(id, contenido, false);
    }

    private void recibir(long id, String contenido, boolean reproceso) {
        try {
            procesar(id, contenido);
        } catch (EventoInvalidoException ex) {
            bitacora.marcar(id, Estado.FALLIDO, ex.getMessage());
            bitacora.enviarAMuertos(id);
            log.warn("Calificación {} rechazada a mensajes muertos: {}", id, ex.getMessage());
            throw new AmqpRejectAndDontRequeueException(ex.getMessage(), ex);
        } catch (RuntimeException ex) {
            int intento;
            try {
                bitacora.marcar(id, Estado.FALLIDO, CAUSA_TRANSITORIA + ex.getMessage());
                intento = bitacora.intento(id);
            } catch (RuntimeException sinBitacora) {
                ex.addSuppressed(sinBitacora);
                throw ex;
            }
            if (reproceso || intento >= maxIntentos) {
                // SCRUM-712: agotados los intentos (o en un reproceso, que no tiene reintentos del broker) el
                // mensaje pasa a mensajes muertos con el motivo del último error.
                String motivo = (reproceso ? "Reproceso sin éxito" : "Agotó los " + intento + " intentos")
                        + "; último error: " + ex.getMessage();
                bitacora.marcar(id, Estado.FALLIDO, motivo);
                bitacora.enviarAMuertos(id);
                log.warn("Calificación {} enviada a mensajes muertos: {}", id, motivo);
                throw new AmqpRejectAndDontRequeueException(motivo, ex);
            }
            log.warn("Calificación {} no procesada (intento {} de {}); el broker la reintentará: {}", id, intento,
                    maxIntentos, ex.getMessage());
            throw ex;
        }
    }

    private void procesar(long id, String contenido) {
        EventoCalificacion evento = lector.leer(contenido);
        bitacora.identificar(id, evento.idEvento(), evento.idCompra());
        if (bitacora.yaProcesado(evento.idEvento(), id)) {
            bitacora.marcar(id, Estado.DESCARTADO, "El evento " + evento.idEvento() + " ya fue procesado");
            return;
        }
        if (calificaciones.compraCalificada(evento.idCompra())) {
            bitacora.marcar(id, Estado.DESCARTADO, "La compra " + evento.idCompra() + " ya tiene calificación");
            return;
        }
        long clienteId = perfiles.buscarPorOrigen(evento.idCliente()).orElseThrow(() ->
                new EventoInvalidoException("El cliente " + evento.idCliente() + " no está registrado en el CRM"));
        comprobarCompra(clienteId, evento);
        transaccion.executeWithoutResult(estado -> {
            long calificacion = calificaciones.guardar(clienteId, evento, id);
            if (evento.esBaja()) {
                calificaciones.asociarReclamo(calificacion, reclamos.crear(clienteId, evento));
            }
            bitacora.marcar(id, Estado.PROCESADO, null);
        });
        log.info("Calificación {}/5 de la compra {} registrada para el cliente {}", evento.puntaje(), evento.idCompra(),
                clienteId);
    }

    private void comprobarCompra(long clienteId, EventoCalificacion evento) {
        try {
            List<String> identificadores = perfiles.identificadores(clienteId).orElse(List.of(evento.idCliente()));
            if (compras.buscar(clienteId, identificadores, evento.idCompra()).isEmpty()) {
                throw new EventoInvalidoException("La compra " + evento.idCompra() + " no está registrada para el cliente "
                        + evento.idCliente());
            }
        } catch (ResponseStatusException ex) {
            throw new IllegalStateException(ex.getReason(), ex);
        }
    }
}
