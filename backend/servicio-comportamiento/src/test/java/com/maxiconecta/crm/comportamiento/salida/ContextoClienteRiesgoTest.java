package com.maxiconecta.crm.comportamiento.salida;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

class ContextoClienteRiesgoTest {
    private MockRestServiceServer servidor;
    private ContextoClienteRiesgo cliente;
    private static final String PERFIL = """
            {"id":42,"identificadoresOrigen":[{"idCliente":"CLI-5521"}]}
            """;

    @BeforeEach
    void preparar() {
        var builder = RestClient.builder().baseUrl("http://servicios");
        servidor = MockRestServiceServer.bindTo(builder).build();
        var http = builder.build();
        cliente = new ContextoClienteRiesgo(http, http, http);
    }

    @Test
    void usaElIdDeOrigenYElContextoDeLosServicios() {
        perfil(PERFIL);
        segmento("{\"segmento\":\"Habitual\",\"sinDatos\":false}");
        nivel("{\"nivel\":\"PLATA\",\"saldo\":100,\"sinDatos\":false}");
        assertThat(cliente.obtener(42)).isEqualTo(new ContextoClienteRiesgo.Contexto("CLI-5521", "Habitual", "PLATA"));
        servidor.verify();
    }

    @Test
    void losServiciosPuedenConfirmarQueNoHaySegmentoNiNivel() {
        perfil(PERFIL);
        segmento("{\"segmento\":null,\"sinDatos\":true}");
        nivel("{\"nivel\":null,\"sinDatos\":true}");
        assertThat(cliente.obtener(42)).isEqualTo(new ContextoClienteRiesgo.Contexto("CLI-5521", null, null));
        servidor.verify();
    }

    @Test
    void unSaldoSinNivelTodaviaEsUnContextoValido() {
        perfil(PERFIL);
        segmento("{\"segmento\":\"Ocasional\",\"sinDatos\":false}");
        nivel("{\"nivel\":null,\"sinDatos\":false}");
        assertThat(cliente.obtener(42).nivelFidelizacion()).isNull();
        servidor.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"id\":42,\"identificadoresOrigen\":[]}",
            "{\"id\":42,\"identificadoresOrigen\":[{\"idCliente\":\"A\"},{\"idCliente\":\"B\"}]}",
            "{\"id\":99,\"identificadoresOrigen\":[{\"idCliente\":\"A\"}]}",
            "{\"id\":42,\"idClienteConsolidado\":43,\"identificadoresOrigen\":[{\"idCliente\":\"A\"}]}"
    })
    void noPublicaUnPerfilSinDestinoUnicoOConIdentidadDiferente(String respuesta) {
        perfil(respuesta);
        assertThatThrownBy(() -> cliente.obtener(42)).isInstanceOf(IllegalStateException.class);
        servidor.verify();
    }

    @Test
    void unaCaidaDeSegmentacionNoSeConfundeConUnClienteSinSegmento() {
        perfil(PERFIL);
        servidor.expect(requestTo("http://servicios/api/segmentacion/clientes/42/segmento"))
                .andRespond(withServerError());
        assertThatThrownBy(() -> cliente.obtener(42)).isInstanceOf(org.springframework.web.client.RestClientException.class);
        servidor.verify();
    }

    @Test
    void rechazaUnaRespuestaDeSegmentacionIncompleta() {
        perfil(PERFIL);
        segmento("{}");
        assertThatThrownBy(() -> cliente.obtener(42)).isInstanceOf(IllegalStateException.class).hasMessageContaining("Segmentacion");
        servidor.verify();
    }

    @Test
    void unaCaidaDeFidelizacionDejaElContextoSinResolver() {
        perfil(PERFIL);
        segmento("{\"segmento\":null,\"sinDatos\":true}");
        servidor.expect(requestTo("http://servicios/api/fidelizacion/clientes/42/puntos")).andRespond(withServerError());
        assertThatThrownBy(() -> cliente.obtener(42)).isInstanceOf(org.springframework.web.client.RestClientException.class);
        servidor.verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"nivel\":\"DESCONOCIDO\",\"sinDatos\":false}"})
    void rechazaUnaRespuestaDeFidelizacionIncompleta(String respuesta) {
        perfil(PERFIL);
        segmento("{\"segmento\":null,\"sinDatos\":true}");
        nivel(respuesta);
        assertThatThrownBy(() -> cliente.obtener(42)).isInstanceOf(IllegalStateException.class).hasMessageContaining("Fidelizacion");
        servidor.verify();
    }

    private void perfil(String cuerpo) {
        servidor.expect(requestTo("http://servicios/api/perfil/clientes/42")).andRespond(withSuccess(cuerpo, MediaType.APPLICATION_JSON));
    }
    private void segmento(String cuerpo) {
        servidor.expect(requestTo("http://servicios/api/segmentacion/clientes/42/segmento")).andRespond(withSuccess(cuerpo, MediaType.APPLICATION_JSON));
    }
    private void nivel(String cuerpo) {
        servidor.expect(requestTo("http://servicios/api/fidelizacion/clientes/42/puntos")).andRespond(withSuccess(cuerpo, MediaType.APPLICATION_JSON));
    }
}
