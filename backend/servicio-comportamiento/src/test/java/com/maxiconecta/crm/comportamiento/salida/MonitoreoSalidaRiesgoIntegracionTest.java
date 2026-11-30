package com.maxiconecta.crm.comportamiento.salida;

import com.google.cloud.spring.pubsub.core.PubSubTemplate;
import com.maxiconecta.crm.comportamiento.compra.ClientePerfiles;
import com.maxiconecta.crm.comportamiento.mensajeria.CanalEventos;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-731 · Monitoreo de la salida RIO-CRM-08 (SCRUM-713) con PostgreSQL real: el resumen del día por estado, con
 * los avisos que llegaron al máximo de intentos como mensajes muertos (criterio 1), y el detalle y el reproceso de un
 * aviso con error (criterio 3). Los avisos de prueba se insertan en la bandeja de salida como los deja el publicador.
 */
@SpringBootTest(properties = "spring.rabbitmq.listener.simple.auto-startup=false")
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class MonitoreoSalidaRiesgoIntegracionTest {

    private static final String RUTA = "/api/comportamiento/eventos/salidas-riesgo";
    private static final String DIA = "2026-11-28";

    @Container
    @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @MockBean ClientePerfiles perfiles;
    @MockBean CanalEventos canal;
    @MockBean PubSubTemplate pubsub;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    @BeforeEach
    void preparar() {
        jdbc.execute("TRUNCATE comportamiento.salida_riesgo_abandono RESTART IDENTITY");
    }

    @Test
    void elResumenDelDiaCuentaLosAvisosPorEstadoConLosMensajesMuertos() throws Exception {
        aviso(DIA + "T09:00:00-04:00", "PUBLICADO", 1);
        aviso(DIA + "T10:00:00-04:00", "PUBLICADO", 2);
        aviso(DIA + "T11:00:00-04:00", "PENDIENTE", 0);
        aviso(DIA + "T12:00:00-04:00", "ERROR", 2);
        aviso(DIA + "T13:00:00-04:00", "MUERTO", 5);
        // Del día siguiente en Bolivia, aunque en UTC todavía sea el 28.
        aviso("2026-11-29T00:30:00-04:00", "MUERTO", 5);

        conPermiso(get(RUTA + "/resumen").param("dia", DIA)).andExpect(status().isOk())
                .andExpect(jsonPath("$.conteos.generados").value(5))
                .andExpect(jsonPath("$.conteos.publicados").value(2))
                .andExpect(jsonPath("$.conteos.pendientes").value(1))
                .andExpect(jsonPath("$.conteos.fallidos").value(1))
                .andExpect(jsonPath("$.conteos.mensajesMuertos").value(1))
                .andExpect(jsonPath("$.maxIntentos").value(5))
                .andExpect(jsonPath("$.ultimoPublicado").isNotEmpty());
        conPermiso(get(RUTA + "/fallidos").param("dia", DIA))
                .andExpect(jsonPath("$[*].secuencia", contains(5, 4)))
                .andExpect(jsonPath("$[*].situacion", contains("MENSAJE_MUERTO", "REINTENTANDO")));
    }

    @Test
    void elDetalleMuestraElMotivoDelErrorYElMensaje() throws Exception {
        aviso(DIA + "T12:00:00-04:00", "ERROR", 3);

        conPermiso(get(RUTA + "/1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.aviso.ultimoError").value("TimeoutException: Pub/Sub no respondió"))
                .andExpect(jsonPath("$.aviso.intentos").value(3))
                .andExpect(jsonPath("$.contenido").isNotEmpty());
        conPermiso(get(RUTA + "/99")).andExpect(status().isNotFound());
    }

    @Test
    void reprocesarUnMensajeMuertoLoDevuelveALaColaYRegistraQuienLoPidio() throws Exception {
        aviso(DIA + "T12:00:00-04:00", "MUERTO", 5);
        jdbc.update("UPDATE comportamiento.salida_riesgo_abandono SET proximo_intento = now() + interval '1 hour'");

        conPermiso(post(RUTA + "/1/reprocesar")).andExpect(status().isAccepted())
                .andExpect(jsonPath("$.aviso.reprocesadoPor").value("admin.crm"));
        Map<String, Object> fila = jdbc.queryForMap("SELECT estado, intentos, proximo_intento <= now() AS listo, "
                + "reprocesado_en IS NOT NULL AS registrado, muerto_en FROM comportamiento.salida_riesgo_abandono");
        // Mismo aviso e idEvento: el publicador lo envía en su próximo ciclo sin duplicarlo.
        assertThat(fila).containsEntry("estado", "ERROR").containsEntry("intentos", 5)
                .containsEntry("listo", true).containsEntry("registrado", true).containsEntry("muerto_en", null);
    }

    @Test
    void noSeReprocesaUnAvisoPublicado() throws Exception {
        aviso(DIA + "T12:00:00-04:00", "PUBLICADO", 1);

        conPermiso(post(RUTA + "/1/reprocesar")).andExpect(status().isConflict());
        conPermiso(post(RUTA + "/99/reprocesar")).andExpect(status().isNotFound());
    }

    @Test
    void sinElPermisoDeEventosResponde403() throws Exception {
        mvc.perform(get(RUTA + "/resumen").header("X-Usuario", "agente").header("X-Usuario-Permisos",
                "INDICADORES_CONSULTAR")).andExpect(status().isForbidden());
        mvc.perform(post(RUTA + "/1/reprocesar")).andExpect(status().isUnauthorized());
    }

    private ResultActions conPermiso(MockHttpServletRequestBuilder solicitud) throws Exception {
        return mvc.perform(solicitud.header("X-Usuario", "admin.crm").header("X-Usuario-Permisos", "EVENTOS_REPROCESAR"));
    }

    private void aviso(String creado, String estado, int intentos) {
        boolean publicado = "PUBLICADO".equals(estado);
        jdbc.update("""
                INSERT INTO comportamiento.salida_riesgo_abandono (id_evento, cliente_id, contenido, estado, intentos,
                    creado_en, publicado_en, id_mensaje, ultimo_error, muerto_en)
                VALUES (?, 42, '{"tipoEvento": "CLIENTE_RIESGO_ABANDONO_ALTO"}'::jsonb, ?, ?, ?::timestamptz,
                    ?::timestamptz, ?, ?, ?::timestamptz)
                """, UUID.randomUUID(), estado, intentos, creado, publicado ? creado : null,
                publicado ? "mensaje-1" : null,
                publicado || "PENDIENTE".equals(estado) ? null : "TimeoutException: Pub/Sub no respondió",
                "MUERTO".equals(estado) ? creado : null);
    }
}
