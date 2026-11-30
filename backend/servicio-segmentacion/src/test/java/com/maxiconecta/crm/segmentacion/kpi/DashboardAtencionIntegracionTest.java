package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardAtencion.Carga;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardAtencion.Datos;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardAtencion.Resolucion;
import com.maxiconecta.crm.segmentacion.kpi.FuenteDashboardAtencion.Satisfaccion;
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
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-690 · Dashboard de atención (SCRUM-664) con un doble de servicio-interacciones: CSAT (criterio 1) y tiempo
 * promedio de resolución (criterio 2) con su variación, la carga por agente y por tipo del más cargado al menos
 * (criterio 3), los reclamos por calificación baja contados en la resolución (criterio 4), el 403 y la auditoría.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class DashboardAtencionIntegracionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String RUTA = "/api/segmentacion/reportes/dashboard-atencion";
    private static final String PERMISOS_SUPERVISOR = "CLIENTE_CONSULTAR,INTERACCIONES_CONSULTAR,REPORTES_CONSULTAR,DASHBOARD_ATENCION";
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
    private FuenteDashboardAtencion fuente;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        // Periodo: 8 de 10 satisfechas; 4 cerradas en 40 h, una por calificación baja.
        when(fuente.consultar(eq(DESDE), eq(HASTA))).thenReturn(Optional.of(new Datos(new Satisfaccion(8, 10),
                new Resolucion(4, new BigDecimal("40.00"), 1), List.of(
                        new Carga("agente.ana", "CONSULTA", 1, 0), new Carga("agente.ana", "RECLAMO", 1, 1),
                        new Carga("agente.luis", "CONSULTA", 1, 0), new Carga(null, "CONSULTA", 5, 0)))));
        // Anterior: 6 de 10; 2 cerradas en 30 h.
        when(fuente.consultar(eq(DESDE.minusDays(30)), eq(DESDE))).thenReturn(Optional.of(new Datos(
                new Satisfaccion(6, 10), new Resolucion(2, new BigDecimal("30.00"), 0), List.of())));
    }

    @Test
    void lasTarjetasTraenElCsatYElTiempoDeResolucionConSuVariacion() throws Exception {
        dashboard().andExpect(status().isOk())
                .andExpect(jsonPath("$.tarjetas[*].codigo", contains("K6", "K7", "ABIERTAS")))
                // Criterio 1: CSAT 80 % frente a 60 %.
                .andExpect(jsonPath("$.tarjetas[0].valor").value(80.00))
                .andExpect(jsonPath("$.tarjetas[0].variacion").value(20.00))
                .andExpect(jsonPath("$.tarjetas[0].tendencia").value("MEJORA"))
                // Criterio 2: 10 h frente a 15 h; bajar es mejorar.
                .andExpect(jsonPath("$.tarjetas[1].valor").value(10.00))
                .andExpect(jsonPath("$.tarjetas[1].anterior").value(15.00))
                .andExpect(jsonPath("$.tarjetas[1].tendencia").value("MEJORA"))
                .andExpect(jsonPath("$.tarjetas[2].valor").value(9))
                .andExpect(jsonPath("$.tarjetas[2].variacion").value(nullValue()))
                // Criterio 4.
                .andExpect(jsonPath("$.reclamosPorCalificacion").value(1));
    }

    @Test
    void laCargaVaPorAgenteYPorTipoDelMasCargadoAlMenosYSinAsignarAlFinal() throws Exception {
        dashboard().andExpect(jsonPath("$.carga[*].agente", contains("agente.ana", "agente.luis", "Sin asignar")))
                .andExpect(jsonPath("$.carga[0].total").value(3))
                .andExpect(jsonPath("$.carga[0].porTipo[*].tipo", contains("CONSULTA", "RECLAMO")))
                .andExpect(jsonPath("$.carga[0].porTipo[1].enProceso").value(1))
                .andExpect(jsonPath("$.carga[2].asignado").value(false))
                .andExpect(jsonPath("$.carga[2].total").value(5));
    }

    @Test
    void sinCalificacionesNiCerradasLasTarjetasQuedanSinDatos() throws Exception {
        when(fuente.consultar(eq(DESDE), eq(HASTA))).thenReturn(Optional.of(new Datos(new Satisfaccion(0, 0),
                new Resolucion(0, BigDecimal.ZERO, 0), List.of())));

        dashboard().andExpect(jsonPath("$.tarjetas[0].valor").value(nullValue()))
                .andExpect(jsonPath("$.tarjetas[0].motivo").value("SIN_DATOS"))
                .andExpect(jsonPath("$.tarjetas[1].motivo").value("SIN_DATOS"))
                .andExpect(jsonPath("$.tarjetas[2].valor").value(0));
    }

    @Test
    void siInteraccionesNoRespondeLosIndicadoresNoEstanDisponibles() throws Exception {
        when(fuente.consultar(any(), any())).thenReturn(Optional.empty());

        dashboard().andExpect(jsonPath("$.disponible").value(false))
                .andExpect(jsonPath("$.tarjetas[0].motivo").value("NO_DISPONIBLE"))
                .andExpect(jsonPath("$.tarjetas[2].motivo").value("NO_DISPONIBLE"));
    }

    @Test
    void sinElPermisoDeReportesResponde403YCadaConsultaQuedaAuditada() throws Exception {
        mvc.perform(get(RUTA).param("fecha", DIA.toString()).header("X-Usuario", "ana")
                        .header("X-Usuario-Rol", "AGENTE_ATENCION").header("X-Usuario-Permisos", "INTERACCIONES_CONSULTAR"))
                .andExpect(status().isForbidden());
        long antes = auditados();
        dashboard().andExpect(status().isOk());
        assertThat(auditados()).isEqualTo(antes + 1);
    }

    private long auditados() {
        return jdbc.queryForObject("SELECT count(*) FROM auditoria.evento WHERE operacion = "
                + "'DASHBOARD_ATENCION_CONSULTADO' AND usuario = 'sofia'", Long.class);
    }

    private ResultActions dashboard() throws Exception {
        return mvc.perform(get(RUTA).param("fecha", DIA.toString()).header("X-Usuario", "sofia")
                .header("X-Usuario-Rol", "SUPERVISOR_ATENCION").header("X-Usuario-Permisos", PERMISOS_SUPERVISOR));
    }
}
