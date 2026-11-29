package com.maxiconecta.crm.interacciones.interaccion;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-640 · Tiempo de resolución de la ventana para el KPI K7 (SCRUM-636) con PostgreSQL real: cuentan las
 * consultas y reclamos cerrados dentro de la ventana, con las horas entre su registro y su cierre. Las notas,
 * las abiertas y las cerradas fuera de la ventana no cuentan.
 */
class KpisInteraccionesIntegracionTest extends IntegracionInteracciones {

    private static final String RUTA_KPIS = "/api/interacciones/reportes/kpis";
    private static final String DESDE = "2026-11-01T04:00:00Z";
    private static final String HASTA = "2026-12-01T04:00:00Z";

    @Test
    void sumaLasHorasDeResolucionDeLasConsultasYReclamosCerradosEnLaVentana() throws Exception {
        interaccion("RECLAMO", "CERRADA", "2026-11-10T08:00:00-04:00", "2026-11-11T08:00:00-04:00"); // 24 h
        interaccion("CONSULTA", "CERRADA", "2026-11-12T08:00:00-04:00", "2026-11-12T20:00:00-04:00"); // 12 h
        interaccion("NOTA", "CERRADA", "2026-11-12T08:00:00-04:00", "2026-11-15T08:00:00-04:00");     // nota: no
        interaccion("RECLAMO", "EN_PROCESO", "2026-11-12T08:00:00-04:00", "2026-11-13T08:00:00-04:00"); // abierta
        interaccion("RECLAMO", "CERRADA", "2026-10-01T08:00:00-04:00", "2026-10-20T08:00:00-04:00");  // fuera

        mvc.perform(get(RUTA_KPIS).param("desde", DESDE).param("hasta", HASTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cerradas").value(2))
                .andExpect(jsonPath("$.horasResolucion").value(36.0));
    }

    @Test
    void cuentaLasCalificacionesSatisfechasDeLaVentanaParaElCsat() throws Exception {
        calificacion("V-1", 5, "2026-11-05T10:00:00-04:00");
        calificacion("V-2", 4, "2026-11-10T10:00:00-04:00");
        calificacion("V-3", 2, "2026-11-20T10:00:00-04:00");
        calificacion("V-4", 5, "2026-10-20T10:00:00-04:00");   // fuera de la ventana

        mvc.perform(get(RUTA_KPIS).param("desde", DESDE).param("hasta", HASTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.satisfechas").value(2))
                .andExpect(jsonPath("$.calificaciones").value(3));
    }

    @Test
    void sinInteraccionesCerradasDevuelveCeroYNoUnError() throws Exception {
        mvc.perform(get(RUTA_KPIS).param("desde", DESDE).param("hasta", HASTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cerradas").value(0))
                .andExpect(jsonPath("$.horasResolucion").value(0))
                .andExpect(jsonPath("$.calificaciones").value(0));
    }

    @Test
    void unaVentanaInvertidaResponde400() throws Exception {
        mvc.perform(get(RUTA_KPIS).param("desde", HASTA).param("hasta", DESDE)).andExpect(status().isBadRequest());
    }

    private void interaccion(String tipo, String estado, String registrada, String actualizada) {
        jdbc.update("""
                INSERT INTO interacciones.interaccion
                       (cliente_id, tipo, descripcion, registrado_por, registrado_en, estado, estado_actualizado_por,
                        estado_actualizado_en)
                VALUES (?, ?, 'Prueba de KPIs', ?, ?, ?, ?, ?)
                """, CLIENTE, tipo, AGENTE, OffsetDateTime.parse(registrada), estado, AGENTE,
                OffsetDateTime.parse(actualizada));
    }

    private void calificacion(String idCompra, int puntaje, String fecha) {
        Long evento = jdbc.queryForObject("INSERT INTO interacciones.evento_calificacion (contenido, estado) "
                + "VALUES ('{}', 'PROCESADO') RETURNING id", Long.class);
        jdbc.update("INSERT INTO interacciones.calificacion_compra (id_compra_origen, id_cliente_origen, cliente_id, "
                + "puntaje, calificada_en, id_evento_calificacion) VALUES (?, ?, ?, ?, ?, ?)", idCompra, ID_VENTAS,
                CLIENTE, puntaje, OffsetDateTime.parse(fecha), evento);
    }
}
