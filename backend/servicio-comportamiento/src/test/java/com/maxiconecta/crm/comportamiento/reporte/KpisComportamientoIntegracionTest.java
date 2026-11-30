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
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-640 · Datos de los KPIs de compras (SCRUM-636) con PostgreSQL real: retención contra la ventana
 * anterior, riesgo de abandono de los activos, ticket promedio de la ventana y valor acumulado por cliente.
 * Las compras anuladas y las que no están vinculadas a un perfil no cuentan.
 */
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=false")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class KpisComportamientoIntegracionTest {

    private static final String RUTA = "/api/comportamiento/reportes/kpis";
    // Ventana del 01/11 al 01/12 en La Paz (UTC-4); la anterior va del 02/10 al 01/11.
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
    void calculaRetencionRiesgoTicketYValorPorClienteDeLaVentana() throws Exception {
        comprar("C-1", "CLI-1", "2026-10-15T10:00:00-04:00", "100.00");   // ventana anterior
        comprar("C-2", "CLI-1", "2026-11-10T10:00:00-04:00", "200.00");   // vuelve a comprar: retenido
        comprar("C-3", "CLI-2", "2026-10-20T10:00:00-04:00", "50.00");    // solo en la anterior: no retenido
        comprar("C-4", "CLI-3", "2026-11-20T10:00:00-04:00", "300.00");   // nuevo en la ventana
        comprar("C-5", "CLI-9", "2026-11-21T10:00:00-04:00", "999.00");   // sin perfil: no cuenta
        comprar("C-6", "CLI-3", "2026-11-25T10:00:00-04:00", "400.00");
        anularTotal("C-6", "CLI-3", "400.00", "2026-11-26T10:00:00-04:00"); // anulada: no cuenta
        riesgo(101, "ALTO", false);
        riesgo(102, "ALTO", true);   // inactivo: fuera del numerador y del denominador
        riesgo(103, "BAJO", false);

        mvc.perform(get(RUTA).param("desde", DESDE).param("hasta", HASTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.retencion.numerador").value(1))
                .andExpect(jsonPath("$.retencion.denominador").value(2))
                .andExpect(jsonPath("$.riesgoAbandono.numerador").value(1))
                .andExpect(jsonPath("$.riesgoAbandono.denominador").value(2))
                .andExpect(jsonPath("$.ticketPromedio.numerador").value(500.00))
                .andExpect(jsonPath("$.ticketPromedio.denominador").value(2))
                .andExpect(jsonPath("$.valorPorCliente.numerador").value(650.00))
                .andExpect(jsonPath("$.valorPorCliente.denominador").value(3));
    }

    @Test
    void sinComprasLosDenominadoresSonCeroYNoEsUnError() throws Exception {
        mvc.perform(get(RUTA).param("desde", DESDE).param("hasta", HASTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.retencion.denominador").value(0))
                .andExpect(jsonPath("$.riesgoAbandono.denominador").value(0))
                .andExpect(jsonPath("$.ticketPromedio.denominador").value(0))
                .andExpect(jsonPath("$.valorPorCliente.denominador").value(0));
    }

    @Test
    void unaVentanaInvertidaResponde400() throws Exception {
        mvc.perform(get(RUTA).param("desde", HASTA).param("hasta", DESDE)).andExpect(status().isBadRequest());
    }

    // --- SCRUM-672: clientes activos y nuevos del dashboard de clientes (SCRUM-661) ---

    @Test
    void elDashboardCuentaLosActivosAlCierreYLosNuevosDeLaVentana() throws Exception {
        comprar("C-1", "CLI-1", "2026-10-15T10:00:00-04:00", "100.00");   // antiguo, vuelve a comprar
        comprar("C-2", "CLI-1", "2026-11-10T10:00:00-04:00", "200.00");
        comprar("C-3", "CLI-2", "2026-11-12T10:00:00-04:00", "50.00");    // nuevo
        comprar("C-4", "CLI-3", "2026-11-20T10:00:00-04:00", "300.00");   // nuevo, pero anulado: no cuenta
        anularTotal("C-4", "CLI-3", "300.00", "2026-11-21T10:00:00-04:00");
        comprar("C-5", "CLI-9", "2026-11-21T10:00:00-04:00", "999.00");   // sin perfil: no cuenta

        mvc.perform(get("/api/comportamiento/reportes/clientes-dashboard").param("desde", DESDE).param("hasta", HASTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.activos").value(2))
                .andExpect(jsonPath("$.nuevos").value(1))
                .andExpect(jsonPath("$.umbralDias").isNumber());
        mvc.perform(get("/api/comportamiento/reportes/clientes-dashboard").param("desde", HASTA).param("hasta", DESDE))
                .andExpect(status().isBadRequest());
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
                    "motivo": "Prueba de los KPIs"
                  }
                }
                """.formatted(UUID.randomUUID(), fecha, idCompra, idCompra, idCliente, fecha, monto));
        exigirProcesados();
    }

    private void riesgo(long clienteId, String nivel, boolean inactivo) {
        jdbc.update("""
                INSERT INTO comportamiento.riesgo_abandono_cliente
                       (cliente_id, puntaje, nivel, dias_sin_comprar, ultima_compra, compras, valor_acumulado,
                        clasificacion_frecuencia, nivel_consumo, inactivo, cambio_detectado, puntos_recencia,
                        puntos_frecuencia, puntos_valor, puntos_cambio, en_seguimiento_desde)
                VALUES (?, 50, ?, 10, now(), 1, 100, 'OCASIONAL', 'BAJO', ?, false, 0, 0, 0, 0,
                        CASE WHEN ? = 'ALTO' THEN now() END)
                ON CONFLICT (cliente_id) DO UPDATE SET nivel = EXCLUDED.nivel, inactivo = EXCLUDED.inactivo,
                       en_seguimiento_desde = EXCLUDED.en_seguimiento_desde
                """, clienteId, nivel, inactivo, nivel);
    }

    private void exigirProcesados() {
        assertThat(eventos.findAll()).allMatch(e -> e.getEstado() == EstadoEvento.PROCESADO);
    }
}
