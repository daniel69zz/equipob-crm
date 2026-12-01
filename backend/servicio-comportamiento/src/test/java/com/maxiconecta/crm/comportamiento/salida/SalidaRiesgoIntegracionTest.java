package com.maxiconecta.crm.comportamiento.salida;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.cloud.spring.pubsub.core.PubSubTemplate;
import com.google.pubsub.v1.PubsubMessage;
import com.maxiconecta.crm.comportamiento.compra.ClientePerfiles;
import com.maxiconecta.crm.comportamiento.ingesta.IngestaCompras;
import com.maxiconecta.crm.comportamiento.mensajeria.CanalEventos;
import com.maxiconecta.crm.comportamiento.riesgo.CalculadoraRiesgoAbandono;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** SCRUM-659: transacciones, cambios de nivel, reintentos y concurrencia con PostgreSQL real. */
@SpringBootTest(properties = {"comportamiento.salida-riesgo.enabled=true",
        "comportamiento.salida-riesgo.permitir-publicador-interno=true",
        "comportamiento.salida-riesgo.intervalo-ms=3600000", "spring.rabbitmq.listener.simple.auto-startup=false"})
@AutoConfigureMockMvc
@Testcontainers(disabledWithoutDocker = true)
class SalidaRiesgoIntegracionTest {
    private static final Instant REFERENCIA = Instant.parse("2026-11-29T12:00:00Z");
    @Container @ServiceConnection
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @MockBean ClientePerfiles perfiles;
    @MockBean CanalEventos canal;
    @MockBean Clock reloj;
    @MockBean ContextoClienteRiesgo contexto;
    @MockBean PubSubTemplate pubsub;
    @Autowired IngestaCompras ingesta;
    @Autowired CalculadoraRiesgoAbandono calculadora;
    @Autowired PublicadorRiesgoPubSub publicador;
    @Autowired JdbcTemplate jdbc;
    @Autowired ObjectMapper json;
    @Autowired PlatformTransactionManager gestor;
    @Autowired MockMvc mvc;

    @BeforeEach
    void preparar() {
        jdbc.execute("TRUNCATE comportamiento.compra, comportamiento.evento_recibido, "
                + "comportamiento.evento_procesado, comportamiento.riesgo_abandono_cliente, "
                + "comportamiento.salida_riesgo_abandono, comportamiento.deteccion_cambio_comportamiento, "
                + "comportamiento.estado_comportamiento_cliente, comportamiento.cliente_nivel_consumo, "
                + "comportamiento.cliente_inactivo, comportamiento.frecuencia_compra CASCADE");
        evaluarEl(REFERENCIA);
        when(perfiles.buscar(anyString())).thenAnswer(i -> Optional.of(Long.parseLong(i.<String>getArgument(0)
                .replace("CLI-", ""))));
        when(contexto.obtener(anyLong())).thenAnswer(i -> new ContextoClienteRiesgo.Contexto(
                "CLI-" + i.getArgument(0), "Ocasional", "BRONCE"));
        when(pubsub.publish(anyString(), any(PubsubMessage.class))).thenReturn(CompletableFuture.completedFuture("mensaje-1"));
    }

    @Test
    void elCalculoNocturnoRegistraUnaInstantaneaSinLlamadasRemotas() throws Exception {
        entrarEnAlto();
        JsonNode cuerpo = contenido();
        assertThat(cuerpo.path("nivelRiesgo").asText()).isEqualTo("ALTO");
        assertThat(cuerpo.path("tipoEvento").asText()).isEqualTo("CLIENTE_RIESGO_ABANDONO_ALTO");
        assertThat(cuerpo.path("puntaje").decimalValue()).isEqualByComparingTo("100");
        assertThat(cuerpo.path("diasSinComprar").asLong()).isEqualTo(110);
        assertThat(cuerpo.path("idCliente").isNull()).isTrue();
        assertThat(cuerpo.path("factores")).hasSize(4);
        assertThat(cuerpo.path("ultimaCompra").asText()).isEqualTo("2026-11-19T12:00:00Z");
        assertThat(estado()).isEqualTo("PENDIENTE");
        verifyNoInteractions(pubsub, contexto);
    }

    @Test
    void seguirEnAltoNoDuplicaPeroVolverAEntrarGeneraOtroUuid() {
        entrarEnAlto();
        String primero = idEvento();
        calculadora.recalcularTodos();
        calculadora.recalcular(42);
        assertThat(cantidad()).isEqualTo(1);
        comprar(42, 0);
        assertThat(jdbc.queryForObject("SELECT nivel FROM comportamiento.riesgo_abandono_cliente", String.class))
                .isEqualTo("MEDIO");
        evaluarEl(REFERENCIA.plus(210, ChronoUnit.DAYS));
        calculadora.recalcularTodos();
        assertThat(cantidad()).isEqualTo(2);
        assertThat(jdbc.queryForList("SELECT id_evento::text FROM comportamiento.salida_riesgo_abandono", String.class))
                .contains(primero).doesNotHaveDuplicates();
    }

    @Test
    void elRollbackRevierteElRiesgoYLaSalida() {
        comprar(42, 10);
        evaluarEl(REFERENCIA.plus(100, ChronoUnit.DAYS));
        assertThatThrownBy(() -> new TransactionTemplate(gestor).execute(estado -> {
            calculadora.recalcularTodos();
            throw new IllegalStateException("rollback de prueba");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(cantidad()).isZero();
        assertThat(jdbc.queryForObject("SELECT nivel FROM comportamiento.riesgo_abandono_cliente", String.class))
                .isEqualTo("MEDIO");
    }

    @Test
    void dosCalculosSimultaneosSinFilaPreviaSoloRegistranUnaEntrada() throws Exception {
        comprar(42, 10);
        jdbc.update("DELETE FROM comportamiento.riesgo_abandono_cliente");
        evaluarEl(REFERENCIA.plus(100, ChronoUnit.DAYS));
        ejecutarDosVeces(calculadora::recalcularTodos);
        assertThat(cantidad()).isEqualTo(1);
    }

    @Test
    void elFalloDelBrokerQuedaEnErrorYSeRecuperaConElMismoMensaje() throws Exception {
        entrarEnAlto();
        when(pubsub.publish(anyString(), any(PubsubMessage.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker no disponible")))
                .thenReturn(CompletableFuture.completedFuture("recuperado"));
        publicador.publicarPendientes();
        assertThat(estado()).isEqualTo("ERROR");
        assertThat(jdbc.queryForObject("SELECT intentos FROM comportamiento.salida_riesgo_abandono", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT proximo_intento > now() FROM comportamiento.salida_riesgo_abandono", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT ultimo_error FROM comportamiento.salida_riesgo_abandono", String.class))
                .contains("broker no disponible");
        publicador.publicarPendientes();
        verify(pubsub).publish(anyString(), any(PubsubMessage.class));
        habilitarReintento();
        publicador.publicarPendientes();
        assertThat(estado()).isEqualTo("PUBLICADO");
        assertThat(jdbc.queryForObject("SELECT intentos FROM comportamiento.salida_riesgo_abandono", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT id_mensaje FROM comportamiento.salida_riesgo_abandono", String.class)).isEqualTo("recuperado");
        ArgumentCaptor<PubsubMessage> mensajes = ArgumentCaptor.forClass(PubsubMessage.class);
        verify(pubsub, times(2)).publish(eq("ucb-sis323-sub-b"), mensajes.capture());
        assertThat(json.readTree(mensajes.getAllValues().get(0).getData().toStringUtf8()))
                .isEqualTo(json.readTree(mensajes.getAllValues().get(1).getData().toStringUtf8()));
        JsonNode cuerpo = json.readTree(mensajes.getValue().getData().toStringUtf8());
        assertThat(cuerpo.path("idCliente").asText()).isEqualTo("CLI-42");
        assertThat(cuerpo.path("segmento").asText()).isEqualTo("Ocasional");
        assertThat(cuerpo.path("nivelFidelizacion").asText()).isEqualTo("BRONCE");
        assertThat(cuerpo.path("idEvento").asText()).isEqualTo(idEvento());
        assertThat(mensajes.getValue().getAttributesMap()).containsEntry("ruta", "cliente.riesgo.alto")
                .containsEntry("idEvento", idEvento()).containsEntry("contentType", "application/json");
        verify(contexto, times(1)).obtener(42);
    }

    // --- SCRUM-727: reintentos con espera creciente y mensajes muertos (SCRUM-712) ---

    @Test
    void cincoFallosConEsperaCrecientePasanElAvisoAMensajesMuertosYYaNoSeIntenta() {
        entrarEnAlto();
        when(pubsub.publish(anyString(), any(PubsubMessage.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker no disponible")));
        List<Long> esperas = new java.util.ArrayList<>();
        for (int intento = 1; intento <= 5; intento++) {
            publicador.publicarPendientes();
            esperas.add(jdbc.queryForObject("SELECT round(extract(epoch FROM proximo_intento - now()))::bigint "
                    + "FROM comportamiento.salida_riesgo_abandono", Long.class));
            assertThat(estado()).isEqualTo(intento < 5 ? "ERROR" : "MUERTO");
            habilitarReintento();
        }
        assertThat(esperas.subList(0, 4)).containsExactly(5L, 10L, 20L, 40L);
        Map<String, Object> fila = jdbc.queryForMap("SELECT intentos, muerto_en IS NOT NULL AS muerto, ultimo_error "
                + "FROM comportamiento.salida_riesgo_abandono");
        assertThat(fila).containsEntry("intentos", 5).containsEntry("muerto", true);
        assertThat((String) fila.get("ultimo_error")).contains("broker no disponible");

        publicador.publicarPendientes();
        verify(pubsub, times(5)).publish(anyString(), any(PubsubMessage.class));
        assertThat(estado()).isEqualTo("MUERTO");
    }

    @Test
    void unAvisoEnMensajesMuertosNoDetieneLosSiguientesDelCliente() {
        entrarEnAlto();
        jdbc.update("UPDATE comportamiento.salida_riesgo_abandono SET estado = 'MUERTO', intentos = 5, "
                + "muerto_en = now(), ultimo_error = 'broker no disponible'");
        jdbc.update("INSERT INTO comportamiento.salida_riesgo_abandono (id_evento, cliente_id, contenido) "
                + "VALUES (gen_random_uuid(), 42, '{\"tipoEvento\": \"CLIENTE_RIESGO_ABANDONO_ALTO\"}'::jsonb)");

        publicador.publicarPendientes();

        assertThat(jdbc.queryForList("SELECT estado FROM comportamiento.salida_riesgo_abandono ORDER BY secuencia",
                String.class)).containsExactly("MUERTO", "PUBLICADO");
    }

    @Test
    void reprocesarUnAvisoMuertoLoPublicaConElMismoIdEventoYRegistraQuienYElResultado() throws Exception {
        enMensajesMuertos();
        when(pubsub.publish(anyString(), any(PubsubMessage.class))).thenReturn(CompletableFuture.completedFuture("ok"));

        mvc.perform(post("/api/comportamiento/eventos/salidas-riesgo/{secuencia}/reprocesar", secuencia()).header("X-Usuario", "admin.crm")
                        .header("X-Usuario-Permisos", "EVENTOS_REPROCESAR"))
                .andExpect(status().isAccepted()).andExpect(jsonPath("$.aviso.estado").value("ERROR"))
                .andExpect(jsonPath("$.aviso.resultadoReproceso").isEmpty());
        publicador.publicarPendientes();

        Map<String, Object> fila = jdbc.queryForMap("SELECT estado, reprocesado_por, resultado_reproceso, muerto_en "
                + "FROM comportamiento.salida_riesgo_abandono");
        assertThat(fila).containsEntry("estado", "PUBLICADO").containsEntry("reprocesado_por", "admin.crm")
                .containsEntry("resultado_reproceso", "PUBLICADO").containsEntry("muerto_en", null);
        ArgumentCaptor<PubsubMessage> mensaje = ArgumentCaptor.forClass(PubsubMessage.class);
        verify(pubsub, atLeastOnce()).publish(anyString(), mensaje.capture());
        assertThat(mensaje.getValue().getAttributesMap()).containsEntry("idEvento", idEvento());
    }

    @Test
    void unReprocesoQueVuelveAFallarRegresaAMensajesMuertosConSuResultado() throws Exception {
        enMensajesMuertos();
        mvc.perform(post("/api/comportamiento/eventos/salidas-riesgo/{secuencia}/reprocesar", secuencia()).header("X-Usuario", "admin.crm")
                .header("X-Usuario-Permisos", "EVENTOS_REPROCESAR")).andExpect(status().isAccepted());

        publicador.publicarPendientes();

        assertThat(jdbc.queryForMap("SELECT estado, intentos, resultado_reproceso FROM "
                + "comportamiento.salida_riesgo_abandono")).containsEntry("estado", "MUERTO")
                .containsEntry("intentos", 6).containsEntry("resultado_reproceso", "MUERTO");
    }

    /** Un aviso que agotó sus 5 intentos: el broker sigue sin responder. */
    private void enMensajesMuertos() {
        entrarEnAlto();
        when(pubsub.publish(anyString(), any(PubsubMessage.class)))
                .thenReturn(CompletableFuture.failedFuture(new IllegalStateException("broker no disponible")));
        for (int intento = 1; intento <= 5; intento++) {
            publicador.publicarPendientes();
            habilitarReintento();
        }
        assertThat(estado()).isEqualTo("MUERTO");
    }

    @Test
    void elContextoNoDisponibleNoImpideElCalculoYSeReintentaAntesDePublicar() {
        when(contexto.obtener(anyLong())).thenThrow(new IllegalStateException("Perfil no disponible"));
        entrarEnAlto();
        assertThat(estado()).isEqualTo("PENDIENTE");
        publicador.publicarPendientes();
        assertThat(estado()).isEqualTo("ERROR");
        verifyNoInteractions(pubsub);
        doReturn(new ContextoClienteRiesgo.Contexto("CLI-42", null, null)).when(contexto).obtener(42);
        habilitarReintento();
        publicador.publicarPendientes();
        assertThat(estado()).isEqualTo("PUBLICADO");
    }

    @Test
    void unPublicadorNoTomaUnaFilaQueAunNoSeConfirmo() {
        comprar(42, 10);
        evaluarEl(REFERENCIA.plus(100, ChronoUnit.DAYS));
        new TransactionTemplate(gestor).executeWithoutResult(estado -> {
            calculadora.recalcularTodos();
            publicador.publicarPendientes();
            verifyNoInteractions(pubsub);
        });
        publicador.publicarPendientes();
        assertThat(estado()).isEqualTo("PUBLICADO");
    }

    @Test
    void variosDespachadoresNoPublicanLaMismaFilaConfirmada() throws Exception {
        entrarEnAlto();
        ejecutarDosVeces(publicador::publicarPendientes);
        verify(pubsub, times(1)).publish(anyString(), any(PubsubMessage.class));
        assertThat(estado()).isEqualTo("PUBLICADO");
    }

    @Test
    void unFalloNoAdelantaAvisosDelMismoClientePeroPermiteOtrosClientes() {
        entrarEnAlto();
        comprar(42, 0);
        evaluarEl(REFERENCIA.plus(210, ChronoUnit.DAYS));
        calculadora.recalcularTodos();
        comprar(43, 120);
        when(pubsub.publish(anyString(), any(PubsubMessage.class))).thenAnswer(i -> {
            PubsubMessage mensaje = i.getArgument(1);
            return mensaje.getData().toStringUtf8().contains("CLI-42")
                    ? CompletableFuture.failedFuture(new IllegalStateException("fallo de cliente 42"))
                    : CompletableFuture.completedFuture("otro-cliente");
        });
        publicador.publicarPendientes();
        assertThat(jdbc.queryForList("SELECT estado FROM comportamiento.salida_riesgo_abandono WHERE cliente_id=42 ORDER BY secuencia",
                String.class)).containsExactly("ERROR", "PENDIENTE");
        assertThat(jdbc.queryForObject("SELECT estado FROM comportamiento.salida_riesgo_abandono WHERE cliente_id=43", String.class))
                .isEqualTo("PUBLICADO");
    }

    @Test
    void elTimeoutConservaElEventoParaReintento() {
        entrarEnAlto();
        var lento = new PublicadorRiesgoPubSub(jdbc, pubsub,
                new org.springframework.beans.factory.support.StaticListableBeanFactory().getBeanProvider(DestinoRiesgoExterno.class),
                json, contexto, gestor, "ucb-sis323-sub-b", 1, 1, 5, true);
        when(pubsub.publish(anyString(), any(PubsubMessage.class))).thenReturn(new CompletableFuture<>());
        lento.publicarPendientes();
        assertThat(estado()).isEqualTo("ERROR");
        assertThat(jdbc.queryForObject("SELECT ultimo_error FROM comportamiento.salida_riesgo_abandono", String.class)).contains("TimeoutException");
    }

    @Test
    void unFalloAlConfirmarLaBdDespuesDelEnvioPermiteReentregarConElMismoUuid() {
        entrarEnAlto();
        String id = idEvento();
        jdbc.execute("""
                CREATE FUNCTION comportamiento.fallar_confirmacion_riesgo() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN IF NEW.estado = 'PUBLICADO' THEN RAISE EXCEPTION 'caida de BD de prueba'; END IF;
                RETURN NEW; END $$
                """);
        jdbc.execute("CREATE TRIGGER fallo_confirmacion BEFORE UPDATE ON comportamiento.salida_riesgo_abandono "
                + "FOR EACH ROW EXECUTE FUNCTION comportamiento.fallar_confirmacion_riesgo()");
        try {
            assertThatThrownBy(publicador::publicarPendientes).isInstanceOf(RuntimeException.class);
            assertThat(estado()).isEqualTo("PENDIENTE");
        } finally {
            jdbc.execute("DROP TRIGGER fallo_confirmacion ON comportamiento.salida_riesgo_abandono");
            jdbc.execute("DROP FUNCTION comportamiento.fallar_confirmacion_riesgo()");
        }
        publicador.publicarPendientes();
        ArgumentCaptor<PubsubMessage> mensajes = ArgumentCaptor.forClass(PubsubMessage.class);
        verify(pubsub, times(2)).publish(anyString(), mensajes.capture());
        assertThat(mensajes.getAllValues()).allSatisfy(m -> assertThat(m.getAttributesOrThrow("idEvento")).isEqualTo(id));
        assertThat(estado()).isEqualTo("PUBLICADO");
    }

    @Test
    void elDestinoExternoSeUsaAunqueExistaElPublicadorInterno() {
        entrarEnAlto();
        var externo = mock(com.google.cloud.spring.pubsub.core.publisher.PubSubPublisherOperations.class);
        when(externo.publish(anyString(), any(PubsubMessage.class))).thenReturn(CompletableFuture.completedFuture("externo"));
        var fabrica = new org.springframework.beans.factory.support.StaticListableBeanFactory();
        fabrica.addBean("destino", new DestinoRiesgoExterno(externo));
        var salida = new PublicadorRiesgoPubSub(jdbc, pubsub, fabrica.getBeanProvider(DestinoRiesgoExterno.class),
                json, contexto, gestor, "ucb-sis323-sub-b", 1, 1, 5, false);
        salida.publicarPendientes();
        verifyNoInteractions(pubsub);
        verify(externo).publish(eq("ucb-sis323-sub-b"), any(PubsubMessage.class));
        assertThat(estado()).isEqualTo("PUBLICADO");
    }

    @Test
    void laConsultaExigeElPermisoYValidaLosFiltros() throws Exception {
        entrarEnAlto();
        String ruta = "/api/comportamiento/eventos/salidas-riesgo";
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        mvc.perform(get(ruta).header("X-Usuario", "agente").header("X-Usuario-Permisos", "INDICADORES_CONSULTAR"))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta).header("X-Usuario", "admin").header("X-Usuario-Permisos", "EVENTOS_REPROCESAR")
                        .param("estado", "pendiente").param("clienteId", "42").param("tamanio", "1"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.total").value(1))
                .andExpect(jsonPath("$.content[0].estado").value("PENDIENTE"))
                .andExpect(jsonPath("$.content[0].idEvento").value(idEvento()));
        for (var invalido : List.of(new String[]{"estado", "otro"}, new String[]{"pagina", "-1"},
                new String[]{"tamanio", "101"}, new String[]{"clienteId", "0"})) {
            mvc.perform(get(ruta).header("X-Usuario", "admin").header("X-Usuario-Permisos", "EVENTOS_REPROCESAR")
                    .param(invalido[0], invalido[1])).andExpect(status().isBadRequest());
        }
    }

    private void entrarEnAlto() {
        comprar(42, 10);
        assertThat(cantidad()).isZero();
        evaluarEl(REFERENCIA.plus(100, ChronoUnit.DAYS));
        assertThat(calculadora.recalcularTodos().nuevosEnRiesgoAlto()).isEqualTo(1);
    }

    private void comprar(long cliente, int diasAntes) {
        String fecha = OffsetDateTime.now(reloj).minusDays(diasAntes).toString();
        ingesta.recibir("""
                {"idEvento":"%s","tipoEvento":"COMPRA_CONFIRMADA","fechaEmision":"%s",
                 "compra":{"idCompra":"V-%s","idCliente":"CLI-%s","fecha":"%s","montoTotal":150,
                  "items":[{"categoria":"Hogar","cantidad":1,"monto":150}]}}
                """.formatted(UUID.randomUUID(), fecha, UUID.randomUUID(), cliente, fecha));
        assertThat(jdbc.queryForObject("SELECT count(*) FROM comportamiento.compra WHERE id_cliente=?", Long.class, cliente))
                .isPositive();
    }

    private void evaluarEl(Instant fecha) {
        when(reloj.instant()).thenReturn(fecha);
        when(reloj.getZone()).thenReturn(ZoneOffset.UTC);
    }
    private long cantidad() {
        return jdbc.queryForObject("SELECT count(*) FROM comportamiento.salida_riesgo_abandono", Long.class);
    }
    private String idEvento() {
        return jdbc.queryForObject("SELECT id_evento::text FROM comportamiento.salida_riesgo_abandono", String.class);
    }
    private JsonNode contenido() throws Exception {
        return json.readTree(jdbc.queryForObject("SELECT contenido::text FROM comportamiento.salida_riesgo_abandono", String.class));
    }
    private String estado() {
        return jdbc.queryForObject("SELECT estado FROM comportamiento.salida_riesgo_abandono", String.class);
    }
    private long secuencia() {
        return jdbc.queryForObject("SELECT secuencia FROM comportamiento.salida_riesgo_abandono", Long.class);
    }
    private void habilitarReintento() {
        jdbc.update("UPDATE comportamiento.salida_riesgo_abandono SET proximo_intento=now()-interval '1 second'");
    }
    private static void ejecutarDosVeces(Runnable accion) throws Exception {
        var ejecutor = Executors.newFixedThreadPool(2);
        var inicio = new CountDownLatch(1);
        try {
            Runnable tarea = () -> {
                try { inicio.await(); } catch (InterruptedException ex) { Thread.currentThread().interrupt(); throw new RuntimeException(ex); }
                accion.run();
            };
            var primero = ejecutor.submit(tarea);
            var segundo = ejecutor.submit(tarea);
            inicio.countDown();
            primero.get(20, TimeUnit.SECONDS);
            segundo.get(20, TimeUnit.SECONDS);
        } finally {
            ejecutor.shutdownNow();
        }
    }
}
