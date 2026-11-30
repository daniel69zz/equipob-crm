package com.maxiconecta.crm.segmentacion.kpi;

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
 * SCRUM-672 · Dashboard de clientes (SCRUM-661) con PostgreSQL real y fotografías de KPIs de prueba: tarjetas de
 * activos, nuevos, retención y riesgo con su variación frente al periodo anterior (criterio 1), la retención de los
 * últimos 6 meses (criterio 2) y el 403 sin el permiso de reportes (criterio 4). servicio-comportamiento se reemplaza
 * por un doble.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class DashboardClientesIntegracionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String RUTA = "/api/segmentacion/reportes/dashboard-clientes";
    private static final String PERMISOS_GERENTE = "CLIENTE_CONSULTAR,SEGMENTOS_CONSULTAR,PUNTOS_CONSULTAR,REPORTES_CONSULTAR,DASHBOARD_CLIENTES";
    private static final LocalDate DIA = LocalDate.of(2026, 11, 28);
    // Ventana de 30 días que cierra el 28/11 en La Paz (UTC-4) y la anterior.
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
    private FuentesKpis fuentes;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        jdbc.execute("TRUNCATE segmentacion.kpi_fotografia");
        when(fuentes.clientes(eq(DESDE), eq(HASTA))).thenReturn(Optional.of(new FuentesKpis.Clientes(120, 15, 90)));
        when(fuentes.clientes(eq(DESDE.minusDays(30)), eq(DESDE)))
                .thenReturn(Optional.of(new FuentesKpis.Clientes(100, 20, 90)));
    }

    // --- Criterio 1: tarjetas con su variación frente al periodo anterior ---

    @Test
    void lasCuatroTarjetasTraenSuValorElAnteriorYLaVariacion() throws Exception {
        foto("2026-10-29", "K1", "60.00", "60", "100");   // último día del periodo anterior
        foto("2026-11-27", "K1", "64.00", "64", "100");
        foto("2026-11-28", "K1", null, null, "0");        // sin valor: se usa el 27
        foto("2026-10-25", "K2", "10.00", "10", "100");
        foto("2026-11-28", "K2", "8.00", "8", "100");

        dashboard().andExpect(status().isOk())
                .andExpect(jsonPath("$.periodo.desde").value("2026-10-30"))
                .andExpect(jsonPath("$.periodoAnterior.hasta").value("2026-10-29"))
                .andExpect(jsonPath("$.tarjetas[*].codigo", contains("ACTIVOS", "NUEVOS", "K1", "K2")))
                // Activos: 100 → 120, sube y mejora.
                .andExpect(jsonPath("$.tarjetas[0].valor").value(120))
                .andExpect(jsonPath("$.tarjetas[0].anterior").value(100))
                .andExpect(jsonPath("$.tarjetas[0].variacionPorcentual").value(20.00))
                .andExpect(jsonPath("$.tarjetas[0].tendencia").value("MEJORA"))
                // Nuevos: 20 → 15, empeora.
                .andExpect(jsonPath("$.tarjetas[1].variacion").value(-5))
                .andExpect(jsonPath("$.tarjetas[1].tendencia").value("EMPEORA"))
                // Retención: 60 → 64 (último día con valor).
                .andExpect(jsonPath("$.tarjetas[2].valor").value(64.00))
                .andExpect(jsonPath("$.tarjetas[2].variacion").value(4.00))
                .andExpect(jsonPath("$.tarjetas[2].tendencia").value("MEJORA"))
                // Riesgo: 10 → 8 baja, y bajar es mejorar; cuenta los 8 clientes en riesgo alto.
                .andExpect(jsonPath("$.tarjetas[3].variacion").value(-2.00))
                .andExpect(jsonPath("$.tarjetas[3].tendencia").value("MEJORA"))
                .andExpect(jsonPath("$.tarjetas[3].cantidad").value(8));
    }

    @Test
    void sinPeriodoAnteriorNoHayVariacionYSinComportamientoLosClientesNoEstanDisponibles() throws Exception {
        foto("2026-11-28", "K1", "64.00", "64", "100");
        when(fuentes.clientes(any(), any())).thenReturn(Optional.empty());

        dashboard().andExpect(status().isOk())
                .andExpect(jsonPath("$.tarjetas[0].valor").value(nullValue()))
                .andExpect(jsonPath("$.tarjetas[0].motivo").value("NO_DISPONIBLE"))
                .andExpect(jsonPath("$.tarjetas[2].valor").value(64.00))
                .andExpect(jsonPath("$.tarjetas[2].variacion").value(nullValue()))
                .andExpect(jsonPath("$.tarjetas[3].valor").value(nullValue()))
                .andExpect(jsonPath("$.tarjetas[3].motivo").value("SIN_DATOS"));
    }

    // --- Criterio 2: retención de los últimos 6 meses ---

    @Test
    void laTendenciaTraeLaRetencionDeLosUltimosSeisMesesConElUltimoValorDeCadaMes() throws Exception {
        foto("2026-05-31", "K1", "40.00", "40", "100");   // fuera de los 6 meses
        foto("2026-06-15", "K1", "50.00", "50", "100");
        foto("2026-06-30", "K1", "52.00", "52", "100");
        foto("2026-08-31", "K1", "55.00", "55", "100");
        foto("2026-11-27", "K1", "64.00", "64", "100");

        dashboard().andExpect(jsonPath("$.retencionMensual", hasSize(6)))
                .andExpect(jsonPath("$.retencionMensual[*].mes",
                        contains("2026-06", "2026-07", "2026-08", "2026-09", "2026-10", "2026-11")))
                .andExpect(jsonPath("$.retencionMensual[0].valor").value(52.00))
                .andExpect(jsonPath("$.retencionMensual[1].valor").value(nullValue()))
                .andExpect(jsonPath("$.retencionMensual[2].valor").value(55.00))
                .andExpect(jsonPath("$.retencionMensual[5].valor").value(64.00));
    }

    // --- Criterio 4: permisos y auditoría ---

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
                + "'DASHBOARD_CLIENTES_CONSULTADO' AND usuario = 'luis'", Long.class);
    }

    private ResultActions dashboard() throws Exception {
        return mvc.perform(get(RUTA).param("fecha", DIA.toString()).header("X-Usuario", "luis")
                .header("X-Usuario-Rol", "GERENTE_COMERCIAL").header("X-Usuario-Permisos", PERMISOS_GERENTE));
    }

    private void foto(String fecha, String codigo, String valor, String numerador, String denominador) {
        LocalDate dia = LocalDate.parse(fecha);
        OffsetDateTime hasta = dia.plusDays(1).atStartOfDay(java.time.ZoneId.of("America/La_Paz")).toOffsetDateTime();
        jdbc.update("""
                INSERT INTO segmentacion.kpi_fotografia (fecha, codigo, valor, numerador, denominador, sin_datos, motivo,
                    ventana_desde, ventana_hasta)
                VALUES (?, ?, ?::numeric, ?::numeric, ?::numeric, ?, ?, ?, ?)
                """, dia, codigo, valor, numerador, denominador, valor == null, valor == null ? "SIN_DATOS" : null,
                hasta.minusDays(30), hasta);
    }
}
