package com.maxiconecta.crm.fidelizacion.reporte;

import com.maxiconecta.crm.fidelizacion.puntos.SaldoPuntos;
import com.maxiconecta.crm.fidelizacion.puntos.SaldoPuntosRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.OffsetDateTime;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-684 · Movimientos de puntos por mes y tipo y clientes por nivel (SCRUM-680) con PostgreSQL real: emitidos,
 * redimidos, revertidos y caducados de la ventana y de cada mes en la zona del CRM (criterios 1 y 2), los ajustes
 * manuales aparte (criterio 4) y los clientes de cada nivel (criterio 3).
 */
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=false")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class DashboardFidelizacionIntegracionTest {

    private static final String RUTA = "/api/fidelizacion/reportes/dashboard-fidelizacion";
    private static final String DESDE = "2026-10-01T04:00:00Z";
    private static final String HASTA = "2026-12-01T04:00:00Z";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private SaldoPuntosRepository saldos;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void limpiar() {
        jdbc.execute("TRUNCATE fidelizacion.movimiento_puntos, fidelizacion.evento_movimiento, "
                + "fidelizacion.saldo_puntos CASCADE");
    }

    @Test
    void filtraMovimientosMesesYNivelesPorClientesYPeriodo() throws Exception {
        acumulacion("F-1", 100, "2026-11-05T10:00:00-04:00");
        acumulacion("F-2", 900, "2026-11-06T10:00:00-04:00");
        jdbc.update("UPDATE fidelizacion.movimiento_puntos SET cliente_id=102 WHERE id_transaccion='F-2'");
        saldos.save(new SaldoPuntos(101L, 100, "BRONCE", OffsetDateTime.now()));
        saldos.save(new SaldoPuntos(102L, 900, "ORO", OffsetDateTime.now()));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(RUTA)
                .param("desde", DESDE).param("hasta", HASTA).contentType("application/json").content("{\"clientes\":[101]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.totales.emitidos").value(100))
                .andExpect(jsonPath("$.meses[0].movimientos.emitidos").value(100))
                .andExpect(jsonPath("$.niveles[*].nivel", contains("BRONCE")));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(RUTA)
                .param("desde", DESDE).param("hasta", HASTA).contentType("application/json").content("{\"clientes\":[]}"))
                .andExpect(jsonPath("$.totales.emitidos").value(0)).andExpect(jsonPath("$.niveles", hasSize(0)));
    }

    @Test
    void sumaCadaTipoDeMovimientoEnLaVentanaYPorMes() throws Exception {
        acumulacion("T-1", 200, "2026-10-10T10:00:00-04:00");
        acumulacion("T-2", 100, "2026-11-05T10:00:00-04:00");
        redencion("T-3", 50, "2026-11-20T10:00:00-04:00");
        reversa("T-4", "T-1", 20, "2026-11-21T10:00:00-04:00");
        caducidad(30, "2026-11-25T10:00:00-04:00");
        // El 31 de octubre a las 22:00 en La Paz es 1 de noviembre en UTC: cuenta en octubre.
        redencion("T-5", 10, "2026-10-31T22:00:00-04:00");
        acumulacion("T-6", 999, "2026-12-02T10:00:00-04:00");   // fuera de la ventana

        consultar().andExpect(status().isOk())
                .andExpect(jsonPath("$.totales.emitidos").value(300))
                .andExpect(jsonPath("$.totales.redimidos").value(60))
                .andExpect(jsonPath("$.totales.revertidos").value(20))
                .andExpect(jsonPath("$.totales.caducados").value(30))
                .andExpect(jsonPath("$.meses[*].mes", contains("2026-10", "2026-11")))
                .andExpect(jsonPath("$.meses[0].movimientos.emitidos").value(200))
                .andExpect(jsonPath("$.meses[0].movimientos.redimidos").value(10))
                .andExpect(jsonPath("$.meses[1].movimientos.emitidos").value(100))
                .andExpect(jsonPath("$.meses[1].movimientos.redimidos").value(50))
                .andExpect(jsonPath("$.meses[1].movimientos.revertidos").value(20))
                .andExpect(jsonPath("$.meses[1].movimientos.caducados").value(30));
    }

    @Test
    void losAjustesManualesVanAparteYNoSonEmisionNiRedencion() throws Exception {
        acumulacion("T-1", 100, "2026-11-05T10:00:00-04:00");
        ajuste("AJ-1", 80, "2026-11-06T10:00:00-04:00");
        ajuste("AJ-2", -30, "2026-11-07T10:00:00-04:00");

        consultar().andExpect(status().isOk())
                .andExpect(jsonPath("$.totales.emitidos").value(100))
                .andExpect(jsonPath("$.totales.redimidos").value(0))
                .andExpect(jsonPath("$.totales.ajustes.cantidad").value(2))
                .andExpect(jsonPath("$.totales.ajustes.sumados").value(80))
                .andExpect(jsonPath("$.totales.ajustes.restados").value(30))
                .andExpect(jsonPath("$.meses[0].movimientos.ajustes.sumados").value(80));
    }

    @Test
    void cuentaLosClientesDeCadaNivelDelMasBajoAlMasAlto() throws Exception {
        OffsetDateTime ahora = OffsetDateTime.now();
        saldos.save(new SaldoPuntos(101L, 900, "ORO", ahora));
        saldos.save(new SaldoPuntos(102L, 100, "BRONCE", ahora));
        saldos.save(new SaldoPuntos(103L, 120, "BRONCE", ahora));
        saldos.save(new SaldoPuntos(104L, 400, "PLATA", ahora));
        saldos.save(new SaldoPuntos(105L, 5, null, ahora));

        consultar().andExpect(status().isOk())
                .andExpect(jsonPath("$.niveles[*].nivel", contains("BRONCE", "PLATA", "ORO", null)))
                .andExpect(jsonPath("$.niveles[*].clientes", contains(2, 1, 1, 1)));
    }

    @Test
    void sinMovimientosDevuelveCerosYNingunMes() throws Exception {
        consultar().andExpect(status().isOk())
                .andExpect(jsonPath("$.totales.emitidos").value(0))
                .andExpect(jsonPath("$.totales.ajustes.cantidad").value(0))
                .andExpect(jsonPath("$.meses", hasSize(0)))
                .andExpect(jsonPath("$.niveles", hasSize(0)));
    }

    @Test
    void unaVentanaInvertidaOUnaZonaInvalidaResponden400() throws Exception {
        mvc.perform(get(RUTA).param("desde", HASTA).param("hasta", DESDE)).andExpect(status().isBadRequest());
        mvc.perform(get(RUTA).param("desde", DESDE).param("hasta", HASTA).param("zona", "Marte/Olympus"))
                .andExpect(status().isBadRequest());
    }

    private ResultActions consultar() throws Exception {
        return mvc.perform(get(RUTA).param("desde", DESDE).param("hasta", HASTA).param("zona", "America/La_Paz"));
    }

    private void acumulacion(String id, long puntos, String fecha) {
        jdbc.update("""
                INSERT INTO fidelizacion.movimiento_puntos
                       (id_transaccion, tipo_movimiento, cliente_id, id_cliente_origen, valor_consumido, puntos,
                        bolivianos_por_punto, monto_minimo, version_regla, saldo_resultante, fecha_transaccion,
                        id_evento_movimiento)
                VALUES (?, 'ACUMULACION', 101, 'CLI-1', ?, ?, 10, 0, 1, 0, ?, ?)
                """, id, puntos * 10, puntos, OffsetDateTime.parse(fecha), evento(id, "ACUMULACION"));
    }

    private void redencion(String id, long puntos, String fecha) {
        jdbc.update("""
                INSERT INTO fidelizacion.movimiento_puntos
                       (id_transaccion, tipo_movimiento, cliente_id, id_cliente_origen, puntos, saldo_resultante,
                        fecha_transaccion, id_evento_movimiento)
                VALUES (?, 'REDENCION', 101, 'CLI-1', ?, 0, ?, ?)
                """, id, puntos, OffsetDateTime.parse(fecha), evento(id, "REDENCION"));
    }

    private void reversa(String id, String revertida, long puntos, String fecha) {
        jdbc.update("""
                INSERT INTO fidelizacion.movimiento_puntos
                       (id_transaccion, tipo_movimiento, cliente_id, id_cliente_origen, valor_consumido, puntos,
                        saldo_resultante, fecha_transaccion, id_evento_movimiento, id_transaccion_revertida,
                        tipo_movimiento_revertido)
                VALUES (?, 'REVERSA', 101, 'CLI-1', ?, ?, 0, ?, ?, ?, 'ACUMULACION')
                """, id, puntos * 10, puntos, OffsetDateTime.parse(fecha), evento(id, "REVERSA"), revertida);
    }

    private void caducidad(long puntos, String fecha) {
        jdbc.update("""
                INSERT INTO fidelizacion.movimiento_puntos
                       (id_transaccion, tipo_movimiento, cliente_id, puntos, saldo_resultante, fecha_transaccion)
                VALUES ('CAD-' || ?, 'CADUCIDAD', 101, ?, 0, ?)
                """, fecha, puntos, OffsetDateTime.parse(fecha));
    }

    private void ajuste(String id, long variacion, String fecha) {
        jdbc.update("""
                INSERT INTO fidelizacion.movimiento_puntos
                       (id_transaccion, tipo_movimiento, cliente_id, puntos, variacion_ajuste, saldo_resultante,
                        fecha_transaccion)
                VALUES (?, 'AJUSTE', 101, ?, ?, 0, ?)
                """, id, Math.abs(variacion), variacion, OffsetDateTime.parse(fecha));
    }

    private Long evento(String id, String tipo) {
        return jdbc.queryForObject("""
                INSERT INTO fidelizacion.evento_movimiento (contenido, id_transaccion, tipo_movimiento, estado)
                VALUES ('{}', ?, ?, 'PROCESADO') RETURNING id
                """, Long.class, id, tipo);
    }
}
