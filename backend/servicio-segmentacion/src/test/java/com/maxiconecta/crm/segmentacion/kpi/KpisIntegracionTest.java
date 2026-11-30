package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Comportamiento;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Fidelizacion;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Fraccion;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Interacciones;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-640 · Cálculo diario de KPIs (SCRUM-634) con PostgreSQL real: el proceso guarda una fotografía por KPI
 * (criterio 1), volver a correrlo el mismo día la reemplaza sin duplicar (criterio 2), un KPI sin datos se guarda
 * sin valor y no como 0 (criterio 3) y la API devuelve la serie diaria por rango de fechas con el permiso de los
 * reportes (criterio 4). Los otros servicios se reemplazan por un doble.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class KpisIntegracionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String RUTA = "/api/segmentacion/reportes/kpis";
    private static final String PERMISOS_GERENTE = "CLIENTE_CONSULTAR,SEGMENTOS_CONSULTAR,PUNTOS_CONSULTAR,REPORTES_CONSULTAR";
    private static final String PERMISOS_AGENTE = "CLIENTE_CONSULTAR,INDICADORES_CONSULTAR,PUNTOS_CONSULTAR,"
            + "INTERACCIONES_CONSULTAR,INTERACCIONES_REGISTRAR";
    private static final LocalDate DIA = LocalDate.of(2026, 11, 28);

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
    private ProcesoDiarioKpis proceso;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        jdbc.execute("TRUNCATE segmentacion.kpi_fotografia");
        fuentesConDatos("62", "100");
    }

    @Test
    void elProcesoGuardaUnaFotografiaPorKpiConValorNumeradorYDenominador() {
        proceso.calcularDia(DIA);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM segmentacion.kpi_fotografia WHERE fecha = ?",
                Integer.class, DIA)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT valor FROM segmentacion.kpi_fotografia WHERE fecha = ? AND codigo = 'K1'",
                BigDecimal.class, DIA)).isEqualByComparingTo("62.00");
        assertThat(jdbc.queryForObject("SELECT numerador FROM segmentacion.kpi_fotografia WHERE fecha = ? AND codigo = 'K1'",
                BigDecimal.class, DIA)).isEqualByComparingTo("62");
    }

    @Test
    void correrDosVecesElMismoDiaReemplazaLaFotografiaYNoDuplica() {
        proceso.calcularDia(DIA);
        fuentesConDatos("70", "100");

        proceso.calcularDia(DIA);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM segmentacion.kpi_fotografia", Integer.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT valor FROM segmentacion.kpi_fotografia WHERE codigo = 'K1'",
                BigDecimal.class)).isEqualByComparingTo("70.00");
    }

    @Test
    void unKpiSinDatosSeGuardaSinValorYNoComoCero() {
        when(fuentes.fidelizacion(any(), any())).thenReturn(Optional.of(new Fidelizacion(0, 0)));

        proceso.calcularDia(DIA);

        assertThat(jdbc.queryForMap("SELECT valor, sin_datos, motivo FROM segmentacion.kpi_fotografia WHERE codigo = 'K5'"))
                .containsEntry("valor", null).containsEntry("sin_datos", true).containsEntry("motivo", "SIN_DATOS");
    }

    @Test
    void laApiDevuelveLaSerieDiariaDeCadaKpiEnElRango() throws Exception {
        proceso.calcularDia(DIA.minusDays(1));
        proceso.calcularDia(DIA);
        proceso.calcularDia(DIA.plusDays(1));   // fuera del rango consultado
        int auditadas = consultasAuditadas();

        mvc.perform(conIdentidad(get(RUTA).param("desde", DIA.minusDays(1).toString()).param("hasta", DIA.toString()),
                        PERMISOS_GERENTE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis", hasSize(7)))
                .andExpect(jsonPath("$.kpis[*].codigo", contains("K1", "K2", "K3", "K4", "K5", "K6", "K7")))
                .andExpect(jsonPath("$.kpis[0].nombre").value("Tasa de retención"))
                .andExpect(jsonPath("$.kpis[0].sentido").value("SUBE"))
                .andExpect(jsonPath("$.kpis[0].serie", hasSize(2)))
                .andExpect(jsonPath("$.kpis[0].serie[*].fecha", contains("2026-11-27", "2026-11-28")))
                .andExpect(jsonPath("$.kpis[0].serie[1].valor").value(62.00))
                .andExpect(jsonPath("$.kpis[5].serie[0].valor").value(85.00))
                .andExpect(jsonPath("$.kpis[5].serie[0].sinDatos").value(false))
                .andExpect(jsonPath("$.kpis[4].serie[0].motivo", nullValue()));
        assertThat(consultasAuditadas()).isEqualTo(auditadas + 1);
    }

    private int consultasAuditadas() {
        return jdbc.queryForObject("SELECT count(*) FROM auditoria.evento WHERE operacion = 'KPIS_CONSULTADOS'",
                Integer.class);
    }

    // --- SCRUM-711: comparación con el periodo anterior de igual duración ---

    @Test
    void laApiComparaCadaKpiConElPeriodoAnteriorYSinFotografiasIndicaSinDatosParaComparar() throws Exception {
        proceso.calcularDia(LocalDate.of(2026, 11, 20));   // periodo anterior: retención 62 %
        fuentesConDatos("70", "100");
        proceso.calcularDia(LocalDate.of(2026, 11, 27));   // periodo actual: retención 70 %

        mvc.perform(conIdentidad(get(RUTA).param("desde", "2026-11-24").param("hasta", "2026-11-27"), PERMISOS_GERENTE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis[0].comparacion.anteriorDesde").value("2026-11-20"))
                .andExpect(jsonPath("$.kpis[0].comparacion.anteriorHasta").value("2026-11-23"))
                .andExpect(jsonPath("$.kpis[0].comparacion.actual.valor").value(70.00))
                .andExpect(jsonPath("$.kpis[0].comparacion.anterior.valor").value(62.00))
                .andExpect(jsonPath("$.kpis[0].comparacion.variacion").value(8.00))
                .andExpect(jsonPath("$.kpis[0].comparacion.variacionPorcentual").value(12.90))
                .andExpect(jsonPath("$.kpis[0].comparacion.tendencia").value("MEJORA"))
                .andExpect(jsonPath("$.kpis[0].serie", hasSize(1)));

        mvc.perform(conIdentidad(get(RUTA).param("desde", "2026-11-27").param("hasta", "2026-11-27"), PERMISOS_GERENTE))
                .andExpect(jsonPath("$.kpis[0].comparacion.comparable").value(false))
                .andExpect(jsonPath("$.kpis[0].comparacion.motivo").value("Sin datos para comparar"))
                .andExpect(jsonPath("$.kpis[0].comparacion.variacion", nullValue()));
    }

    @Test
    void unRangoSinFotografiasDevuelveLosSieteKpisConLaSerieVacia() throws Exception {
        mvc.perform(conIdentidad(get(RUTA).param("desde", "2026-01-01").param("hasta", "2026-01-31"), PERMISOS_GERENTE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis", hasSize(7)))
                .andExpect(jsonPath("$.kpis[0].serie", hasSize(0)));
    }

    @Test
    void unRangoInvertidoOMayorAUnAnioResponde400() throws Exception {
        mvc.perform(conIdentidad(get(RUTA).param("desde", "2026-11-28").param("hasta", "2026-11-01"), PERMISOS_GERENTE))
                .andExpect(status().isBadRequest());
        mvc.perform(conIdentidad(get(RUTA).param("desde", "2024-01-01").param("hasta", "2026-01-01"), PERMISOS_GERENTE))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sinElPermisoDeReportesResponde403YSinIdentidad401() throws Exception {
        mvc.perform(conIdentidad(get(RUTA), PERMISOS_AGENTE)).andExpect(status().isForbidden());
        mvc.perform(get(RUTA)).andExpect(status().isUnauthorized());
    }

    private void fuentesConDatos(String retenidos, String base) {
        when(fuentes.comportamiento(any(), any())).thenReturn(Optional.of(new Comportamiento(
                fraccion(retenidos, base), fraccion("9", "60"), fraccion("17500.00", "50"), fraccion("125000.00", "48"))));
        when(fuentes.fidelizacion(any(), any())).thenReturn(Optional.of(new Fidelizacion(800, 180)));
        when(fuentes.interacciones(any(), any())).thenReturn(Optional.of(new Interacciones(4, new BigDecimal("150"), 17, 20)));
    }

    private static Fraccion fraccion(String numerador, String denominador) {
        return new Fraccion(new BigDecimal(numerador), new BigDecimal(denominador));
    }

    private static MockHttpServletRequestBuilder conIdentidad(MockHttpServletRequestBuilder solicitud, String permisos) {
        return solicitud.header("X-Usuario", "gerente").header("X-Usuario-Permisos", permisos);
    }
}
