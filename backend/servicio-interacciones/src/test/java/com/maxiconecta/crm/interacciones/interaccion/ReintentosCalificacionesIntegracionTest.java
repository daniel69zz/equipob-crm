package com.maxiconecta.crm.interacciones.interaccion;

import com.fasterxml.jackson.databind.JsonNode;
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
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-727 · Reintentos y mensajes muertos de RIO-CRM-07 (SCRUM-712) con PostgreSQL real, entregando a la ingesta
 * los eventos del simulador como lo haría el broker: cada entrega es un intento (criterio 1), la quinta que falla
 * pasa a mensajes muertos con el motivo (criterio 2), y el reproceso del administrador no duplica (criterio 3) y
 * queda en la bitácora con quién lo pidió y el resultado (criterio 4).
 */
class ReintentosCalificacionesIntegracionTest extends IntegracionInteracciones {

    private static final String RUTA = "/api/interacciones/eventos/calificaciones";
    private static final String COMPRA = "V-100234";
    private static final String ADMIN = "admin.crm";

    @Autowired
    IngestaCalificaciones ingesta;

    @BeforeEach
    void clienteYCompra() {
        perfilDisponible();
        when(compras.buscar(anyLong(), anyList(), anyString())).thenReturn(Optional.empty());
        when(compras.buscar(eq(CLIENTE), anyList(), eq(COMPRA))).thenReturn(Optional.of(new Compra(
                OffsetDateTime.parse("2026-11-28T10:00:00-04:00"), COMPRA, BigDecimal.TEN, "CONFIRMADA", List.of())));
    }

    // --- Criterios 1 y 2: hasta 5 intentos y después a mensajes muertos con el motivo ---

    @Test
    void losPrimerosCuatroFallosSeReintentanYElQuintoPasaAMensajesMuertos() {
        String evento = evento(UUID.randomUUID(), 4);
        perfilCaido();
        for (int intento = 1; intento <= 4; intento++) {
            assertThatThrownBy(() -> ingesta.recibir(evento)).isInstanceOf(IllegalStateException.class)
                    .isNotInstanceOf(AmqpRejectAndDontRequeueException.class);
        }
        assertThatThrownBy(() -> ingesta.recibir(evento)).isInstanceOf(AmqpRejectAndDontRequeueException.class)
                .hasMessage("Agotó los 5 intentos; último error: Perfil no responde");

        List<Map<String, Object>> entregas = jdbc.queryForList("SELECT estado, causa, muerto_en IS NOT NULL AS muerto "
                + "FROM interacciones.evento_calificacion ORDER BY id");
        assertThat(entregas).hasSize(5).allSatisfy(e -> assertThat(e).containsEntry("estado", "FALLIDO"));
        assertThat(entregas.subList(0, 4)).allSatisfy(e -> assertThat(e).containsEntry("muerto", false));
        assertThat(entregas.get(4)).containsEntry("muerto", true)
                .containsEntry("causa", "Agotó los 5 intentos; último error: Perfil no responde");
    }

    @Test
    void unaEntregaQueSeRecuperaAntesDelQuintoIntentoQuedaProcesada() {
        String evento = evento(UUID.randomUUID(), 4);
        perfilCaido();
        for (int intento = 1; intento <= 3; intento++) {
            assertThatThrownBy(() -> ingesta.recibir(evento)).isInstanceOf(IllegalStateException.class);
        }
        perfilDisponible();
        ingesta.recibir(evento);

        assertThat(calificaciones()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interacciones.evento_calificacion "
                + "WHERE muerto_en IS NOT NULL", Integer.class)).isZero();
    }

    @Test
    void losIntentosSeCuentanPorEvento() {
        perfilCaido();
        for (int intento = 1; intento <= 4; intento++) {
            String otro = evento(UUID.randomUUID(), 4);
            assertThatThrownBy(() -> ingesta.recibir(otro)).isInstanceOf(IllegalStateException.class)
                    .isNotInstanceOf(AmqpRejectAndDontRequeueException.class);
        }
        String quinto = evento(UUID.randomUUID(), 4);
        assertThatThrownBy(() -> ingesta.recibir(quinto)).isNotInstanceOf(AmqpRejectAndDontRequeueException.class);
    }

    @Test
    void unEventoInvalidoPasaAMensajesMuertosSinReintentos() {
        assertThatThrownBy(() -> ingesta.recibir(evento(UUID.randomUUID(), 9)))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);

        assertThat(jdbc.queryForObject("SELECT muerto_en IS NOT NULL FROM interacciones.evento_calificacion",
                Boolean.class)).isTrue();
    }

    // --- Criterios 3 y 4: reproceso desde mensajes muertos ---

    @Test
    void reprocesarUnMensajeMuertoLoProcesaUnaVezYRegistraQuienYElResultado() throws Exception {
        String evento = evento(UUID.randomUUID(), 2);
        alMensajeMuerto(evento);
        perfilDisponible();

        JsonNode nueva = respuesta(reprocesar(5).andExpect(status().isOk()));
        assertThat(nueva.at("/entrega/estado").asText()).isEqualTo("PROCESADO");
        assertThat(nueva.at("/entrega/reprocesadoPor").asText()).isEqualTo(ADMIN);
        assertThat(nueva.at("/entrega/reprocesoDe").asLong()).isEqualTo(5);
        assertThat(calificaciones()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interacciones.interaccion", Integer.class)).isEqualTo(1);

        // El broker entrega de nuevo el mismo evento: la idempotencia lo descarta.
        ingesta.recibir(evento);
        assertThat(calificaciones()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT estado FROM interacciones.evento_calificacion ORDER BY id DESC LIMIT 1",
                String.class)).isEqualTo("DESCARTADO");
    }

    @Test
    void unReprocesoQueFallaVuelveDirectoAMensajesMuertosConSuResultado() throws Exception {
        alMensajeMuerto(evento(UUID.randomUUID(), 4));

        reprocesar(5).andExpect(status().isOk())
                .andExpect(jsonPath("$.entrega.estado").value("FALLIDO"))
                .andExpect(jsonPath("$.entrega.situacion").value("MENSAJE_MUERTO"))
                .andExpect(jsonPath("$.entrega.causa").value("Reproceso sin éxito; último error: Perfil no responde"))
                .andExpect(jsonPath("$.entrega.reprocesadoPor").value(ADMIN));
        assertThat(calificaciones()).isZero();
    }

    @Test
    void trasUnReprocesoLosIntentosDelBrokerEmpiezanDeNuevo() throws Exception {
        String evento = evento(UUID.randomUUID(), 4);
        alMensajeMuerto(evento);
        reprocesar(5).andExpect(status().isOk());

        assertThatThrownBy(() -> ingesta.recibir(evento)).isInstanceOf(IllegalStateException.class)
                .isNotInstanceOf(AmqpRejectAndDontRequeueException.class);
    }

    // --- Apoyo ---

    /** Cinco entregas fallidas del mismo evento: la última queda en mensajes muertos (id 5). */
    private void alMensajeMuerto(String evento) {
        perfilCaido();
        for (int intento = 1; intento <= 5; intento++) {
            assertThatThrownBy(() -> ingesta.recibir(evento)).isInstanceOf(RuntimeException.class);
        }
    }

    private org.springframework.test.web.servlet.ResultActions reprocesar(long id) throws Exception {
        return conIdentidad(post(RUTA + "/{id}/reprocesar", id), ADMIN, "ADMINISTRADOR_CRM",
                PERMISOS_ADMIN + ",EVENTOS_REPROCESAR");
    }

    private void perfilCaido() {
        doThrow(new IllegalStateException("Perfil no responde")).when(perfiles).buscarPorOrigen(anyString());
    }

    private void perfilDisponible() {
        doReturn(Optional.empty()).when(perfiles).buscarPorOrigen(anyString());
        doReturn(Optional.of(CLIENTE)).when(perfiles).buscarPorOrigen(ID_VENTAS);
    }

    private int calificaciones() {
        return jdbc.queryForObject("SELECT count(*) FROM interacciones.calificacion_compra", Integer.class);
    }

    private static String evento(UUID id, int puntaje) {
        return """
                {
                  "idEvento": "%s",
                  "tipoEvento": "COMPRA_CALIFICADA",
                  "fechaEmision": "2026-11-28T18:04:12-04:00",
                  "calificacion": {
                    "idCompra": "%s",
                    "idCliente": "%s",
                    "puntaje": %d,
                    "comentario": "Llegó tarde",
                    "fecha": "2026-11-28T18:04:12-04:00"
                  }
                }
                """.formatted(id, COMPRA, ID_VENTAS, puntaje);
    }
}
