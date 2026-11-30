package com.maxiconecta.crm.fidelizacion.reporte;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.OffsetDateTime;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-640 · Puntos emitidos y redimidos de una ventana para la tasa de redención (K5, SCRUM-636) con
 * PostgreSQL real: solo cuentan acumulaciones y redenciones con fecha de transacción dentro de la ventana.
 */
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=false")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class KpisFidelizacionIntegracionTest {

    private static final String RUTA = "/api/fidelizacion/reportes/kpis";
    private static final String DESDE = "2026-11-01T04:00:00Z";
    private static final String HASTA = "2026-12-01T04:00:00Z";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void limpiar() {
        jdbc.execute("TRUNCATE fidelizacion.movimiento_puntos, fidelizacion.evento_movimiento CASCADE");
    }

    @Test
    void sumaLosPuntosEmitidosYRedimidosDeLaVentana() throws Exception {
        movimiento("T-1", "ACUMULACION", 100, "2026-11-05T10:00:00-04:00");
        movimiento("T-2", "ACUMULACION", 60, "2026-11-20T10:00:00-04:00");
        movimiento("T-3", "REDENCION", 40, "2026-11-22T10:00:00-04:00");
        movimiento("T-4", "ACUMULACION", 500, "2026-10-20T10:00:00-04:00");   // antes de la ventana
        movimiento("T-5", "REDENCION", 90, "2026-12-02T10:00:00-04:00");      // después de la ventana

        mvc.perform(get(RUTA).param("desde", DESDE).param("hasta", HASTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.puntosEmitidos").value(160))
                .andExpect(jsonPath("$.puntosRedimidos").value(40));
    }

    @Test
    void sinMovimientosDevuelveCeroYNoUnError() throws Exception {
        mvc.perform(get(RUTA).param("desde", DESDE).param("hasta", HASTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.puntosEmitidos").value(0))
                .andExpect(jsonPath("$.puntosRedimidos").value(0));
    }

    @Test
    void unaVentanaInvertidaResponde400() throws Exception {
        mvc.perform(get(RUTA).param("desde", HASTA).param("hasta", DESDE)).andExpect(status().isBadRequest());
    }

    // --- SCRUM-736: clientes que forman el numerador de K5 (SCRUM-714) ---

    @Test
    void losClientesDeK5SonLosQueRedimieronEnLaVentanaDelQueMasAlQueMenos() throws Exception {
        movimiento("T-1", "REDENCION", 40, "2026-11-05T10:00:00-04:00", 101);
        movimiento("T-2", "REDENCION", 30, "2026-11-06T10:00:00-04:00", 101);
        movimiento("T-3", "REDENCION", 90, "2026-11-07T10:00:00-04:00", 102);
        movimiento("T-4", "ACUMULACION", 500, "2026-11-08T10:00:00-04:00", 103);   // acumular no cuenta
        movimiento("T-5", "REDENCION", 60, "2026-12-02T10:00:00-04:00", 104);      // fuera de la ventana

        mvc.perform(get(RUTA + "/K5/clientes").param("desde", DESDE).param("hasta", HASTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[*].clienteId", org.hamcrest.Matchers.contains(102, 101)))
                .andExpect(jsonPath("$[1].valor").value(70));
        mvc.perform(get(RUTA + "/K1/clientes").param("desde", DESDE).param("hasta", HASTA))
                .andExpect(status().isNotFound());
    }

    private void movimiento(String idTransaccion, String tipo, long puntos, String fecha) {
        movimiento(idTransaccion, tipo, puntos, fecha, 101);
    }

    private void movimiento(String idTransaccion, String tipo, long puntos, String fecha, long cliente) {
        Long evento = jdbc.queryForObject("""
                INSERT INTO fidelizacion.evento_movimiento (contenido, id_transaccion, tipo_movimiento, estado)
                VALUES ('{}', ?, ?, 'PROCESADO') RETURNING id
                """, Long.class, idTransaccion, tipo);
        boolean acumulacion = "ACUMULACION".equals(tipo);
        jdbc.update("""
                INSERT INTO fidelizacion.movimiento_puntos
                       (id_transaccion, tipo_movimiento, cliente_id, id_cliente_origen, valor_consumido, puntos,
                        bolivianos_por_punto, monto_minimo, version_regla, saldo_resultante, fecha_transaccion,
                        id_evento_movimiento)
                VALUES (?, ?, ?, 'CLI-1', ?, ?, ?, ?, ?, 0, ?, ?)
                """, idTransaccion, tipo, cliente, acumulacion ? puntos * 10 : null, puntos, acumulacion ? 10 : null,
                acumulacion ? 0 : null, acumulacion ? 1L : null, OffsetDateTime.parse(fecha), evento);
    }
}
