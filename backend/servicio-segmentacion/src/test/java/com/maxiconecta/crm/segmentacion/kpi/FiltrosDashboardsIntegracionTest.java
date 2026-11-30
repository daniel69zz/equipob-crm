package com.maxiconecta.crm.segmentacion.kpi;

import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.web.client.RestClient;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class FiltrosDashboardsIntegracionTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    @DynamicPropertySource static void base(DynamicPropertyRegistry r) {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("seguridad").locations("filesystem:../api-gateway/src/main/resources/db/migration").load().migrate();
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl); r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword); r.add("spring.rabbitmq.listener.simple.auto-startup", () -> "false");
    }
    @MockBean FuentesKpis clientes;
    @MockBean FuenteDashboardComercial comercial;
    @MockBean FuenteDashboardFidelizacion fidelizacion;
    @MockBean FuenteDashboardAtencion atencion;
    @MockBean(name = "comportamiento", answer = org.mockito.Answers.RETURNS_DEEP_STUBS) RestClient pdf;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    private static final String PERMISOS = "REPORTES_CONSULTAR,REPORTES_EXPORTAR,DASHBOARD_CLIENTES,DASHBOARD_COMERCIAL,"
            + "DASHBOARD_FIDELIZACION,DASHBOARD_ATENCION";
    private static final String DESDE = "2026-11-01", HASTA = "2026-11-10";

    @BeforeEach void preparar() {
        jdbc.execute("TRUNCATE segmentacion.segmento_cliente");
        jdbc.update("INSERT INTO segmentacion.segmento_cliente(cliente_id,segmento) VALUES (101,'VIP'),(102,'Otro')");
        when(clientes.clientes(any(), any(), any())).thenReturn(Optional.of(new FuentesKpis.Clientes(1, 1, 90)));
        var fraccion = new FuentesKpis.Fraccion(BigDecimal.ONE, BigDecimal.valueOf(2));
        when(clientes.comportamiento(any(), any(), any())).thenReturn(Optional.of(new FuentesKpis.Comportamiento(fraccion, fraccion, fraccion, fraccion)));
        when(comercial.consultar(any(), any(), any())).thenReturn(Optional.of(new FuenteDashboardComercial.Datos(
                new FuenteDashboardComercial.Ventana(2, BigDecimal.valueOf(100), 1),
                new FuenteDashboardComercial.Acumulado(BigDecimal.valueOf(300), 1),
                List.of(new FuenteDashboardComercial.VentaCategoria("Hogar", 2, BigDecimal.valueOf(100), false)), List.of(), 0)));
        var ajustes = new FuenteDashboardFidelizacion.Ajustes(0, 0, 0);
        var movimientos = new FuenteDashboardFidelizacion.Movimientos(100, 50, 0, 0, ajustes);
        when(fidelizacion.consultar(any(), any(), any())).thenReturn(Optional.of(new FuenteDashboardFidelizacion.Datos(
                movimientos, List.of(new FuenteDashboardFidelizacion.Mes("2026-11", movimientos)),
                List.of(new FuenteDashboardFidelizacion.ConteoNivel("BRONCE", 1)))));
        when(atencion.consultar(any(), any(), any())).thenReturn(Optional.of(new FuenteDashboardAtencion.Datos(
                new FuenteDashboardAtencion.Satisfaccion(1, 2), new FuenteDashboardAtencion.Resolucion(1, BigDecimal.TEN, 0),
                List.of(new FuenteDashboardAtencion.Carga("ana", "CONSULTA", 1, 0)))));
        when(pdf.post().uri("/api/comportamiento/reportes/dashboard-pdf")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(any(DocumentoDashboard.class))
                .retrieve().body(byte[].class)).thenReturn("%PDF-1.4\nprueba".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        clearInvocations(pdf.post().uri("/api/comportamiento/reportes/dashboard-pdf")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON));
    }

    @Test void losCuatroDashboardsAplicanElPeriodoYElMismoSegmento() throws Exception {
        for (String tipo : List.of("clientes", "comercial", "fidelizacion", "atencion")) {
            consulta(tipo, "VIP", PERMISOS).andExpect(status().isOk())
                    .andExpect(jsonPath("$.periodo.desde").value(DESDE)).andExpect(jsonPath("$.periodo.hasta").value(HASTA))
                    .andExpect(jsonPath("$.periodoAnterior.desde").value("2026-10-22"))
                    .andExpect(jsonPath("$.periodoAnterior.hasta").value("2026-10-31"));
        }
        OffsetDateTime inicio = OffsetDateTime.parse("2026-11-01T00:00:00-04:00");
        OffsetDateTime fin = OffsetDateTime.parse("2026-11-11T00:00:00-04:00");
        verify(clientes).clientes(eq(inicio), eq(fin), eq(List.of(101L)));
        verify(comercial).consultar(eq(inicio), eq(fin), eq(List.of(101L)));
        verify(fidelizacion).consultar(eq(inicio), eq(fin), eq(List.of(101L)));
        verify(atencion).consultar(eq(inicio), eq(fin), eq(List.of(101L)));
        verify(clientes, never()).comportamiento(any(), any());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria.evento WHERE operacion LIKE 'DASHBOARD_%_CONSULTADO' AND detalle::jsonb->>'segmento'='VIP'", Long.class)).isGreaterThanOrEqualTo(4);
    }

    @Test void unSegmentoSinMiembrosEnviaListaVaciaEnVezDeLaCarteraCompleta() throws Exception {
        consulta("comercial", "Sin clientes", PERMISOS).andExpect(status().isOk());
        verify(comercial, atLeastOnce()).consultar(any(), any(), eq(List.of()));
    }

    @Test void losPeriodosInvalidosNoConsultanLasFuentes() throws Exception {
        for (String tipo : List.of("clientes", "comercial", "fidelizacion", "atencion")) {
            mvc.perform(get("/api/segmentacion/reportes/dashboard-" + tipo).header("X-Usuario", "analista")
                    .header("X-Usuario-Permisos", PERMISOS).param("desde", HASTA).param("hasta", DESDE))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(clientes, comercial, fidelizacion, atencion);
    }

    @Test void exportaLosCuatroModelosConGraficosYAuditoriaDelFiltro() throws Exception {
        for (String tipo : List.of("clientes", "comercial", "fidelizacion", "atencion")) {
            mvc.perform(get("/api/segmentacion/reportes/dashboard-" + tipo + "/exportar")
                    .header("X-Usuario", "analista").header("X-Usuario-Permisos", PERMISOS)
                    .param("desde", DESDE).param("hasta", HASTA).param("segmento", "VIP"))
                    .andExpect(status().isOk()).andExpect(content().contentType("application/pdf"))
                    .andExpect(header().string("Cache-Control", "no-store"));
        }
        var captor = org.mockito.ArgumentCaptor.forClass(DocumentoDashboard.class);
        verify(pdf.post().uri("/api/comportamiento/reportes/dashboard-pdf")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON), times(4)).body(captor.capture());
        assertThat(captor.getAllValues()).allSatisfy(d -> {
            assertThat(d.segmento()).isEqualTo("VIP"); assertThat(d.desde()).isEqualTo(DESDE);
            assertThat(d.graficos()).isNotEmpty(); assertThat(d.indicadores()).isNotEmpty();
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria.evento WHERE operacion='REPORTE_EXPORTADO' AND entidad_id LIKE 'DASHBOARD_%' AND detalle::jsonb->>'segmento'='VIP'", Long.class)).isGreaterThanOrEqualTo(4);
    }

    @Test void exigeAmbosPermisosYNoAuditaUnaExportacionQueFalla() throws Exception {
        String ruta = "/api/segmentacion/reportes/dashboard-comercial/exportar";
        mvc.perform(get(ruta).header("X-Usuario", "analista").header("X-Usuario-Permisos", "REPORTES_CONSULTAR")
                .param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isForbidden());
        long anteriores = jdbc.queryForObject("SELECT count(*) FROM auditoria.evento WHERE operacion='REPORTE_EXPORTADO'", Long.class);
        when(pdf.post().uri("/api/comportamiento/reportes/dashboard-pdf")
                .contentType(org.springframework.http.MediaType.APPLICATION_JSON).body(any(DocumentoDashboard.class))
                .retrieve().body(byte[].class)).thenThrow(new org.springframework.web.client.ResourceAccessException("caído"));
        mvc.perform(get(ruta).header("X-Usuario", "analista").header("X-Usuario-Permisos", PERMISOS)
                .param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isServiceUnavailable());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM auditoria.evento WHERE operacion='REPORTE_EXPORTADO'", Long.class)).isEqualTo(anteriores);
    }

    // SCRUM-745: cada dashboard exige su permiso (SCRUM-716), también en el servicio.
    @Test void cadaDashboardExigeSuPermisoAdemasDelDeReportes() throws Exception {
        for (String tipo : java.util.List.of("clientes", "comercial", "fidelizacion", "atencion")) {
            consulta(tipo, "VIP", "REPORTES_CONSULTAR").andExpect(status().isForbidden());
        }
        consulta("comercial", "VIP", "REPORTES_CONSULTAR,DASHBOARD_COMERCIAL").andExpect(status().isOk());
        consulta("atencion", "VIP", "REPORTES_CONSULTAR,DASHBOARD_COMERCIAL").andExpect(status().isForbidden());
        mvc.perform(get("/api/segmentacion/reportes/dashboard-atencion/exportar").header("X-Usuario", "analista")
                        .header("X-Usuario-Permisos", "REPORTES_CONSULTAR,REPORTES_EXPORTAR,DASHBOARD_COMERCIAL")
                        .param("desde", DESDE).param("hasta", HASTA))
                .andExpect(status().isForbidden());
    }

    private org.springframework.test.web.servlet.ResultActions consulta(String tipo, String segmento, String permisos) throws Exception {
        return mvc.perform(get("/api/segmentacion/reportes/dashboard-" + tipo).header("X-Usuario", "analista")
                .header("X-Usuario-Permisos", permisos).param("desde", DESDE).param("hasta", HASTA).param("segmento", segmento));
    }
}
