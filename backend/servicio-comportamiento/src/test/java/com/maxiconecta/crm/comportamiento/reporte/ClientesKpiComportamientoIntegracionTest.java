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
 * SCRUM-736 · Clientes que forman el numerador de K1 a K4 (SCRUM-714) con PostgreSQL real y compras de prueba recibidas
 * como eventos: retenidos (K1), riesgo alto activo (K2), compradores de la ventana (K3) y acumulado (K4), sin anuladas
 * ni compras sin perfil.
 */
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=false")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class ClientesKpiComportamientoIntegracionTest {

    private static final String RUTA = "/api/comportamiento/reportes/kpis/{codigo}/clientes";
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
        comprar("C-1", "CLI-1", "2026-10-15T10:00:00-04:00", "100.00");   // ventana anterior
        comprar("C-2", "CLI-1", "2026-11-10T10:00:00-04:00", "200.00");   // vuelve a comprar: retenido
        comprar("C-3", "CLI-2", "2026-10-20T10:00:00-04:00", "50.00");    // solo en la anterior
        comprar("C-4", "CLI-3", "2026-11-20T10:00:00-04:00", "300.00");   // nuevo en la ventana
        comprar("C-5", "CLI-9", "2026-11-21T10:00:00-04:00", "999.00");   // sin perfil: no cuenta
        comprar("C-6", "CLI-2", "2026-11-25T10:00:00-04:00", "400.00");
        anularTotal("C-6", "CLI-2", "400.00", "2026-11-26T10:00:00-04:00"); // anulada: no cuenta
    }

    @Test
    void k1SonLosRetenidosConSuMontoDeLaVentana() throws Exception {
        mvc.perform(get(RUTA, "K1").param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isOk())
                .andExpect(jsonPath("$[*].clienteId", contains(101)))
                .andExpect(jsonPath("$[0].valor").value(200.00));
    }

    @Test
    void k2SonLosDeRiesgoAltoQueNoEstanInactivos() throws Exception {
        riesgo(101, "ALTO", false, 80);
        riesgo(102, "ALTO", true, 90);
        riesgo(103, "BAJO", false, 10);

        mvc.perform(get(RUTA, "K2").param("desde", DESDE).param("hasta", HASTA))
                .andExpect(jsonPath("$[*].clienteId", contains(101)))
                .andExpect(jsonPath("$[0].valor").value(80));
    }

    @Test
    void k3SonLosQueCompraronEnLaVentanaYK4ElAcumulado() throws Exception {
        mvc.perform(get(RUTA, "K3").param("desde", DESDE).param("hasta", HASTA))
                .andExpect(jsonPath("$[*].clienteId", contains(103, 101)))
                .andExpect(jsonPath("$[1].valor").value(200.00));
        mvc.perform(get(RUTA, "K4").param("desde", DESDE).param("hasta", HASTA))
                // 101 acumula 100 + 200 y 103, 300: con el mismo valor, por id.
                .andExpect(jsonPath("$[*].clienteId", contains(101, 103, 102)))
                .andExpect(jsonPath("$[0].valor").value(300.00))
                .andExpect(jsonPath("$[2].valor").value(50.00));
    }

    @Test
    void unKpiQueNoEsDeComprasResponde404YUnaVentanaInvertida400() throws Exception {
        mvc.perform(get(RUTA, "K6").param("desde", DESDE).param("hasta", HASTA)).andExpect(status().isNotFound());
        mvc.perform(get(RUTA, "K3").param("desde", HASTA).param("hasta", DESDE)).andExpect(status().isBadRequest());
        jdbc.execute("TRUNCATE comportamiento.anulacion_item, comportamiento.anulacion, comportamiento.compra_item, "
                + "comportamiento.compra");
        mvc.perform(get(RUTA, "K3").param("desde", DESDE).param("hasta", HASTA)).andExpect(jsonPath("$", hasSize(0)));
    }

    private void comprar(String idCompra, String idCliente, String fecha, String monto) {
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
                    "items": [ { "categoria": "Hogar", "cantidad": 1, "monto": %s } ]
                  }
                }
                """.formatted(UUID.randomUUID(), fecha, idCompra, idCliente, fecha, monto, monto));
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
                    "motivo": "Prueba del detalle de KPIs"
                  }
                }
                """.formatted(UUID.randomUUID(), fecha, idCompra, idCompra, idCliente, fecha, monto));
        exigirProcesados();
    }

    private void riesgo(long clienteId, String nivel, boolean inactivo, int puntaje) {
        jdbc.update("""
                INSERT INTO comportamiento.riesgo_abandono_cliente
                       (cliente_id, puntaje, nivel, dias_sin_comprar, ultima_compra, compras, valor_acumulado,
                        clasificacion_frecuencia, nivel_consumo, inactivo, cambio_detectado, puntos_recencia,
                        puntos_frecuencia, puntos_valor, puntos_cambio, en_seguimiento_desde)
                VALUES (?, ?, ?, 10, now(), 1, 100, 'OCASIONAL', 'BAJO', ?, false, 0, 0, 0, 0,
                        CASE WHEN ? = 'ALTO' THEN now() END)
                ON CONFLICT (cliente_id) DO UPDATE SET nivel = EXCLUDED.nivel, inactivo = EXCLUDED.inactivo,
                       puntaje = EXCLUDED.puntaje, en_seguimiento_desde = EXCLUDED.en_seguimiento_desde
                """, clienteId, puntaje, nivel, inactivo, nivel);
    }

    private void exigirProcesados() {
        assertThat(eventos.findAll()).allMatch(e -> e.getEstado() == EstadoEvento.PROCESADO);
    }
}
