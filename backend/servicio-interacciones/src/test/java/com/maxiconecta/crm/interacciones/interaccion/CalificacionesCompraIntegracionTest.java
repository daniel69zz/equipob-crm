package com.maxiconecta.crm.interacciones.interaccion;

import com.maxiconecta.crm.interacciones.calificacion.IngestaCalificaciones;
import com.maxiconecta.crm.interacciones.compras.Compra;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-650 · Calificaciones post-compra RIO-CRM-07 (SCRUM-643) con PostgreSQL real: un evento válido guarda la
 * calificación con el cliente y la compra (criterio 1), una reentrega no la duplica (criterio 2), una calificación de 1
 * o 2 crea un reclamo pendiente (criterio 3), un evento inválido o de un cliente o compra inexistente queda FALLIDO y
 * se rechaza al respaldo (criterio 4), y la ficha muestra la última calificación con su comentario (criterio 5).
 * Perfil y Comportamiento se reemplazan por un doble: el cliente CLI-5521 es el 42 y su compra V-100234 existe.
 */
class CalificacionesCompraIntegracionTest extends IntegracionInteracciones {

    private static final String COMPRA = "V-100234";
    private static final String RUTA_CALIFICACIONES = "/api/interacciones/clientes/{clienteId}/calificaciones";

    @Autowired
    IngestaCalificaciones ingesta;

    @BeforeEach
    void clienteYCompra() {
        when(perfiles.buscarPorOrigen(anyString())).thenReturn(Optional.empty());
        when(perfiles.buscarPorOrigen(ID_VENTAS)).thenReturn(Optional.of(CLIENTE));
        when(compras.buscar(anyLong(), anyList(), anyString())).thenReturn(Optional.empty());
        when(compras.buscar(eq(CLIENTE), anyList(), eq(COMPRA))).thenReturn(Optional.of(new Compra(
                OffsetDateTime.parse("2026-11-28T10:00:00-04:00"), COMPRA, new BigDecimal("350.50"), "CONFIRMADA",
                List.of())));
    }

    // --- Criterio 1: la calificación queda vinculada al cliente y a la compra ---

    @Test
    void unaCalificacionValidaQuedaConElClienteYLaCompraYLaBitacoraProcesada() {
        ingesta.recibir(evento(UUID.randomUUID(), COMPRA, ID_VENTAS, 5, "Todo perfecto"));

        Map<String, Object> fila = jdbc.queryForMap("SELECT cliente_id, id_compra_origen, puntaje, comentario, "
                + "interaccion_id FROM interacciones.calificacion_compra");
        assertThat(fila).containsEntry("cliente_id", CLIENTE).containsEntry("id_compra_origen", COMPRA)
                .containsEntry("puntaje", 5).containsEntry("comentario", "Todo perfecto")
                .containsEntry("interaccion_id", null);
        assertThat(estados()).containsExactly("PROCESADO");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interacciones.interaccion", Integer.class)).isZero();
    }

    // --- Criterio 2: idempotencia ---

    @Test
    void unaReentregaDelMismoEventoNoDuplicaYQuedaDescartada() {
        UUID id = UUID.randomUUID();
        ingesta.recibir(evento(id, COMPRA, ID_VENTAS, 4, null));
        ingesta.recibir(evento(id, COMPRA, ID_VENTAS, 4, null));

        assertThat(calificaciones()).isEqualTo(1);
        assertThat(estados()).containsExactly("PROCESADO", "DESCARTADO");
        assertThat(causa(2)).isEqualTo("El evento " + id + " ya fue procesado");
    }

    @Test
    void unaSegundaCalificacionDeLaMismaCompraQuedaDescartada() {
        ingesta.recibir(evento(UUID.randomUUID(), COMPRA, ID_VENTAS, 4, null));
        ingesta.recibir(evento(UUID.randomUUID(), COMPRA, ID_VENTAS, 1, "Cambié de opinión"));

        assertThat(calificaciones()).isEqualTo(1);
        assertThat(causa(2)).isEqualTo("La compra V-100234 ya tiene calificación");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interacciones.interaccion", Integer.class)).isZero();
    }

    // --- Criterio 3: una calificación baja crea un reclamo pendiente ---

    @Test
    void unaCalificacionDe1O2CreaUnReclamoAbiertoConLaCompraYQuedaAuditado() {
        ingesta.recibir(evento(UUID.randomUUID(), COMPRA, ID_VENTAS, 2, "Llegó tarde y con la caja dañada"));

        Map<String, Object> reclamo = jdbc.queryForMap("SELECT id, cliente_id, tipo, estado, referencia_compra, "
                + "registrado_por, descripcion FROM interacciones.interaccion");
        assertThat(reclamo).containsEntry("cliente_id", CLIENTE).containsEntry("tipo", "RECLAMO")
                .containsEntry("estado", "ABIERTA").containsEntry("referencia_compra", COMPRA)
                .containsEntry("registrado_por", "sistema.calificaciones");
        assertThat((String) reclamo.get("descripcion")).contains("2 de 5").contains("Llegó tarde y con la caja dañada");
        assertThat(jdbc.queryForObject("SELECT interaccion_id FROM interacciones.calificacion_compra", Long.class))
                .isEqualTo(reclamo.get("id"));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interacciones.interaccion_auditoria WHERE interaccion_id = ? "
                + "AND operacion = 'CREADA'", Integer.class, reclamo.get("id"))).isEqualTo(1);
    }

    @Test
    void unaCalificacionDe3NoCreaReclamo() {
        ingesta.recibir(evento(UUID.randomUUID(), COMPRA, ID_VENTAS, 3, "Regular"));

        assertThat(jdbc.queryForObject("SELECT count(*) FROM interacciones.interaccion", Integer.class)).isZero();
    }

    // --- Criterio 4: eventos que no se pueden aplicar ---

    @Test
    void unPuntajeFueraDeRangoQuedaFallidoYSeRechazaAlRespaldo() {
        assertThatThrownBy(() -> ingesta.recibir(evento(UUID.randomUUID(), COMPRA, ID_VENTAS, 7, null)))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);

        assertThat(estados()).containsExactly("FALLIDO");
        assertThat(causa(1)).isEqualTo("El puntaje debe estar entre 1 y 5 (llegó 7)");
        assertThat(calificaciones()).isZero();
    }

    @Test
    void unMensajeIlegibleQuedaFallidoConElContenidoOriginal() {
        assertThatThrownBy(() -> ingesta.recibir("no es json")).isInstanceOf(AmqpRejectAndDontRequeueException.class);

        assertThat(jdbc.queryForObject("SELECT contenido FROM interacciones.evento_calificacion", String.class))
                .isEqualTo("no es json");
        assertThat(causa(1)).isEqualTo("El mensaje no es un JSON válido");
    }

    @Test
    void unClienteInexistenteQuedaFallido() {
        assertThatThrownBy(() -> ingesta.recibir(evento(UUID.randomUUID(), COMPRA, "CLI-9999", 4, null)))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);

        assertThat(causa(1)).isEqualTo("El cliente CLI-9999 no está registrado en el CRM");
    }

    @Test
    void unaCompraQueNoEsDelClienteQuedaFallida() {
        assertThatThrownBy(() -> ingesta.recibir(evento(UUID.randomUUID(), "V-999999", ID_VENTAS, 4, null)))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);

        assertThat(causa(1)).isEqualTo("La compra V-999999 no está registrada para el cliente " + ID_VENTAS);
    }

    @Test
    void siPerfilNoRespondeQuedaFallidoYSePropagaParaQueElBrokerReintente() {
        when(perfiles.buscarPorOrigen(ID_VENTAS)).thenThrow(new IllegalStateException("Perfil no responde"));

        assertThatThrownBy(() -> ingesta.recibir(evento(UUID.randomUUID(), COMPRA, ID_VENTAS, 4, null)))
                .isInstanceOf(IllegalStateException.class)
                .isNotInstanceOf(AmqpRejectAndDontRequeueException.class);

        assertThat(causa(1)).startsWith("Error transitorio; se reintentará");
        assertThat(calificaciones()).isZero();
    }

    // --- Criterio 5: la ficha muestra la última calificación ---

    @Test
    void laFichaMuestraLasCalificacionesDeLaMasRecienteALaMasAntiguaConSuComentario() throws Exception {
        when(compras.buscar(eq(CLIENTE), anyList(), eq("V-100235"))).thenReturn(Optional.of(new Compra(
                OffsetDateTime.parse("2026-11-29T10:00:00-04:00"), "V-100235", BigDecimal.TEN, "CONFIRMADA", List.of())));
        ingesta.recibir(evento(UUID.randomUUID(), COMPRA, ID_VENTAS, 5, "Muy bien", "2026-11-28T18:00:00-04:00"));
        ingesta.recibir(evento(UUID.randomUUID(), "V-100235", ID_VENTAS, 1, "Pésimo", "2026-11-29T18:00:00-04:00"));

        conIdentidad(get(RUTA_CALIFICACIONES, CLIENTE), AGENTE, "AGENTE_ATENCION", PERMISOS_AGENTE)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].idCompra", contains("V-100235", COMPRA)))
                .andExpect(jsonPath("$[0].puntaje").value(1))
                .andExpect(jsonPath("$[0].comentario").value("Pésimo"))
                .andExpect(jsonPath("$[0].reclamoId").isNumber())
                .andExpect(jsonPath("$[1].reclamoId").isEmpty());
        conIdentidad(get(RUTA_CALIFICACIONES, CLIENTE).param("limite", "1"), AGENTE, "AGENTE_ATENCION", PERMISOS_AGENTE)
                .andExpect(jsonPath("$", hasSize(1)));
    }

    @Test
    void sinPermisoDeConsultarInteraccionesLaFichaResponde403() throws Exception {
        conIdentidad(get(RUTA_CALIFICACIONES, CLIENTE), "gerente", "GERENTE_COMERCIAL", "REPORTES_CONSULTAR")
                .andExpect(status().isForbidden());
    }

    private int calificaciones() {
        return jdbc.queryForObject("SELECT count(*) FROM interacciones.calificacion_compra", Integer.class);
    }

    private List<String> estados() {
        return jdbc.queryForList("SELECT estado FROM interacciones.evento_calificacion ORDER BY id", String.class);
    }

    private String causa(int entrega) {
        return jdbc.queryForObject("SELECT causa FROM interacciones.evento_calificacion WHERE id = ?", String.class,
                (long) entrega);
    }

    private static String evento(UUID id, String compra, String cliente, int puntaje, String comentario) {
        return evento(id, compra, cliente, puntaje, comentario, "2026-11-30T18:04:12-04:00");
    }

    private static String evento(UUID id, String compra, String cliente, int puntaje, String comentario, String fecha) {
        return """
                {
                  "idEvento": "%s",
                  "tipoEvento": "COMPRA_CALIFICADA",
                  "fechaEmision": "%s",
                  "calificacion": {
                    "idCompra": "%s",
                    "idCliente": "%s",
                    "puntaje": %d,
                    "comentario": %s,
                    "fecha": "%s"
                  }
                }
                """.formatted(id, fecha, compra, cliente, puntaje, comentario == null ? "null" : "\"" + comentario + "\"",
                fecha);
    }
}
