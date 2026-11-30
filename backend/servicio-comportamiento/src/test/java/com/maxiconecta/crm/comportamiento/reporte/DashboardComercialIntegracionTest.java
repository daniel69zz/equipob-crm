package com.maxiconecta.crm.comportamiento.reporte;

import com.maxiconecta.crm.comportamiento.comparacion.ClientesDelSegmento;
import com.maxiconecta.crm.comportamiento.compra.ClientePerfiles;
import com.maxiconecta.crm.comportamiento.ingesta.EstadoEvento;
import com.maxiconecta.crm.comportamiento.ingesta.EventoRecibidoRepository;
import com.maxiconecta.crm.comportamiento.ingesta.IngestaCompras;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-678 · Datos del dashboard comercial (SCRUM-662) con PostgreSQL real y compras de prueba recibidas como
 * eventos: compras, monto y clientes de la ventana, acumulado para el valor por cliente, ventas por categoría de mayor
 * a menor (criterio 2), los 10 clientes de mayor valor, y las compras anuladas fuera (criterio 3).
 */
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=false")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class DashboardComercialIntegracionTest {

    private static final String RUTA = "/api/comportamiento/reportes/dashboard-comercial";
    private static final String DESDE = "2026-11-01T04:00:00Z";
    private static final String HASTA = "2026-12-01T04:00:00Z";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @MockBean
    private ClientePerfiles perfiles;

    @MockBean
    private ClientesDelSegmento clientesDelSegmento;

    @Autowired
    private IngestaCompras ingesta;

    @Autowired
    private EventoRecibidoRepository eventos;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        jdbc.execute("TRUNCATE comportamiento.riesgo_abandono_cliente, comportamiento.cliente_inactivo, "
                + "comportamiento.frecuencia_compra, comportamiento.intento_reproceso, comportamiento.evento_procesado, "
                + "comportamiento.anulacion_item, comportamiento.anulacion, comportamiento.compra_item, "
                + "comportamiento.compra, comportamiento.evento_recibido");
        when(perfiles.buscar(anyString())).thenReturn(Optional.empty());
        when(perfiles.buscar("CLI-1")).thenReturn(Optional.of(101L));
        when(perfiles.buscar("CLI-2")).thenReturn(Optional.of(102L));
        when(perfiles.buscar("CLI-3")).thenReturn(Optional.of(103L));
    }

    @Test
    void elDetalleDeRiesgoDelDashboardUsaLaPoblacionDelPeriodoSinCambiarElDetalleAnterior() throws Exception {
        comprar("R-1", "CLI-1", "2026-11-10T10:00:00-04:00", "Hogar", "100.00");
        comprar("R-2", "CLI-2", "2026-10-10T10:00:00-04:00", "Hogar", "100.00");
        jdbc.update("UPDATE comportamiento.riesgo_abandono_cliente SET nivel='ALTO', inactivo=false, en_seguimiento_desde=now()");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/comportamiento/reportes/kpis")
                .param("desde", DESDE).param("hasta", HASTA).contentType("application/json").content("{\"clientes\":null}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.riesgoAbandono.numerador").value(1))
                .andExpect(jsonPath("$.riesgoAbandono.denominador").value(1));
        mvc.perform(get("/api/comportamiento/reportes/kpis/K2/clientes").param("desde", DESDE).param("hasta", HASTA)
                .param("soloClientesDelPeriodo", "true")).andExpect(jsonPath("$[*].clienteId", contains(101)));
        mvc.perform(get("/api/comportamiento/reportes/kpis/K2/clientes").param("desde", DESDE).param("hasta", HASTA))
                .andExpect(jsonPath("$", hasSize(2)));
    }

    @Test
    void elFiltroDeClientesAfectaTodosLosAgregadosYUnaListaVaciaNoEsTodaLaCartera() throws Exception {
        comprar("F-1", "CLI-1", "2026-11-10T10:00:00-04:00", "Hogar", "100.00");
        comprar("F-2", "CLI-2", "2026-11-10T10:00:00-04:00", "Moda", "900.00");
        comprar("F-3", "CLI-1", "2026-12-01T00:00:00-04:00", "Fuera", "500.00");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(RUTA)
                .param("desde", DESDE).param("hasta", HASTA).contentType("application/json").content("{\"clientes\":[101]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.ventana.compras").value(1))
                .andExpect(jsonPath("$.ventana.monto").value(100)).andExpect(jsonPath("$.acumulado.monto").value(100))
                .andExpect(jsonPath("$.categorias[*].categoria", contains("Hogar")))
                .andExpect(jsonPath("$.clientesTop[*].clienteId", contains(101)));
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(RUTA)
                .param("desde", DESDE).param("hasta", HASTA).contentType("application/json").content("{\"clientes\":[]}"))
                .andExpect(jsonPath("$.ventana.compras").value(0)).andExpect(jsonPath("$.categorias", hasSize(0)));
        for (String ruta : java.util.List.of("/api/comportamiento/reportes/clientes-dashboard", "/api/comportamiento/reportes/kpis")) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(ruta)
                    .param("desde", DESDE).param("hasta", HASTA).contentType("application/json").content("{\"clientes\":[101]}"))
                    .andExpect(status().isOk());
        }
    }

    @Test
    void cuentaLaVentanaElAcumuladoLasCategoriasYLosClientesDeMayorValorSinLasAnuladas() throws Exception {
        comprar("C-0", "CLI-1", "2026-10-15T10:00:00-04:00", "Hogar", "100.00");      // antes: solo el acumulado
        comprar("C-1", "CLI-1", "2026-11-10T10:00:00-04:00", "Hogar", "200.00");
        comprar("C-2", "CLI-1", "2026-11-12T10:00:00-04:00", "Electrónica", "600.00");
        comprar("C-3", "CLI-2", "2026-11-20T10:00:00-04:00", "Hogar", "300.00");
        comprar("C-4", "CLI-3", "2026-11-21T10:00:00-04:00", "Moda", "900.00");       // anulada: no cuenta
        anularTotal("C-4", "CLI-3", "900.00", "2026-11-22T10:00:00-04:00");
        comprar("C-5", "CLI-9", "2026-11-23T10:00:00-04:00", "Moda", "999.00");       // sin perfil: no cuenta

        mvc.perform(get(RUTA).param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ventana.compras").value(3))
                .andExpect(jsonPath("$.ventana.monto").value(1100.00))
                .andExpect(jsonPath("$.ventana.clientes").value(2))
                .andExpect(jsonPath("$.acumulado.monto").value(1200.00))
                .andExpect(jsonPath("$.acumulado.clientes").value(2))
                // Criterio 2: de mayor a menor; la categoría de la compra anulada no aparece.
                .andExpect(jsonPath("$.categorias[*].categoria", contains("Electrónica", "Hogar")))
                .andExpect(jsonPath("$.categorias[1].monto").value(500.00))
                .andExpect(jsonPath("$.clientesTop[*].clienteId", contains(101, 102)))
                .andExpect(jsonPath("$.clientesTop[0].monto").value(800.00))
                .andExpect(jsonPath("$.comprasAnuladas").value(1));
    }

    @Test
    void sinComprasTodoQuedaEnCeroParaQueSegmentacionMuestreSinDatos() throws Exception {
        mvc.perform(get(RUTA).param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.ventana.compras").value(0))
                .andExpect(jsonPath("$.categorias", hasSize(0)))
                .andExpect(jsonPath("$.clientesTop", hasSize(0)));
        mvc.perform(get(RUTA).param("desde", HASTA).param("hasta", DESDE)).andExpect(status().isBadRequest());
    }

    private void comprar(String idCompra, String idCliente, String fecha, String categoria, String monto) {
        ingesta.recibir("""
                {
                  "idEvento": "%s",
                  "tipoEvento": "COMPRA_CONFIRMADA",
                  "fechaEmision": "%s",
                  "compra": {
                    "idCompra": "%s",
                    "idCliente": "%s",
                    "fecha": "%s",
                    "montoTotal": %s,
                    "items": [ { "categoria": "%s", "cantidad": 1, "monto": %s } ]
                  }
                }
                """.formatted(UUID.randomUUID(), fecha, idCompra, idCliente, fecha, monto, categoria, monto));
        exigirProcesados();
    }

    private void anularTotal(String idCompra, String idCliente, String monto, String fecha) {
        ingesta.recibirAnulacion("""
                {
                  "idEvento": "%s",
                  "tipoEvento": "COMPRA_ANULADA",
                  "fechaEmision": "%s",
                  "anulacion": {
                    "idAnulacion": "%s-A",
                    "idCompra": "%s",
                    "idCliente": "%s",
                    "tipo": "TOTAL",
                    "fecha": "%s",
                    "montoRevertido": %s,
                    "motivo": "Prueba del dashboard comercial"
                  }
                }
                """.formatted(UUID.randomUUID(), fecha, idCompra, idCompra, idCliente, fecha, monto));
        exigirProcesados();
    }

    private void exigirProcesados() {
        assertThat(eventos.findAll()).allMatch(e -> e.getEstado() == EstadoEvento.PROCESADO);
    }
}
