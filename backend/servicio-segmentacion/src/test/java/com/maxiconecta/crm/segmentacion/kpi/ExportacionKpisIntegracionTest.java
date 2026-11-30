package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.consulta.PerfilesClientes;
import com.maxiconecta.crm.segmentacion.consulta.PerfilesClientes.Nombre;
import com.maxiconecta.crm.segmentacion.consulta.PerfilesClientes.NombresClientes;
import com.maxiconecta.crm.segmentacion.kpi.FuenteClientesKpi.ClienteKpi;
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
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-740 · Exportación de los KPIs a Excel y CSV (SCRUM-715) con PostgreSQL real y fotografías de prueba: el Excel
 * con la hoja del filtro y una hoja por KPI (criterio 1), el CSV con la serie diaria (criterio 2), el detalle de
 * clientes con el segmento, la auditoría de exportaciones (criterio 3) y los permisos.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ExportacionKpisIntegracionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String RUTA = "/api/segmentacion/reportes/kpis/exportar";
    private static final String RUTA_CLIENTES = "/api/segmentacion/reportes/kpis/{codigo}/clientes/exportar";
    private static final String PERMISOS = "REPORTES_CONSULTAR,REPORTES_EXPORTAR";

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
    private FuenteClientesKpi fuente;

    @MockBean
    private PerfilesClientes perfiles;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        jdbc.execute("TRUNCATE segmentacion.kpi_fotografia, segmentacion.segmento_cliente");
        foto("2026-11-27", "K1", "60.00", "60", "100");
        foto("2026-11-28", "K1", "64.50", "64", "100");
        foto("2026-11-28", "K2", null, null, "0");
        jdbc.update("INSERT INTO segmentacion.segmento_cliente (cliente_id, segmento) VALUES (101, 'VIP'), (102, 'Ocasional')");
        when(fuente.clientes(eq(CodigoKpi.K3), any(), any())).thenReturn(Optional.of(List.of(
                new ClienteKpi(101, new BigDecimal("900.00")), new ClienteKpi(102, new BigDecimal("500.00")))));
        when(perfiles.buscar(anyCollection())).thenReturn(new NombresClientes(Map.of(
                101L, new Nombre("Ana", "Pérez, Q."), 102L, new Nombre("Luis", "Rojas")), true));
    }

    // --- Criterio 1: Excel con el filtro y una hoja por KPI ---

    @Test
    void elExcelTraeLaHojaDelFiltroYUnaHojaPorKpiConSuSerie() throws Exception {
        MvcResult resultado = exportar(get(RUTA).param("formato", "xlsx").param("segmento", "VIP"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type",
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andExpect(header().string("Content-Disposition",
                        "attachment; filename=\"kpis_2026-11-27_2026-11-28.xlsx\"")).andReturn();

        Map<String, String> partes = LibroExcelTest.abrir(resultado.getResponse().getContentAsByteArray());
        String libro = partes.get("xl/workbook.xml");
        assertThat(libro).contains("name=\"Filtro\"");
        for (String codigo : List.of("K1", "K2", "K3", "K4", "K5", "K6", "K7")) {
            assertThat(libro).contains("name=\"" + codigo + " ");
        }
        assertThat(partes.get("xl/worksheets/sheet1.xml")).contains("2026-11-27").contains("2026-11-28").contains("VIP")
                .contains("analista");
        // K1: dos días, con el valor como número.
        assertThat(partes.get("xl/worksheets/sheet2.xml")).contains("<v>64.50</v>").contains("<v>60.00</v>");
        // K2 sin datos: sin valor y con el motivo.
        assertThat(partes.get("xl/worksheets/sheet3.xml")).contains("SIN_DATOS").doesNotContain("<c r=\"B2\">");
    }

    // --- Criterio 2: CSV con la serie diaria ---

    @Test
    void elCsvTraeUnaFilaPorDiaYKpi() throws Exception {
        MvcResult resultado = exportar(get(RUTA).param("formato", "CSV")).andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "text/csv;charset=UTF-8")).andReturn();

        String csv = new String(resultado.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8);
        assertThat(csv).startsWith("﻿codigo,kpi,unidad,fecha,valor,numerador,denominador,motivo_sin_datos\r\n");
        assertThat(csv).contains("\r\nK1,Tasa de retención,PORCENTAJE,2026-11-28,64.50,64.00,100.00,\r\n")
                .contains(",2026-11-28,,,0.00,SIN_DATOS\r\n");
        assertThat(csv.split("\r\n")).hasSize(4);
    }

    // --- Detalle de clientes de un KPI ---

    @Test
    void elDetalleDeClientesSeExportaConElSegmentoEnExcelYEnCsv() throws Exception {
        MvcResult csv = exportar(get(RUTA_CLIENTES, "K3").param("formato", "csv").param("segmento", "VIP"))
                .andExpect(status().isOk()).andReturn();
        assertThat(new String(csv.getResponse().getContentAsByteArray(), StandardCharsets.UTF_8))
                .isEqualTo("﻿cliente_id,nombre,segmento,valor\r\n101,\"Ana Pérez, Q.\",VIP,900.00\r\n");

        MvcResult xlsx = exportar(get(RUTA_CLIENTES, "k3").param("formato", "xlsx")).andExpect(status().isOk()).andReturn();
        Map<String, String> partes = LibroExcelTest.abrir(xlsx.getResponse().getContentAsByteArray());
        assertThat(partes.get("xl/workbook.xml")).contains("name=\"Clientes K3\"");
        assertThat(partes.get("xl/worksheets/sheet2.xml")).contains("Luis Rojas").contains("<v>500.00</v>");
    }

    @Test
    void siElServicioDelKpiNoRespondeLaExportacionDeClientesResponde503() throws Exception {
        when(fuente.clientes(eq(CodigoKpi.K6), any(), any())).thenReturn(Optional.empty());

        exportar(get(RUTA_CLIENTES, "K6").param("formato", "csv")).andExpect(status().isServiceUnavailable());
    }

    // --- Criterio 3: auditoría de exportaciones ---

    @Test
    void cadaExportacionQuedaEnLaAuditoriaDeExportaciones() throws Exception {
        long antes = auditadas();
        exportar(get(RUTA).param("formato", "xlsx")).andExpect(status().isOk());
        exportar(get(RUTA_CLIENTES, "K3").param("formato", "csv")).andExpect(status().isOk());

        assertThat(auditadas()).isEqualTo(antes + 2);
        assertThat(jdbc.queryForList("SELECT entidad_id FROM auditoria.evento WHERE operacion = 'REPORTE_EXPORTADO' "
                + "AND usuario = 'analista' ORDER BY id DESC LIMIT 2", String.class))
                .containsExactly("KPI_K3_CLIENTES", "KPIS_SERIE");
        assertThat(jdbc.queryForObject("SELECT detalle::jsonb->>'formato' FROM auditoria.evento WHERE entidad_id = "
                + "'KPIS_SERIE' ORDER BY id DESC LIMIT 1", String.class)).isEqualTo("XLSX");
    }

    // --- Validación y permisos ---

    @Test
    void unFormatoInvalidoOUnPeriodoInvertidoResponde400YSinExportarResponde403() throws Exception {
        exportar(get(RUTA).param("formato", "pdf")).andExpect(status().isBadRequest());
        mvc.perform(get(RUTA).param("formato", "csv").param("desde", "2026-11-28").param("hasta", "2026-11-01")
                        .header("X-Usuario", "analista").header("X-Usuario-Permisos", PERMISOS))
                .andExpect(status().isBadRequest());
        exportar(get(RUTA_CLIENTES, "K9").param("formato", "csv")).andExpect(status().isNotFound());
        mvc.perform(get(RUTA).param("formato", "csv").param("desde", "2026-11-27").param("hasta", "2026-11-28")
                        .header("X-Usuario", "gerente").header("X-Usuario-Permisos", "REPORTES_CONSULTAR"))
                .andExpect(status().isForbidden());
    }

    private long auditadas() {
        return jdbc.queryForObject("SELECT count(*) FROM auditoria.evento WHERE operacion = 'REPORTE_EXPORTADO' "
                + "AND usuario = 'analista'", Long.class);
    }

    private ResultActions exportar(MockHttpServletRequestBuilder solicitud) throws Exception {
        return mvc.perform(solicitud.param("desde", "2026-11-27").param("hasta", "2026-11-28")
                .header("X-Usuario", "analista").header("X-Usuario-Permisos", PERMISOS));
    }

    private void foto(String fecha, String codigo, String valor, String numerador, String denominador) {
        LocalDate dia = LocalDate.parse(fecha);
        OffsetDateTime hasta = dia.plusDays(1).atStartOfDay(ZoneId.of("America/La_Paz")).toOffsetDateTime();
        jdbc.update("""
                INSERT INTO segmentacion.kpi_fotografia (fecha, codigo, valor, numerador, denominador, sin_datos, motivo,
                    ventana_desde, ventana_hasta)
                VALUES (?, ?, ?::numeric, ?::numeric, ?::numeric, ?, ?, ?, ?)
                """, dia, codigo, valor, numerador, denominador, valor == null, valor == null ? "SIN_DATOS" : null,
                hasta.minusDays(30), hasta);
    }
}
