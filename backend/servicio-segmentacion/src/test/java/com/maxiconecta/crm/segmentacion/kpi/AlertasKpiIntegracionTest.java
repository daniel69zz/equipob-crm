package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Comportamiento;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Fidelizacion;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Fraccion;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Interacciones;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-703 · Alertas de KPIs en rojo (SCRUM-666) con PostgreSQL real, las metas iniciales (K1: meta 60, umbral 50) y
 * el cálculo diario con las fuentes reemplazadas por un doble: la alerta al pasar a rojo con el valor y la meta
 * (criterio 1), sin otra mientras siga en rojo (criterio 2), la campana con marcar como leída (criterio 3) y el correo
 * a los gerentes (criterio 4). El servidor de correo es un doble.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class AlertasKpiIntegracionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String RUTA = "/api/segmentacion/reportes/alertas-kpi";
    private static final String PERMISOS_GERENTE = "CLIENTE_CONSULTAR,SEGMENTOS_CONSULTAR,REPORTES_CONSULTAR";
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

    @MockBean
    private JavaMailSender correo;

    @Autowired
    private ProcesoDiarioKpis proceso;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        jdbc.execute("TRUNCATE segmentacion.kpi_fotografia, segmentacion.alerta_kpi CASCADE");
        jdbc.update("DELETE FROM seguridad.usuario WHERE nombre_usuario LIKE 'prueba.%'");
        usuario("prueba.gerente1", "GERENTE_COMERCIAL", "gerente1@maxiconecta.bo", true);
        usuario("prueba.gerente2", "GERENTE_COMERCIAL", "gerente2@maxiconecta.bo", true);
        usuario("prueba.sincorreo", "GERENTE_COMERCIAL", null, true);
        usuario("prueba.inactivo", "GERENTE_COMERCIAL", "inactivo@maxiconecta.bo", false);
        usuario("prueba.admin", "ADMINISTRADOR_CRM", "admin@maxiconecta.bo", true);
        // Los demás KPIs quedan en verde o amarillo con estas fuentes; solo K1 depende de la retención.
        retencion("70");
    }

    // --- Criterio 1: una alerta al pasar a rojo, con el KPI, el valor y la meta ---

    @Test
    void unKpiQuePasaARojoCreaUnaAlertaConSuValorYSuMeta() {
        retencion("40");

        proceso.calcularDia(DIA);

        Map<String, Object> alerta = jdbc.queryForMap("SELECT codigo, fecha, valor, meta, umbral_alerta, resuelta_en "
                + "FROM segmentacion.alerta_kpi");
        assertThat(alerta).containsEntry("codigo", "K1").containsEntry("resuelta_en", null);
        assertThat((BigDecimal) alerta.get("valor")).isEqualByComparingTo("40");
        assertThat((BigDecimal) alerta.get("meta")).isEqualByComparingTo("60");
        assertThat((BigDecimal) alerta.get("umbral_alerta")).isEqualByComparingTo("50");
    }

    @Test
    void sinKpisEnRojoNoHayAlertas() {
        proceso.calcularDia(DIA);

        assertThat(alertas()).isZero();
        verify(correo, never()).send(any(SimpleMailMessage.class));
    }

    // --- Criterio 2: sin otra alerta hasta volver a verde o amarillo ---

    @Test
    void unKpiQueSigueEnRojoNoCreaOtraAlertaNiOtroCorreo() {
        retencion("40");
        proceso.calcularDia(DIA);
        proceso.calcularDia(DIA);                  // se recalcula el mismo día
        retencion("35");
        proceso.calcularDia(DIA.plusDays(1));      // y sigue en rojo al día siguiente

        assertThat(alertas()).isEqualTo(1);
        verify(correo, times(1)).send(any(SimpleMailMessage.class));
    }

    @Test
    void alVolverAAmarilloSeCierraYSiVuelveARojoHayUnaNueva() {
        retencion("40");
        proceso.calcularDia(DIA);
        retencion("55");                            // entre el umbral y la meta: amarillo
        proceso.calcularDia(DIA.plusDays(1));

        assertThat(jdbc.queryForObject("SELECT resuelta_fecha FROM segmentacion.alerta_kpi", LocalDate.class))
                .isEqualTo(DIA.plusDays(1));

        retencion("45");
        proceso.calcularDia(DIA.plusDays(2));
        assertThat(alertas()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM segmentacion.alerta_kpi WHERE resuelta_en IS NULL",
                Integer.class)).isEqualTo(1);
    }

    // --- Criterio 3: la campana y marcar como leída ---

    @Test
    void laAlertaApareceEnLaCampanaYCadaGerenteLaMarcaComoLeida() throws Exception {
        retencion("40");
        proceso.calcularDia(DIA);
        long id = jdbc.queryForObject("SELECT id FROM segmentacion.alerta_kpi", Long.class);

        como("luis", get(RUTA + "/no-leidas")).andExpect(status().isOk()).andExpect(jsonPath("$.cantidad").value(1));
        como("luis", get(RUTA)).andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].codigo").value("K1"))
                .andExpect(jsonPath("$[0].nombre").isNotEmpty())
                .andExpect(jsonPath("$[0].valor").value(40.00))
                .andExpect(jsonPath("$[0].meta").value(60.00))
                .andExpect(jsonPath("$[0].abierta").value(true))
                .andExpect(jsonPath("$[0].leidaEn").isEmpty());

        como("luis", post(RUTA + "/" + id + "/leida")).andExpect(status().isNoContent());
        como("luis", post(RUTA + "/" + id + "/leida")).andExpect(status().isNoContent());

        como("luis", get(RUTA + "/no-leidas")).andExpect(jsonPath("$.cantidad").value(0));
        como("luis", get(RUTA).param("soloNoLeidas", "true")).andExpect(jsonPath("$", hasSize(0)));
        como("luis", get(RUTA)).andExpect(jsonPath("$[0].leidaEn").isNotEmpty());
        // La lectura es de cada usuario.
        como("marta", get(RUTA + "/no-leidas")).andExpect(jsonPath("$.cantidad").value(1));
        como("luis", post(RUTA + "/999999/leida")).andExpect(status().isNotFound());
    }

    @Test
    void sinElPermisoDeReportesLaCampanaResponde403() throws Exception {
        mvc.perform(get(RUTA).header("X-Usuario", "ana").header("X-Usuario-Rol", "AGENTE_ATENCION")
                .header("X-Usuario-Permisos", "CLIENTE_CONSULTAR")).andExpect(status().isForbidden());
    }

    // --- Criterio 4: correo a los gerentes ---

    @Test
    void laAlertaNuevaSeEnviaPorCorreoALosGerentesActivosConCorreo() {
        retencion("40");

        proceso.calcularDia(DIA);

        ArgumentCaptor<SimpleMailMessage> mensaje = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(correo).send(mensaje.capture());
        assertThat(mensaje.getValue().getBcc()).containsExactly("gerente1@maxiconecta.bo", "gerente2@maxiconecta.bo");
        assertThat(mensaje.getValue().getSubject()).startsWith("KPI en rojo: K1");
        assertThat(mensaje.getValue().getText()).contains("Valor: 40.00").contains("Meta: 60.00")
                .contains("28/11/2026");
        assertThat(jdbc.queryForMap("SELECT correo_destinatarios, correo_enviado_en IS NOT NULL AS enviado, correo_error "
                + "FROM segmentacion.alerta_kpi")).containsEntry("correo_destinatarios", 2)
                .containsEntry("enviado", true).containsEntry("correo_error", null);
    }

    @Test
    void siElCorreoFallaLaAlertaQuedaConElErrorYElCalculoTermina() {
        retencion("40");
        doThrow(new MailSendException("SMTP no responde")).when(correo).send(any(SimpleMailMessage.class));

        proceso.calcularDia(DIA);

        assertThat(jdbc.queryForObject("SELECT count(*) FROM segmentacion.kpi_fotografia", Integer.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT correo_error FROM segmentacion.alerta_kpi", String.class))
                .contains("SMTP no responde");
    }

    @Test
    void sinGerentesConCorreoLaAlertaSeCreaIgualYLoDice() {
        jdbc.update("UPDATE seguridad.usuario SET correo = NULL WHERE nombre_usuario LIKE 'prueba.%'");
        retencion("40");
        reset(correo);

        proceso.calcularDia(DIA);

        verify(correo, never()).send(any(SimpleMailMessage.class));
        assertThat(jdbc.queryForObject("SELECT correo_error FROM segmentacion.alerta_kpi", String.class))
                .isEqualTo("No hay gerentes con correo configurado");
    }

    // --- Apoyo ---

    private int alertas() {
        return jdbc.queryForObject("SELECT count(*) FROM segmentacion.alerta_kpi", Integer.class);
    }

    private ResultActions como(String usuario, MockHttpServletRequestBuilder solicitud) throws Exception {
        return mvc.perform(solicitud.header("X-Usuario", usuario).header("X-Usuario-Rol", "GERENTE_COMERCIAL")
                .header("X-Usuario-Permisos", PERMISOS_GERENTE));
    }

    private void usuario(String nombre, String rol, String correoUsuario, boolean activo) {
        jdbc.update("INSERT INTO seguridad.usuario (nombre_usuario, nombre_completo, password_hash, rol_id, activo, correo) "
                + "SELECT ?, ?, 'x', id, ?, ? FROM seguridad.rol WHERE codigo = ?", nombre, nombre, activo, correoUsuario, rol);
    }

    /** K1 = retenidos de cada 100; el resto de los KPIs, en verde o amarillo con sus metas iniciales. */
    private void retencion(String retenidos) {
        when(fuentes.comportamiento(any(), any())).thenReturn(Optional.of(new Comportamiento(
                fraccion(retenidos, "100"), fraccion("9", "60"), fraccion("17500.00", "50"),
                fraccion("125000.00", "48"))));
        when(fuentes.fidelizacion(any(), any())).thenReturn(Optional.of(new Fidelizacion(800, 180)));
        when(fuentes.interacciones(any(), any())).thenReturn(Optional.of(new Interacciones(4, new BigDecimal("150"), 17, 20)));
    }

    private static Fraccion fraccion(String numerador, String denominador) {
        return new Fraccion(new BigDecimal(numerador), new BigDecimal(denominador));
    }
}
