package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.ResumenSemanalKpis.Resultado;
import jakarta.mail.BodyPart;
import jakarta.mail.Multipart;
import jakarta.mail.Part;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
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
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-750 · Resumen semanal de KPIs por correo (SCRUM-717) con PostgreSQL real, los usuarios y permisos del Gateway
 * y las metas iniciales (K1: meta 60 %, alerta 50 %; K7: meta 48 h, alerta 72 h). El servidor de correo es un doble.
 *
 * <ul>
 *   <li>Criterio 1: el lunes se envía a cada suscriptor un correo con cada KPI, su semáforo y la variación frente a la
 *       semana anterior.</li>
 *   <li>Criterio 2: quien se da de baja desde el enlace del correo deja de recibirlo.</li>
 *   <li>Criterio 3: si el envío falla y se reintenta, nadie recibe el resumen dos veces.</li>
 * </ul>
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class ResumenSemanalKpisIntegracionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String SUSCRIPCION = "/api/segmentacion/reportes/resumen-semanal/suscripcion";
    private static final String BAJA = "/api/segmentacion/resumen-semanal/baja";
    private static final String PERMISOS_GERENTE = "CLIENTE_CONSULTAR,SEGMENTOS_CONSULTAR,REPORTES_CONSULTAR";
    /** Lunes del envío: resume la semana del 23 al 29/11/2026 y la compara con la del 16 al 22/11. */
    private static final LocalDate LUNES = LocalDate.of(2026, 11, 30);

    @DynamicPropertySource
    static void base(DynamicPropertyRegistry registro) {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("seguridad").locations("filesystem:../api-gateway/src/main/resources/db/migration").load()
                .migrate();
        registro.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registro.add("spring.datasource.username", POSTGRES::getUsername);
        registro.add("spring.datasource.password", POSTGRES::getPassword);
        registro.add("spring.rabbitmq.listener.simple.auto-startup", () -> "false");
        registro.add("crm.alertas.url-crm", () -> "https://crm.example");
    }

    @MockBean
    private FuentesKpis fuentes;

    @MockBean
    private JavaMailSender correo;

    @Autowired
    private ResumenSemanalKpis resumen;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        reset(correo);
        when(correo.createMimeMessage()).thenAnswer(i -> new MimeMessage((Session) null));
        jdbc.execute("TRUNCATE segmentacion.kpi_fotografia, segmentacion.resumen_kpi_envio, "
                + "segmentacion.resumen_kpi_suscripcion");
        jdbc.update("DELETE FROM seguridad.usuario WHERE nombre_usuario LIKE 'prueba.%'");
        usuario("prueba.gerente1", "GERENTE_COMERCIAL", "gerente1@maxiconecta.bo", true);
        usuario("prueba.gerente2", "GERENTE_COMERCIAL", "gerente2@maxiconecta.bo", true);
        usuario("prueba.sincorreo", "GERENTE_COMERCIAL", null, true);
        usuario("prueba.agente", "AGENTE_ATENCION", "agente@maxiconecta.bo", true);
        usuario("prueba.inactivo", "GERENTE_COMERCIAL", "inactivo@maxiconecta.bo", false);
        // K1 sube de 58 % a 62 % (verde, mejora); K7 pasa de 70 h a 80 h (rojo, empeora).
        fotografia(LUNES.minusDays(8), "K1", "58.00");
        fotografia(LUNES.minusDays(1), "K1", "62.00");
        fotografia(LUNES.minusDays(8), "K7", "70.00");
        fotografia(LUNES.minusDays(1), "K7", "80.00");
    }

    // --- Criterio 1: un correo a cada suscriptor con cada KPI, su semáforo y su variación ---

    @Test
    void elLunesCadaSuscriptorRecibeUnCorreoConLosKpisSuSemaforoYSuVariacion() throws Exception {
        suscribir("prueba.gerente1");
        suscribir("prueba.gerente2");

        Resultado resultado = resumen.enviar(LUNES);

        assertThat(resultado).isEqualTo(new Resultado(2, 0, 0));
        List<MimeMessage> enviados = enviados(2);
        assertThat(enviados).extracting(this::destinatario)
                .containsExactly("gerente1@maxiconecta.bo", "gerente2@maxiconecta.bo");
        MimeMessage mensaje = enviados.get(0);
        assertThat(mensaje.getSubject()).isEqualTo("Resumen semanal de KPIs: 23/11 al 29/11/2026");
        String texto = textoPlano(mensaje);
        assertThat(texto).contains("[VERDE] K1", "Valor: 62,0 %", "▲ +4,0 pp (+6,90 %), mejora");
        assertThat(texto).contains("[ROJO] K7", "Valor: 80,0 h", "Rojo: pasa el umbral de alerta",
                "▲ +10,0 h (+14,29 %), empeora");
        assertThat(texto).contains("K5", "Sin datos en el periodo");
        String token = token("prueba.gerente1");
        assertThat(texto).contains("https://crm.example/api/segmentacion/resumen-semanal/baja?token=" + token);
        assertThat(mensaje.getHeader("List-Unsubscribe")[0]).contains(token);
        assertThat(jdbc.queryForList("SELECT estado FROM segmentacion.resumen_kpi_envio", String.class))
                .containsOnly("ENVIADO").hasSize(2);
    }

    @Test
    void soloRecibenLosSuscriptoresActivosConCorreoYConPermisoDeReportes() throws Exception {
        suscribir("prueba.gerente1");
        // Suscripciones que quedaron de antes: un usuario desactivado y uno cuyo rol ya no ve los reportes.
        jdbc.update("INSERT INTO segmentacion.resumen_kpi_suscripcion (usuario, token) VALUES (?, ?), (?, ?)",
                "prueba.inactivo", UUID.randomUUID(), "prueba.agente", UUID.randomUUID());

        assertThat(resumen.enviar(LUNES)).isEqualTo(new Resultado(1, 0, 0));
        assertThat(enviados(1)).extracting(this::destinatario).containsExactly("gerente1@maxiconecta.bo");
    }

    @Test
    void sinSuscriptoresNoSeEnviaNada() {
        assertThat(resumen.enviar(LUNES)).isEqualTo(new Resultado(0, 0, 0));
        verify(correo, never()).send(any(MimeMessage.class));
    }

    @Test
    void elResumenSeIdentificaPorSuLunes() {
        assertThatThrownBy(() -> resumen.enviar(LUNES.minusDays(1))).isInstanceOf(IllegalArgumentException.class);
    }

    // --- Suscripción desde el CRM ---

    @Test
    void elUsuarioConsultaSeSuscribeYSeDaDeBajaDesdeElCrm() throws Exception {
        mvc.perform(conIdentidad(get(SUSCRIPCION), "prueba.gerente1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suscrito").value(false))
                .andExpect(jsonPath("$.correo").value("gerente1@maxiconecta.bo"));
        mvc.perform(conIdentidad(put(SUSCRIPCION), "prueba.gerente1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suscrito").value(true))
                .andExpect(jsonPath("$.suscritaEn").isNotEmpty());
        mvc.perform(conIdentidad(delete(SUSCRIPCION), "prueba.gerente1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.suscrito").value(false))
                .andExpect(jsonPath("$.suscritaEn", nullValue()));
    }

    @Test
    void sinCorreoNoSePuedeSuscribirYSinPermisoDeReportesTampoco() throws Exception {
        mvc.perform(conIdentidad(put(SUSCRIPCION), "prueba.sincorreo"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.mensaje", containsString("no tiene un correo")));
        mvc.perform(put(SUSCRIPCION).header("X-Usuario", "prueba.agente").header("X-Usuario-Permisos",
                "CLIENTE_CONSULTAR")).andExpect(status().isForbidden());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM segmentacion.resumen_kpi_suscripcion", Integer.class))
                .isZero();
    }

    // --- Criterio 2: la baja desde el enlace del correo ---

    @Test
    void abrirElEnlaceSoloPideConfirmacionYConfirmarLoDaDeBaja() throws Exception {
        suscribir("prueba.gerente1");
        suscribir("prueba.gerente2");
        String token = token("prueba.gerente1");

        mvc.perform(get(BAJA).param("token", token))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Darme de baja")));
        assertThat(activa("prueba.gerente1")).isTrue();

        mvc.perform(post(BAJA).param("token", token))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("No recibirá más el resumen semanal")));
        assertThat(activa("prueba.gerente1")).isFalse();

        assertThat(resumen.enviar(LUNES)).isEqualTo(new Resultado(1, 0, 0));
        assertThat(enviados(1)).extracting(this::destinatario).containsExactly("gerente2@maxiconecta.bo");
    }

    @Test
    void laBajaEnUnClicDelClienteDeCorreoTambienFuncionaYRepetirlaNoEsError() throws Exception {
        suscribir("prueba.gerente1");
        String token = token("prueba.gerente1");

        mvc.perform(post(BAJA).param("token", token).param("List-Unsubscribe", "One-Click"))
                .andExpect(status().isOk());
        mvc.perform(post(BAJA).param("token", token)).andExpect(status().isOk());
        assertThat(activa("prueba.gerente1")).isFalse();
    }

    @Test
    void unEnlaceInvalidoNoDaDeBajaANadie() throws Exception {
        suscribir("prueba.gerente1");

        mvc.perform(get(BAJA).param("token", UUID.randomUUID().toString())).andExpect(status().isNotFound());
        mvc.perform(post(BAJA).param("token", UUID.randomUUID().toString())).andExpect(status().isNotFound());
        mvc.perform(post(BAJA).param("token", "no-es-un-token")).andExpect(status().isNotFound());
        mvc.perform(post(BAJA)).andExpect(status().isNotFound());
        assertThat(activa("prueba.gerente1")).isTrue();
    }

    @Test
    void volverASuscribirseConservaElEnlaceDeBaja() throws Exception {
        suscribir("prueba.gerente1");
        String token = token("prueba.gerente1");
        mvc.perform(post(BAJA).param("token", token)).andExpect(status().isOk());

        suscribir("prueba.gerente1");

        assertThat(activa("prueba.gerente1")).isTrue();
        assertThat(token("prueba.gerente1")).isEqualTo(token);
    }

    // --- Criterio 3: reintentar sin duplicar ---

    @Test
    void volverAEjecutarElMismoLunesNoEnviaDeNuevo() throws Exception {
        suscribir("prueba.gerente1");
        suscribir("prueba.gerente2");
        resumen.enviar(LUNES);

        assertThat(resumen.enviar(LUNES)).isEqualTo(new Resultado(0, 2, 0));
        verify(correo, times(2)).send(any(MimeMessage.class));
    }

    @Test
    void siElEnvioFallaElReintentoSoloEnviaLoQueFaltaYSinDuplicar() throws Exception {
        suscribir("prueba.gerente1");
        suscribir("prueba.gerente2");
        // El servidor de correo rechaza el primer intento a gerente1.
        int[] intentosGerente1 = {0};
        doAnswer(i -> {
            MimeMessage mensaje = i.getArgument(0);
            if (destinatario(mensaje).startsWith("gerente1") && intentosGerente1[0]++ == 0) {
                throw new MailSendException("Servidor de correo no disponible");
            }
            return null;
        }).when(correo).send(any(MimeMessage.class));

        assertThat(resumen.enviar(LUNES)).isEqualTo(new Resultado(1, 0, 1));
        assertThat(estado("prueba.gerente1")).isEqualTo("ERROR");
        assertThat(jdbc.queryForObject("SELECT error FROM segmentacion.resumen_kpi_envio WHERE usuario = ?",
                String.class, "prueba.gerente1")).contains("Servidor de correo no disponible");

        assertThat(resumen.enviar(LUNES)).isEqualTo(new Resultado(1, 1, 0));
        assertThat(resumen.enviar(LUNES)).isEqualTo(new Resultado(0, 2, 0));

        List<MimeMessage> intentos = enviados(3);
        assertThat(intentos).extracting(this::destinatario).containsExactly("gerente1@maxiconecta.bo",
                "gerente2@maxiconecta.bo", "gerente1@maxiconecta.bo");
        assertThat(estado("prueba.gerente1")).isEqualTo("ENVIADO");
        assertThat(jdbc.queryForObject("SELECT intentos FROM segmentacion.resumen_kpi_envio WHERE usuario = ?",
                Integer.class, "prueba.gerente1")).isEqualTo(2);
    }

    @Test
    void unEnvioQueOtroProcesoEstaHaciendoNoSeRepiteYUnoAbandonadoSeRetoma() throws Exception {
        suscribir("prueba.gerente1");
        suscribir("prueba.gerente2");
        // gerente1: otra instancia lo reclamó hace un momento; gerente2: el proceso se cayó hace 20 minutos.
        jdbc.update("""
                INSERT INTO segmentacion.resumen_kpi_envio (semana, usuario, correo, estado, reclamado_en) VALUES
                    (?, 'prueba.gerente1', 'gerente1@maxiconecta.bo', 'ENVIANDO', now()),
                    (?, 'prueba.gerente2', 'gerente2@maxiconecta.bo', 'ENVIANDO', now() - interval '20 minutes')
                """, LUNES, LUNES);

        assertThat(resumen.enviar(LUNES)).isEqualTo(new Resultado(1, 1, 0));
        assertThat(enviados(1)).extracting(this::destinatario).containsExactly("gerente2@maxiconecta.bo");
    }

    @Test
    void laSemanaSiguienteSeEnviaDeNuevo() throws Exception {
        suscribir("prueba.gerente1");
        resumen.enviar(LUNES);

        assertThat(resumen.enviar(LUNES.plusWeeks(1))).isEqualTo(new Resultado(1, 0, 0));
        verify(correo, times(2)).send(any(MimeMessage.class));
    }

    // --- Utilidades ---

    private void suscribir(String usuario) throws Exception {
        mvc.perform(conIdentidad(put(SUSCRIPCION), usuario)).andExpect(status().isOk());
    }

    private List<MimeMessage> enviados(int cantidad) {
        ArgumentCaptor<MimeMessage> captor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(correo, times(cantidad)).send(captor.capture());
        return captor.getAllValues();
    }

    private String destinatario(MimeMessage mensaje) {
        try {
            return mensaje.getAllRecipients()[0].toString();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** La parte de texto plano del correo (el HTML va en la alternativa). */
    private static String textoPlano(Part parte) throws Exception {
        Object contenido = parte.getContent();
        if (contenido instanceof String texto) {
            return parte.isMimeType("text/html") ? null : texto;
        }
        if (contenido instanceof Multipart multiparte) {
            for (int i = 0; i < multiparte.getCount(); i++) {
                BodyPart hija = multiparte.getBodyPart(i);
                String texto = textoPlano(hija);
                if (texto != null) {
                    return texto;
                }
            }
        }
        return null;
    }

    private String token(String usuario) {
        return jdbc.queryForObject("SELECT token::text FROM segmentacion.resumen_kpi_suscripcion WHERE usuario = ?",
                String.class, usuario);
    }

    private boolean activa(String usuario) {
        return jdbc.queryForObject("SELECT activa FROM segmentacion.resumen_kpi_suscripcion WHERE usuario = ?",
                Boolean.class, usuario);
    }

    private String estado(String usuario) {
        return jdbc.queryForObject("SELECT estado FROM segmentacion.resumen_kpi_envio WHERE usuario = ?", String.class,
                usuario);
    }

    private void usuario(String nombre, String rol, String correoUsuario, boolean activo) {
        jdbc.update("INSERT INTO seguridad.usuario (nombre_usuario, nombre_completo, password_hash, rol_id, activo, correo) "
                + "SELECT ?, ?, 'x', id, ?, ? FROM seguridad.rol WHERE codigo = ?", nombre, nombre, activo, correoUsuario, rol);
    }

    private void fotografia(LocalDate fecha, String codigo, String valor) {
        jdbc.update("""
                INSERT INTO segmentacion.kpi_fotografia (fecha, codigo, valor, numerador, denominador, sin_datos, motivo,
                       ventana_desde, ventana_hasta)
                VALUES (?, ?, ?, ?, 1, false, NULL, now() - interval '30 days', now())
                """, fecha, codigo, new BigDecimal(valor), new BigDecimal(valor));
    }

    private static MockHttpServletRequestBuilder conIdentidad(MockHttpServletRequestBuilder solicitud, String usuario) {
        return solicitud.header("X-Usuario", usuario).header("X-Usuario-Permisos", PERMISOS_GERENTE);
    }
}
