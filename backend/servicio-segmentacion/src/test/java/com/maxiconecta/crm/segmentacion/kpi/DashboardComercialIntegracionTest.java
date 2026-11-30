package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardComercial.Acumulado;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardComercial.ClienteValor;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardComercial.Datos;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardComercial.VentaCategoria;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardComercial.Ventana;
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

import java.math.BigDecimal;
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
 * SCRUM-678 · Dashboard comercial (SCRUM-662) con un doble de servicio-comportamiento: ticket promedio, valor por
 * cliente y frecuencia con su variación frente al periodo anterior (criterio 1), las categorías tal como llegan de
 * mayor a menor (criterio 2), «sin datos» en un periodo sin compras (criterio 4), el 403 sin el permiso de reportes y
 * la auditoría.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class DashboardComercialIntegracionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String RUTA = "/api/segmentacion/reportes/dashboard-comercial";
    private static final String PERMISOS_ANALISTA = "CLIENTE_CONSULTAR,SEGMENTOS_CONSULTAR,REPORTES_CONSULTAR,DASHBOARD_COMERCIAL";
    private static final LocalDate DIA = LocalDate.of(2026, 11, 28);
    private static final OffsetDateTime HASTA = OffsetDateTime.parse("2026-11-29T00:00:00-04:00");
    private static final OffsetDateTime DESDE = HASTA.minusDays(30);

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
    private FuenteDashboardComercial fuente;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        // Periodo: 4 compras por 1000 Bs de 2 clientes; acumulado 1500 Bs de 3 clientes.
        when(fuente.consultar(eq(DESDE), eq(HASTA))).thenReturn(Optional.of(new Datos(
                new Ventana(4, new BigDecimal("1000.00"), 2), new Acumulado(new BigDecimal("1500.00"), 3),
                List.of(new VentaCategoria("Electrónica", 1, new BigDecimal("600.00"), false),
                        new VentaCategoria("Hogar", 3, new BigDecimal("400.00"), false)),
                List.of(new ClienteValor(101, 3, new BigDecimal("700.00")),
                        new ClienteValor(102, 1, new BigDecimal("300.00"))), 1)));
        // Anterior: 2 compras por 400 Bs de 2 clientes; acumulado 500 Bs de 2 clientes.
        when(fuente.consultar(eq(DESDE.minusDays(30)), eq(DESDE))).thenReturn(Optional.of(new Datos(
                new Ventana(2, new BigDecimal("400.00"), 2), new Acumulado(new BigDecimal("500.00"), 2),
                List.of(), List.of(), 0)));
    }

    // --- Criterio 1: tarjetas con su variación ---

    @Test
    void lasTarjetasTraenTicketValorPorClienteYFrecuenciaConSuVariacion() throws Exception {
        dashboard().andExpect(status().isOk())
                .andExpect(jsonPath("$.disponible").value(true))
                .andExpect(jsonPath("$.tarjetas[*].codigo", contains("K3", "K4", "FRECUENCIA")))
                // Ticket: 1000/4 = 250 frente a 400/2 = 200.
                .andExpect(jsonPath("$.tarjetas[0].valor").value(250.00))
                .andExpect(jsonPath("$.tarjetas[0].anterior").value(200.00))
                .andExpect(jsonPath("$.tarjetas[0].variacionPorcentual").value(25.00))
                .andExpect(jsonPath("$.tarjetas[0].tendencia").value("MEJORA"))
                // Valor por cliente: 1500/3 = 500 frente a 500/2 = 250.
                .andExpect(jsonPath("$.tarjetas[1].valor").value(500.00))
                .andExpect(jsonPath("$.tarjetas[1].anterior").value(250.00))
                // Frecuencia: 4/2 = 2 frente a 2/2 = 1.
                .andExpect(jsonPath("$.tarjetas[2].valor").value(2.00))
                .andExpect(jsonPath("$.tarjetas[2].variacion").value(1.00))
                .andExpect(jsonPath("$.comprasAnuladas").value(1));
    }

    // --- Criterio 2: ventas por categoría y clientes de mayor valor ---

    @Test
    void lasCategoriasYLosClientesDeMayorValorVanDeMayorAMenor() throws Exception {
        dashboard().andExpect(jsonPath("$.categorias[*].categoria", contains("Electrónica", "Hogar")))
                .andExpect(jsonPath("$.clientesTop[*].clienteId", contains(101, 102)));
    }

    // --- Criterio 4: sin compras, «sin datos» y no ceros ---

    @Test
    void unPeriodoSinComprasMuestraSinDatosEnLugarDeCeros() throws Exception {
        when(fuente.consultar(eq(DESDE), eq(HASTA))).thenReturn(Optional.of(new Datos(
                new Ventana(0, BigDecimal.ZERO, 0), new Acumulado(BigDecimal.ZERO, 0), List.of(), List.of(), 0)));

        dashboard().andExpect(status().isOk())
                .andExpect(jsonPath("$.tarjetas[0].valor").value(nullValue()))
                .andExpect(jsonPath("$.tarjetas[0].motivo").value("SIN_DATOS"))
                .andExpect(jsonPath("$.tarjetas[0].variacion").value(nullValue()))
                .andExpect(jsonPath("$.tarjetas[2].motivo").value("SIN_DATOS"))
                .andExpect(jsonPath("$.categorias", hasSize(0)));
    }

    @Test
    void siComportamientoNoRespondeLosIndicadoresNoEstanDisponibles() throws Exception {
        when(fuente.consultar(any(), any())).thenReturn(Optional.empty());

        dashboard().andExpect(status().isOk())
                .andExpect(jsonPath("$.disponible").value(false))
                .andExpect(jsonPath("$.tarjetas[0].motivo").value("NO_DISPONIBLE"));
    }

    // --- Permisos y auditoría ---

    @Test
    void sinElPermisoDeReportesResponde403() throws Exception {
        mvc.perform(get(RUTA).param("fecha", DIA.toString()).header("X-Usuario", "ana")
                        .header("X-Usuario-Rol", "AGENTE_ATENCION").header("X-Usuario-Permisos", "CLIENTE_CONSULTAR"))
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
                + "'DASHBOARD_COMERCIAL_CONSULTADO' AND usuario = 'marta'", Long.class);
    }

    private ResultActions dashboard() throws Exception {
        return mvc.perform(get(RUTA).param("fecha", DIA.toString()).header("X-Usuario", "marta")
                .header("X-Usuario-Rol", "ANALISTA_COMERCIAL").header("X-Usuario-Permisos", PERMISOS_ANALISTA));
    }
}
