package com.maxiconecta.crm.interacciones.interaccion;

import com.maxiconecta.crm.interacciones.calificacion.IngestaCalificaciones;
import com.maxiconecta.crm.interacciones.compras.Compra;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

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
 * SCRUM-690 · Datos del dashboard de atención (SCRUM-664) con PostgreSQL real: CSAT de las calificaciones RIO-CRM-07
 * de la ventana (criterio 1), horas de resolución de consultas y reclamos cerrados (criterio 2), carga abierta por
 * agente y por tipo (criterio 3) y el reclamo de una calificación baja contado en la resolución (criterio 4).
 */
class DashboardAtencionIntegracionTest extends IntegracionInteracciones {

    private static final String RUTA = "/api/interacciones/reportes/dashboard-atencion";
    private static final String DESDE = "2026-11-01T04:00:00Z";
    private static final String HASTA = "2026-12-01T04:00:00Z";

    @Autowired
    IngestaCalificaciones ingesta;

    @BeforeEach
    void clienteYCompras() {
        when(perfiles.buscarPorOrigen(anyString())).thenReturn(Optional.empty());
        when(perfiles.buscarPorOrigen(ID_VENTAS)).thenReturn(Optional.of(CLIENTE));
        when(compras.buscar(anyLong(), anyList(), anyString())).thenAnswer(i -> Optional.of(new Compra(
                OffsetDateTime.parse("2026-11-10T10:00:00-04:00"), i.getArgument(2), BigDecimal.TEN, "CONFIRMADA",
                List.of())));
    }

    @Test
    void filtraCsatResolucionYCargaPorElMismoGrupoYPeriodo() throws Exception {
        calificar("F-1", 5, "2026-11-10T10:00:00-04:00");
        long id = registrar("CONSULTA");
        jdbc.update("UPDATE interacciones.interaccion SET registrado_en='2026-11-11T12:00:00Z' WHERE id=?", id);
        String cuerpo = "{\"clientes\":[" + CLIENTE + "]}";
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(RUTA)
                .param("desde", DESDE).param("hasta", HASTA).contentType("application/json").content(cuerpo))
                .andExpect(status().isOk()).andExpect(jsonPath("$.satisfaccion.calificaciones").value(1))
                .andExpect(jsonPath("$.carga", hasSize(1)));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(RUTA)
                .param("desde", DESDE).param("hasta", HASTA).contentType("application/json").content("{\"clientes\":[]}"))
                .andExpect(jsonPath("$.satisfaccion.calificaciones").value(0)).andExpect(jsonPath("$.carga", hasSize(0)));
    }

    @Test
    void calculaElCsatLaResolucionYLaCargaPorAgente() throws Exception {
        // Criterio 1: 3 calificaciones en la ventana, 2 de 4 o 5. La de 2 crea un reclamo.
        calificar("V-1", 5, "2026-11-10T10:00:00-04:00");
        calificar("V-2", 4, "2026-11-11T10:00:00-04:00");
        calificar("V-3", 2, "2026-11-12T10:00:00-04:00");
        calificar("V-4", 1, "2026-10-12T10:00:00-04:00");   // fuera de la ventana
        long reclamoPorCalificacion = jdbc.queryForObject("SELECT interaccion_id FROM interacciones.calificacion_compra "
                + "WHERE id_compra_origen = 'V-3'", Long.class);
        long reclamoViejo = jdbc.queryForObject("SELECT interaccion_id FROM interacciones.calificacion_compra "
                + "WHERE id_compra_origen = 'V-4'", Long.class);

        // Criterio 2 y 4: cerradas en la ventana, 10 h y 20 h; la de la calificación baja también cuenta.
        long consulta = registrar("CONSULTA");
        cerrar(consulta, "2026-11-15T08:00:00-04:00", "2026-11-15T18:00:00-04:00");
        cerrar(reclamoPorCalificacion, "2026-11-12T10:00:00-04:00", "2026-11-13T06:00:00-04:00");
        cerrar(reclamoViejo, "2026-10-12T10:00:00-04:00", "2026-10-13T10:00:00-04:00");   // fuera
        // Una nota cerrada no cuenta.
        cerrar(registrar("NOTA"), "2026-11-15T08:00:00-04:00", "2026-11-16T08:00:00-04:00");

        // Criterio 3: carga abierta.
        asignar(registrar("RECLAMO"), "agente.ana", "ABIERTA");
        asignar(registrar("RECLAMO"), "agente.ana", "EN_PROCESO");
        asignar(registrar("CONSULTA"), "agente.ana", "ABIERTA");
        asignar(registrar("CONSULTA"), "agente.luis", "ABIERTA");
        registrar("CONSULTA");   // sin asignar

        mvc.perform(get(RUTA).param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.satisfaccion.satisfechas").value(2))
                .andExpect(jsonPath("$.satisfaccion.calificaciones").value(3))
                .andExpect(jsonPath("$.resolucion.cerradas").value(2))
                .andExpect(jsonPath("$.resolucion.horas").value(30.0))
                .andExpect(jsonPath("$.resolucion.porCalificacion").value(1))
                .andExpect(jsonPath("$.carga", hasSize(4)))
                .andExpect(jsonPath("$.carga[0].responsable").value("agente.ana"))
                .andExpect(jsonPath("$.carga[0].tipo").value("CONSULTA"))
                .andExpect(jsonPath("$.carga[1].tipo").value("RECLAMO"))
                .andExpect(jsonPath("$.carga[1].abiertas").value(1))
                .andExpect(jsonPath("$.carga[1].enProceso").value(1))
                .andExpect(jsonPath("$.carga[3].responsable").isEmpty());
    }

    // --- SCRUM-736: clientes que forman el numerador de K6 y K7 (SCRUM-714) ---

    @Test
    void losClientesDeK6SonLosQueCalificaronCon4O5YLosDeK7LosQueTienenCasosCerrados() throws Exception {
        calificar("V-1", 5, "2026-11-10T10:00:00-04:00");
        calificar("V-2", 4, "2026-11-11T10:00:00-04:00");
        calificar("V-3", 2, "2026-11-12T10:00:00-04:00");   // insatisfecha: no cuenta en K6
        long consulta = registrar("CONSULTA");
        cerrar(consulta, "2026-11-15T08:00:00-04:00", "2026-11-15T18:00:00-04:00");

        String ruta = "/api/interacciones/reportes/kpis/{codigo}/clientes";
        mvc.perform(get(ruta, "K6").param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].clienteId").value(CLIENTE))
                .andExpect(jsonPath("$[0].valor").value(2));
        mvc.perform(get(ruta, "K7").param("desde", DESDE).param("hasta", HASTA))
                .andExpect(jsonPath("$[0].clienteId").value(CLIENTE))
                .andExpect(jsonPath("$[0].valor").value(10.0));
        mvc.perform(get(ruta, "K3").param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isNotFound());
    }

    @Test
    void sinActividadTodoQuedaEnCeroYUnaVentanaInvertidaResponde400() throws Exception {
        mvc.perform(get(RUTA).param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.satisfaccion.calificaciones").value(0))
                .andExpect(jsonPath("$.resolucion.cerradas").value(0))
                .andExpect(jsonPath("$.carga", hasSize(0)));
        mvc.perform(get(RUTA).param("desde", HASTA).param("hasta", DESDE)).andExpect(status().isBadRequest());
    }

    private void calificar(String compra, int puntaje, String fecha) {
        when(compras.buscar(eq(CLIENTE), anyList(), eq(compra))).thenReturn(Optional.of(new Compra(
                OffsetDateTime.parse(fecha), compra, BigDecimal.TEN, "CONFIRMADA", List.of())));
        ingesta.recibir("""
                {
                  "idEvento": "%s",
                  "tipoEvento": "COMPRA_CALIFICADA",
                  "fechaEmision": "%s",
                  "calificacion": { "idCompra": "%s", "idCliente": "%s", "puntaje": %d, "comentario": null,
                                    "fecha": "%s" }
                }
                """.formatted(UUID.randomUUID(), fecha, compra, ID_VENTAS, puntaje, fecha));
    }

    private long registrar(String tipo) throws Exception {
        return respuesta(registrar(AGENTE, "AGENTE_ATENCION", PERMISOS_AGENTE, cuerpo("tipo", tipo,
                "descripcion", "Interacción de prueba del dashboard."))
                .andExpect(status().isCreated())).get("id").asLong();
    }

    private void cerrar(long id, String registrada, String cerrada) {
        jdbc.update("UPDATE interacciones.interaccion SET registrado_en = ?::timestamptz, estado = 'CERRADA', "
                + "estado_actualizado_por = 'agente.ana', estado_actualizado_en = ?::timestamptz WHERE id = ?",
                registrada, cerrada, id);
    }

    private void asignar(long id, String agente, String estado) {
        jdbc.update("UPDATE interacciones.interaccion SET responsable = ?, responsable_asignado_por = 'admin', "
                + "responsable_asignado_en = now(), estado = ?, estado_actualizado_por = 'agente.ana', "
                + "estado_actualizado_en = now() WHERE id = ?", agente, estado, id);
    }
}
