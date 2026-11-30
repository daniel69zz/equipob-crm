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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-736 · Clientes que componen un KPI (SCRUM-714) con PostgreSQL real, los segmentos de los clientes en la base y
 * los servicios de origen y de perfiles reemplazados por un doble: lista paginada del que más aporta al que menos con su
 * segmento (criterio 1), el filtro de periodo y de segmento (criterio 2), «sin clientes» (criterio 3) y el 403.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ClientesKpiIntegracionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String RUTA = "/api/segmentacion/reportes/kpis/{codigo}/clientes";
    private static final String PERMISOS_GERENTE = "CLIENTE_CONSULTAR,SEGMENTOS_CONSULTAR,REPORTES_CONSULTAR";
    private static final OffsetDateTime DESDE = OffsetDateTime.parse("2026-11-01T00:00:00-04:00");
    private static final OffsetDateTime HASTA = OffsetDateTime.parse("2026-12-01T00:00:00-04:00");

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
        jdbc.execute("TRUNCATE segmentacion.segmento_cliente");
        jdbc.update("INSERT INTO segmentacion.segmento_cliente (cliente_id, segmento) VALUES (101, 'VIP'), (102, 'Frecuente'), "
                + "(103, 'VIP'), (104, 'Ocasional')");
        when(fuente.clientes(eq(CodigoKpi.K3), eq(DESDE), eq(HASTA))).thenReturn(Optional.of(List.of(
                new ClienteKpi(101, new BigDecimal("900.00")), new ClienteKpi(102, new BigDecimal("500.00")),
                new ClienteKpi(103, new BigDecimal("300.00")), new ClienteKpi(104, new BigDecimal("100.00")),
                new ClienteKpi(105, new BigDecimal("50.00")))));
        when(perfiles.buscar(anyCollection())).thenAnswer(i -> new NombresClientes(Map.of(
                101L, new Nombre("Ana", "Pérez"), 102L, new Nombre("Luis", "Rojas"), 103L, new Nombre("Marta", null)), true));
    }

    // --- Criterio 1: lista paginada con enlace a la ficha (el clienteId) ---

    @Test
    void laListaVaPaginadaDelQueMasAportaAlQueMenosConSuSegmentoYNombre() throws Exception {
        detalle("K3", "pagina", "0", "tamanio", "2").andExpect(status().isOk())
                .andExpect(jsonPath("$.codigo").value("K3"))
                .andExpect(jsonPath("$.nombre").isNotEmpty())
                .andExpect(jsonPath("$.valor").value("Monto del periodo (Bs)"))
                .andExpect(jsonPath("$.total").value(5))
                .andExpect(jsonPath("$.clientes[*].clienteId", contains(101, 102)))
                .andExpect(jsonPath("$.clientes[0].nombre").value("Ana Pérez"))
                .andExpect(jsonPath("$.clientes[0].segmento").value("VIP"))
                .andExpect(jsonPath("$.clientes[0].valor").value(900.00))
                .andExpect(jsonPath("$.segmentos", contains("Frecuente", "Ocasional", "VIP")));
        detalle("K3", "pagina", "2", "tamanio", "2")
                .andExpect(jsonPath("$.clientes[*].clienteId", contains(105)))
                .andExpect(jsonPath("$.clientes[0].segmento").isEmpty());
    }

    // --- Criterio 2: la lista respeta el periodo y el segmento ---

    @Test
    void elFiltroDeSegmentoDejaSoloLosClientesDeEseSegmento() throws Exception {
        detalle("K3", "segmento", "VIP").andExpect(jsonPath("$.segmento").value("VIP"))
                .andExpect(jsonPath("$.total").value(2))
                .andExpect(jsonPath("$.clientes[*].clienteId", contains(101, 103)));
    }

    @Test
    void elPeriodoElegidoEsLaVentanaQueSeConsultaAlServicioDelKpi() throws Exception {
        OffsetDateTime desde = OffsetDateTime.parse("2026-10-01T00:00:00-04:00");
        OffsetDateTime hasta = OffsetDateTime.parse("2026-10-16T00:00:00-04:00");
        when(fuente.clientes(eq(CodigoKpi.K6), eq(desde), eq(hasta)))
                .thenReturn(Optional.of(List.of(new ClienteKpi(102, new BigDecimal("2")))));

        mvc.perform(conIdentidad(get(RUTA, "k6").param("desde", "2026-10-01").param("hasta", "2026-10-15")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.desde").value("2026-10-01"))
                .andExpect(jsonPath("$.valor").value("Calificaciones de 4 y 5"))
                .andExpect(jsonPath("$.clientes[*].clienteId", contains(102)));
        verify(fuente).clientes(CodigoKpi.K6, desde, hasta);
    }

    // --- Criterio 3: sin clientes ---

    @Test
    void unKpiSinClientesEnElPeriodoDevuelveLaListaVacia() throws Exception {
        when(fuente.clientes(eq(CodigoKpi.K5), any(), any())).thenReturn(Optional.of(List.of()));

        detalle("K5").andExpect(status().isOk()).andExpect(jsonPath("$.disponible").value(true))
                .andExpect(jsonPath("$.total").value(0)).andExpect(jsonPath("$.clientes", hasSize(0)));
        // Un segmento sin clientes del KPI, igual.
        detalle("K3", "segmento", "Nuevo").andExpect(jsonPath("$.total").value(0));
    }

    @Test
    void siElServicioDelKpiNoRespondeElDetalleNoEstaDisponible() throws Exception {
        when(fuente.clientes(eq(CodigoKpi.K7), any(), any())).thenReturn(Optional.empty());

        detalle("K7").andExpect(status().isOk()).andExpect(jsonPath("$.disponible").value(false))
                .andExpect(jsonPath("$.clientes", hasSize(0)));
    }

    // --- Validación y permisos ---

    @Test
    void unKpiInexistenteRespondeFueraDeRangoYPeriodoInvalido() throws Exception {
        detalle("K9").andExpect(status().isNotFound());
        detalle("K3", "desde", "2026-11-10", "hasta", "2026-11-01").andExpect(status().isBadRequest());
        detalle("K3", "tamanio", "500").andExpect(status().isBadRequest());
    }

    @Test
    void sinElPermisoDeReportesResponde403() throws Exception {
        mvc.perform(get(RUTA, "K3").header("X-Usuario", "ana").header("X-Usuario-Rol", "AGENTE_ATENCION")
                .header("X-Usuario-Permisos", "CLIENTE_CONSULTAR")).andExpect(status().isForbidden());
    }

    @Test
    void elDetalleAbiertoDesdeElDashboardConservaLaPoblacionDelPeriodo() throws Exception {
        when(fuente.clientes(eq(CodigoKpi.K2), eq(DESDE), eq(HASTA), eq(true)))
                .thenReturn(Optional.of(List.of(new ClienteKpi(101, new BigDecimal("85")))));
        detalle("K2", "segmento", "VIP", "soloClientesDelPeriodo", "true").andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value(1)).andExpect(jsonPath("$.clientes[0].clienteId").value(101));
        verify(fuente).clientes(CodigoKpi.K2, DESDE, HASTA, true);
    }

    private ResultActions detalle(String codigo, String... parametros) throws Exception {
        Map<String, String> valores = new java.util.LinkedHashMap<>(Map.of("desde", "2026-11-01", "hasta", "2026-11-30"));
        for (int i = 0; i < parametros.length; i += 2) {
            valores.put(parametros[i], parametros[i + 1]);
        }
        MockHttpServletRequestBuilder solicitud = get(RUTA, codigo);
        valores.forEach(solicitud::param);
        return mvc.perform(conIdentidad(solicitud));
    }

    private static MockHttpServletRequestBuilder conIdentidad(MockHttpServletRequestBuilder solicitud) {
        return solicitud.header("X-Usuario", "luis").header("X-Usuario-Rol", "GERENTE_COMERCIAL")
                .header("X-Usuario-Permisos", PERMISOS_GERENTE);
    }
}
