package com.maxiconecta.crm.interacciones.interaccion;

import com.fasterxml.jackson.databind.JsonNode;
import com.maxiconecta.crm.interacciones.calificacion.IngestaCalificaciones;
import com.maxiconecta.crm.interacciones.compras.Compra;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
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
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-731 · Monitoreo de la integración RIO-CRM-07 (SCRUM-713) con PostgreSQL real y eventos de prueba entregados
 * a la ingesta: el resumen del día por estado (criterio 1), la advertencia tras 24 horas sin eventos (criterio 2) y
 * el detalle y el reproceso de una entrega fallida sin duplicar la calificación (criterio 3).
 */
class MonitoreoCalificacionesIntegracionTest extends IntegracionInteracciones {

    private static final String RUTA = "/api/interacciones/eventos/calificaciones";
    private static final String COMPRA = "V-100234";
    private static final String DIA = "2026-11-28";
    private static final String ADMIN = "admin.crm";
    private static final String PERMISOS_EVENTOS = PERMISOS_ADMIN + ",EVENTOS_REPROCESAR";

    @Autowired
    IngestaCalificaciones ingesta;

    @BeforeEach
    void clienteYCompra() {
        perfilDisponible();
        when(compras.buscar(anyLong(), anyList(), anyString())).thenReturn(Optional.empty());
        for (String compra : List.of(COMPRA, "V-100235", "V-100236")) {
            when(compras.buscar(eq(CLIENTE), anyList(), eq(compra))).thenReturn(Optional.of(new Compra(
                    OffsetDateTime.parse("2026-11-28T10:00:00-04:00"), compra, BigDecimal.TEN, "CONFIRMADA",
                    List.of())));
        }
    }

    // --- Criterio 1: recibidos, procesados, fallidos y mensajes muertos del día ---

    @Test
    void elResumenDelDiaCuentaLasEntregasPorEstado() throws Exception {
        UUID repetido = UUID.randomUUID();
        ingesta.recibir(evento(repetido, COMPRA, 5));
        ingesta.recibir(evento(repetido, COMPRA, 5));
        ingesta.recibir(evento(UUID.randomUUID(), "V-100235", 4));
        rechazado(evento(UUID.randomUUID(), COMPRA, 9));
        perfilCaido();
        rechazado(evento(UUID.randomUUID(), "V-100236", 3));
        alDia(DIA + "T12:00:00-04:00");
        perfilDisponible();
        // Una entrega de otro día no cuenta.
        ingesta.recibir(evento(UUID.randomUUID(), "V-100236", 3));

        conPermiso(get(RUTA + "/resumen").param("dia", DIA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.dia").value(DIA))
                .andExpect(jsonPath("$.conteos.recibidos").value(5))
                .andExpect(jsonPath("$.conteos.procesados").value(2))
                .andExpect(jsonPath("$.conteos.descartados").value(1))
                .andExpect(jsonPath("$.conteos.fallidos").value(1))
                .andExpect(jsonPath("$.conteos.mensajesMuertos").value(1))
                .andExpect(jsonPath("$.sinEventosRecientes").value(false));
    }

    @Test
    void unFallidoTransitorioQueLuegoSeProcesaYaNoCuentaComoFallido() throws Exception {
        UUID id = UUID.randomUUID();
        perfilCaido();
        rechazado(evento(id, COMPRA, 4));
        perfilDisponible();
        ingesta.recibir(evento(id, COMPRA, 4));
        alDia(DIA + "T09:00:00-04:00");

        conPermiso(get(RUTA + "/resumen").param("dia", DIA))
                .andExpect(jsonPath("$.conteos.recibidos").value(2))
                .andExpect(jsonPath("$.conteos.fallidos").value(0));
        conPermiso(get(RUTA + "/fallidos").param("dia", DIA)).andExpect(jsonPath("$", hasSize(0)));
    }

    // --- Criterio 2: advertencia tras 24 horas sin eventos RIO-CRM-07 ---

    @Test
    void advierteSiNuncaLlegoUnEvento() throws Exception {
        conPermiso(get(RUTA + "/resumen")).andExpect(status().isOk())
                .andExpect(jsonPath("$.sinEventosRecientes").value(true))
                .andExpect(jsonPath("$.ultimoRecibido").isEmpty())
                .andExpect(jsonPath("$.horasSinEventos").value(24));
    }

    @Test
    void advierteSiElUltimoEventoTieneMasDe24Horas() throws Exception {
        ingesta.recibir(evento(UUID.randomUUID(), COMPRA, 5));
        jdbc.update("UPDATE interacciones.evento_calificacion SET recibido_en = now() - interval '25 hours'");
        conPermiso(get(RUTA + "/resumen")).andExpect(jsonPath("$.sinEventosRecientes").value(true))
                .andExpect(jsonPath("$.ultimoRecibido").isNotEmpty());

        jdbc.update("UPDATE interacciones.evento_calificacion SET recibido_en = now() - interval '23 hours'");
        conPermiso(get(RUTA + "/resumen")).andExpect(jsonPath("$.sinEventosRecientes").value(false));
    }

    // --- Criterio 3: motivo del error y reproceso ---

    @Test
    void elDetalleDeUnaEntregaFallidaMuestraElMotivoYElMensajeOriginal() throws Exception {
        String original = evento(UUID.randomUUID(), COMPRA, 9);
        rechazado(original);
        alDia(DIA + "T08:00:00-04:00");

        conPermiso(get(RUTA + "/fallidos").param("dia", DIA)).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].situacion").value("MENSAJE_MUERTO"))
                .andExpect(jsonPath("$[0].causa").value("El puntaje debe estar entre 1 y 5 (llegó 9)"));
        conPermiso(get(RUTA + "/1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.entrega.estado").value("FALLIDO"))
                .andExpect(jsonPath("$.entrega.pendiente").value(true))
                .andExpect(jsonPath("$.contenido").value(original));
        conPermiso(get(RUTA + "/99")).andExpect(status().isNotFound());
    }

    @Test
    void reprocesarUnaEntregaFallidaGuardaLaCalificacionUnaSolaVezYRegistraQuienLoPidio() throws Exception {
        perfilCaido();
        rechazado(evento(UUID.randomUUID(), COMPRA, 2));
        perfilDisponible();

        JsonNode nueva = respuesta(conPermiso(post(RUTA + "/1/reprocesar")).andExpect(status().isOk()));
        assertThat(nueva.at("/entrega/estado").asText()).isEqualTo("PROCESADO");
        assertThat(nueva.at("/entrega/reprocesoDe").asLong()).isEqualTo(1);
        assertThat(nueva.at("/entrega/reprocesadoPor").asText()).isEqualTo(ADMIN);
        assertThat(calificaciones()).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM interacciones.interaccion", Integer.class)).isEqualTo(1);

        // La entrega original ya está resuelta: no se reprocesa dos veces.
        conPermiso(post(RUTA + "/1/reprocesar")).andExpect(status().isConflict());
        conPermiso(get(RUTA + "/1")).andExpect(jsonPath("$.entrega.situacion").value("RESUELTO"));
    }

    @Test
    void reprocesarUnaCalificacionYaGuardadaNoLaDuplica() throws Exception {
        UUID id = UUID.randomUUID();
        perfilCaido();
        rechazado(evento(id, COMPRA, 5));
        perfilDisponible();
        // El reproceso llega después de que el broker la entregó de nuevo con otro idEvento.
        ingesta.recibir(evento(UUID.randomUUID(), COMPRA, 5));

        conPermiso(post(RUTA + "/1/reprocesar")).andExpect(status().isOk())
                .andExpect(jsonPath("$.entrega.estado").value("DESCARTADO"));
        assertThat(calificaciones()).isEqualTo(1);
    }

    @Test
    void unReprocesoQueVuelveAFallarQuedaComoLaNuevaEntregaPendiente() throws Exception {
        rechazado(evento(UUID.randomUUID(), COMPRA, 9));
        alDia(DIA + "T08:00:00-04:00");

        conPermiso(post(RUTA + "/1/reprocesar")).andExpect(status().isOk())
                .andExpect(jsonPath("$.entrega.estado").value("FALLIDO"))
                .andExpect(jsonPath("$.entrega.pendiente").value(true));
        alDia(DIA + "T08:00:00-04:00");
        conPermiso(get(RUTA + "/fallidos").param("dia", DIA)).andExpect(jsonPath("$[*].id", contains(2)));
        conPermiso(get(RUTA + "/resumen").param("dia", DIA)).andExpect(jsonPath("$.conteos.mensajesMuertos").value(1));
    }

    @Test
    void noSeReprocesaUnaEntregaProcesada() throws Exception {
        ingesta.recibir(evento(UUID.randomUUID(), COMPRA, 5));

        conPermiso(post(RUTA + "/1/reprocesar")).andExpect(status().isConflict());
    }

    // --- Acceso ---

    @Test
    void sinElPermisoDeEventosResponde403YSinIdentidad401() throws Exception {
        conIdentidad(get(RUTA + "/resumen"), AGENTE, "AGENTE_ATENCION", PERMISOS_AGENTE).andExpect(status().isForbidden());
        conIdentidad(post(RUTA + "/1/reprocesar"), AGENTE, "AGENTE_ATENCION", PERMISOS_AGENTE)
                .andExpect(status().isForbidden());
        mvc.perform(get(RUTA + "/resumen")).andExpect(status().isUnauthorized());
        conPermiso(get(RUTA + "/fallidos").param("limite", "0")).andExpect(status().isBadRequest());
    }

    // --- Apoyo ---

    private ResultActions conPermiso(MockHttpServletRequestBuilder solicitud) throws Exception {
        return conIdentidad(solicitud, ADMIN, "ADMINISTRADOR_CRM", PERMISOS_EVENTOS);
    }

    private void perfilCaido() {
        doThrow(new IllegalStateException("Perfil no responde")).when(perfiles).buscarPorOrigen(anyString());
    }

    private void perfilDisponible() {
        doReturn(Optional.empty()).when(perfiles).buscarPorOrigen(anyString());
        doReturn(Optional.of(CLIENTE)).when(perfiles).buscarPorOrigen(ID_VENTAS);
    }

    private void rechazado(String contenido) {
        assertThatThrownBy(() -> ingesta.recibir(contenido)).isInstanceOf(RuntimeException.class);
    }

    /** Lleva todas las entregas hasta ahora a esa hora, para contarlas en un día fijo. */
    private void alDia(String instante) {
        jdbc.update("UPDATE interacciones.evento_calificacion SET recibido_en = ?::timestamptz", instante);
    }

    private int calificaciones() {
        return jdbc.queryForObject("SELECT count(*) FROM interacciones.calificacion_compra", Integer.class);
    }

    private static String evento(UUID id, String compra, int puntaje) {
        return """
                {
                  "idEvento": "%s",
                  "tipoEvento": "COMPRA_CALIFICADA",
                  "fechaEmision": "2026-11-28T18:04:12-04:00",
                  "calificacion": {
                    "idCompra": "%s",
                    "idCliente": "%s",
                    "puntaje": %d,
                    "comentario": null,
                    "fecha": "2026-11-28T18:04:12-04:00"
                  }
                }
                """.formatted(id, compra, ID_VENTAS, puntaje);
    }
}
