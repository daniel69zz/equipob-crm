package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardFidelizacion.Ajustes;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardFidelizacion.ConteoNivel;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardFidelizacion.Datos;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardFidelizacion.Mes;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardFidelizacion.Movimientos;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-684 · Dashboard de fidelización (SCRUM-663) con un doble de servicio-fidelizacion: la tasa de redención del
 * periodo con su variación (criterio 1), los puntos de cada uno de los últimos 6 meses por tipo (criterio 2), los
 * clientes en BRONCE, PLATA y ORO (criterio 3), los ajustes aparte sin alterar la tasa (criterio 4), el 403 sin el
 * permiso de reportes y la auditoría.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class DashboardFidelizacionIntegracionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String RUTA = "/api/segmentacion/reportes/dashboard-fidelizacion";
    private static final String PERMISOS_GERENTE = "CLIENTE_CONSULTAR,SEGMENTOS_CONSULTAR,REPORTES_CONSULTAR,DASHBOARD_FIDELIZACION";
    private static final LocalDate DIA = LocalDate.of(2026, 11, 28);
    private static final OffsetDateTime HASTA = OffsetDateTime.parse("2026-11-29T00:00:00-04:00");
    private static final OffsetDateTime DESDE = HASTA.minusDays(30);
    private static final OffsetDateTime DESDE_MESES = OffsetDateTime.parse("2026-06-01T00:00:00-04:00");

    @DynamicPropertySource
    static void base(DynamicPropertyRegistry registro) {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("seguridad").locations("filesystem:../api-gateway/src/main/resources/db/migration").load()
                .migrate();
        registro.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registro.add("spring.datasource.username", POSTGRES::getUsername);
        registro.add("spring.datasource.password", POSTGRES::getPassword);
        registro.add("spring.rabbitmq.listener.simple.auto-startup", () -> "false");
    }

    @MockBean
    private FuenteDashboardFidelizacion fuente;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        // Periodo: 1000 emitidos y 250 redimidos, con dos ajustes manuales de +500 y -100 que no cuentan.
        when(fuente.consultar(eq(DESDE), eq(HASTA))).thenReturn(Optional.of(new Datos(
                new Movimientos(1000, 250, 40, 60, new Ajustes(2, 500, 100)), List.of(),
                List.of(new ConteoNivel("ORO", 3), new ConteoNivel("BRONCE", 10), new ConteoNivel(null, 2)))));
        // Anterior: 800 emitidos y 160 redimidos.
        when(fuente.consultar(eq(DESDE.minusDays(30)), eq(DESDE))).thenReturn(Optional.of(new Datos(
                new Movimientos(800, 160, 0, 90, new Ajustes(0, 0, 0)), List.of(), List.of())));
        // Últimos 6 meses: solo septiembre y noviembre tuvieron movimientos.
        when(fuente.consultar(eq(DESDE_MESES), eq(HASTA))).thenReturn(Optional.of(new Datos(
                new Movimientos(1500, 300, 40, 60, new Ajustes(2, 500, 100)), List.of(
                new Mes("2026-09", new Movimientos(500, 50, 0, 0, new Ajustes(0, 0, 0))),
                new Mes("2026-11", new Movimientos(1000, 250, 40, 60, new Ajustes(2, 500, 100)))), List.of())));
    }

    // --- Criterio 1: la tasa de redención del periodo ---

    @Test
    void laTasaDeRedencionEsLosRedimidosEntreLosEmitidosConSuVariacion() throws Exception {
        dashboard().andExpect(status().isOk())
                .andExpect(jsonPath("$.disponible").value(true))
                .andExpect(jsonPath("$.tarjetas[*].codigo", contains("K5", "EMITIDOS", "REDIMIDOS", "CADUCADOS")))
                // 250 / 1000 = 25 % frente a 160 / 800 = 20 %.
                .andExpect(jsonPath("$.tarjetas[0].valor").value(25.00))
                .andExpect(jsonPath("$.tarjetas[0].anterior").value(20.00))
                .andExpect(jsonPath("$.tarjetas[0].variacion").value(5.00))
                .andExpect(jsonPath("$.tarjetas[0].tendencia").value("MEJORA"))
                .andExpect(jsonPath("$.tarjetas[1].valor").value(1000))
                .andExpect(jsonPath("$.tarjetas[2].valor").value(250))
                // Menos puntos caducados es mejor: 60 frente a 90.
                .andExpect(jsonPath("$.tarjetas[3].valor").value(60))
                .andExpect(jsonPath("$.tarjetas[3].tendencia").value("MEJORA"));
    }

    // --- Criterio 2: puntos por mes y tipo ---

    @Test
    void cadaUnoDeLosUltimosSeisMesesTraeSusPuntosPorTipoYLosMesesSinMovimientosEnCero() throws Exception {
        dashboard().andExpect(jsonPath("$.meses[*].mes",
                        contains("2026-06", "2026-07", "2026-08", "2026-09", "2026-10", "2026-11")))
                .andExpect(jsonPath("$.meses[0].emitidos").value(0))
                .andExpect(jsonPath("$.meses[3].emitidos").value(500))
                .andExpect(jsonPath("$.meses[5].emitidos").value(1000))
                .andExpect(jsonPath("$.meses[5].redimidos").value(250))
                .andExpect(jsonPath("$.meses[5].revertidos").value(40))
                .andExpect(jsonPath("$.meses[5].caducados").value(60))
                .andExpect(jsonPath("$.meses[5].ajustesNetos").value(400));
    }

    // --- Criterio 3: clientes por nivel ---

    @Test
    void losNivelesSonSiempreBroncePlataYOroConLosSinNivelAlFinal() throws Exception {
        dashboard().andExpect(jsonPath("$.niveles[*].nivel", contains("BRONCE", "PLATA", "ORO", null)))
                .andExpect(jsonPath("$.niveles[*].clientes", contains(10, 0, 3, 2)))
                .andExpect(jsonPath("$.clientesConPuntos").value(15));
    }

    // --- Criterio 4: un ajuste manual se muestra aparte y no altera la tasa ---

    @Test
    void losAjustesManualesSeMuestranAparteYNoAlteranLaTasa() throws Exception {
        dashboard().andExpect(jsonPath("$.ajustes.cantidad").value(2))
                .andExpect(jsonPath("$.ajustes.sumados").value(500))
                .andExpect(jsonPath("$.ajustes.restados").value(100))
                // Con los +500 del ajuste como emitidos la tasa sería 250 / 1500; sigue en 25 %.
                .andExpect(jsonPath("$.tarjetas[0].valor").value(25.00))
                .andExpect(jsonPath("$.tarjetas[1].valor").value(1000));
    }

    @Test
    void sinPuntosEmitidosLaTasaQuedaSinDatosEnLugarDeCero() throws Exception {
        when(fuente.consultar(eq(DESDE), eq(HASTA))).thenReturn(Optional.of(new Datos(
                new Movimientos(0, 0, 0, 0, new Ajustes(1, 50, 0)), List.of(), List.of())));

        dashboard().andExpect(status().isOk())
                .andExpect(jsonPath("$.tarjetas[0].valor").value(nullValue()))
                .andExpect(jsonPath("$.tarjetas[0].motivo").value("SIN_DATOS"))
                .andExpect(jsonPath("$.niveles[*].clientes", contains(0, 0, 0)));
    }

    @Test
    void siFidelizacionNoRespondeLosIndicadoresNoEstanDisponibles() throws Exception {
        when(fuente.consultar(any(), any())).thenReturn(Optional.empty());

        dashboard().andExpect(status().isOk())
                .andExpect(jsonPath("$.disponible").value(false))
                .andExpect(jsonPath("$.tarjetas[0].motivo").value("NO_DISPONIBLE"))
                .andExpect(jsonPath("$.meses", hasSize(0)))
                .andExpect(jsonPath("$.niveles", hasSize(0)));
    }

    // --- Permisos y auditoría ---

    @Test
    void sinElPermisoDeReportesResponde403() throws Exception {
        mvc.perform(get(RUTA).param("fecha", DIA.toString()).header("X-Usuario", "ana")
                        .header("X-Usuario-Rol", "AGENTE_ATENCION").header("X-Usuario-Permisos", "PUNTOS_CONSULTAR"))
                .andExpect(status().isForbidden());
    }

    @Test
    void cadaConsultaQuedaAuditada() throws Exception {
        long antes = auditados();
        dashboard().andExpect(status().isOk());
        assertThat(auditados()).isEqualTo(antes + 1);
    }

    private long auditados() {
        return jdbc.queryForObject("SELECT count(*) FROM auditoria.evento WHERE operacion = "
                + "'DASHBOARD_FIDELIZACION_CONSULTADO' AND usuario = 'luis'", Long.class);
    }

    private ResultActions dashboard() throws Exception {
        return mvc.perform(get(RUTA).param("fecha", DIA.toString()).header("X-Usuario", "luis")
                .header("X-Usuario-Rol", "GERENTE_COMERCIAL").header("X-Usuario-Permisos", PERMISOS_GERENTE));
    }
}
