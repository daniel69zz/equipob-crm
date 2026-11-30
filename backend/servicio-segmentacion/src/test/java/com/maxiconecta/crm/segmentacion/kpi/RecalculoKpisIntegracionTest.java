package com.maxiconecta.crm.segmentacion.kpi;

import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Comportamiento;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Fidelizacion;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Fraccion;
import com.maxiconecta.crm.segmentacion.kpi.FuentesKpis.Interacciones;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** SCRUM-763: PostgreSQL real; solo las fuentes remotas, el reloj y el correo son dobles. */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class RecalculoKpisIntegracionTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");
    private static final String RUTA = "/api/segmentacion/reportes/kpis/recalculo";
    private static final String PERMISOS = "REPORTES_CONSULTAR,KPI_METAS_CONFIGURAR";
    private static final LocalDate HOY = LocalDate.of(2026, 11, 29);
    private static final LocalDate DIA = HOY.minusDays(1);
    // En UTC ya es el 30, pero en La Paz sigue siendo el 29.
    private static final Clock FIJO = Clock.fixed(Instant.parse("2026-11-30T02:00:00Z"), ZoneId.of("UTC"));

    @DynamicPropertySource
    static void base(DynamicPropertyRegistry registro) {
        Flyway.configure().dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .schemas("seguridad").locations("filesystem:../api-gateway/src/main/resources/db/migration").load().migrate();
        registro.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registro.add("spring.datasource.username", POSTGRES::getUsername);
        registro.add("spring.datasource.password", POSTGRES::getPassword);
        registro.add("spring.rabbitmq.listener.simple.auto-startup", () -> "false");
        registro.add("crm.kpis.cron", () -> "-");
    }

    @MockBean FuentesKpis fuentes;
    @MockBean JavaMailSender correo;
    @MockBean Clock reloj;
    @Autowired MockMvc mvc;
    @Autowired JdbcTemplate jdbc;
    @Autowired ProcesoDiarioKpis proceso;
    @Autowired RecalculoKpis recalculo;
    @Autowired FotografiasKpi fotografias;

    @BeforeEach
    void preparar() {
        jdbc.execute("TRUNCATE segmentacion.kpi_fotografia, segmentacion.alerta_kpi CASCADE");
        reset(fuentes, correo);
        when(reloj.withZone(any())).thenAnswer(i -> FIJO.withZone(i.getArgument(0)));
        when(reloj.instant()).thenReturn(FIJO.instant());
        fuentes("70");
    }

    @Test
    void corrigeLaFuenteNoDisponibleSinDuplicarNiTocarOtraFechaYAuditaElCambioReal() throws Exception {
        when(fuentes.comportamiento(any(), any())).thenReturn(Optional.empty());
        proceso.calcularDia(DIA);
        proceso.calcularDia(DIA.minusDays(1));
        var otroDia = fotografias.entre(DIA.minusDays(1), DIA.minusDays(1));
        fuentes("70");
        mvc.perform(admin(post(RUTA)).contentType(MediaType.APPLICATION_JSON).content(cuerpo(DIA)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.fecha").value(DIA.toString()))
                .andExpect(jsonPath("$.kpisCalculados").value(7)).andExpect(jsonPath("$.kpisCambiados").value(4))
                .andExpect(jsonPath("$.codigosCambiados[0]").value("K1"));
        assertThat(fotografias.entre(DIA, DIA)).hasSize(7).allMatch(f -> f.valor() != null);
        assertThat(fotografias.entre(DIA.minusDays(1), DIA.minusDays(1))).isEqualTo(otroDia);
        assertThat(jdbc.queryForMap("SELECT usuario, entidad_id, detalle::jsonb->>'kpisCambiados' AS cambios "
                + "FROM auditoria.evento WHERE operacion = 'KPIS_RECALCULADOS' ORDER BY id DESC LIMIT 1"))
                .containsEntry("usuario", "admin.recalculo").containsEntry("entidad_id", DIA.toString())
                .containsEntry("cambios", "4");
    }

    @Test
    void repetirConLasMismasFuentesCuentaCeroAunquePostgresNormaliceLasEscalasYLaZona() {
        assertThat(recalculo.recalcular(DIA, "admin.recalculo").kpisCambiados()).isEqualTo(7);
        var repetido = recalculo.recalcular(DIA, "admin.recalculo");
        assertThat(repetido.kpisCambiados()).isZero();
        assertThat(repetido.codigosCambiados()).isEmpty();
        assertThat(fotografias.entre(DIA, DIA)).hasSize(7);
        assertThat(jdbc.queryForObject("SELECT detalle::jsonb->>'kpisCambiados' FROM auditoria.evento "
                + "WHERE operacion = 'KPIS_RECALCULADOS' ORDER BY id DESC LIMIT 1", String.class)).isEqualTo("0");
    }

    @ParameterizedTest
    @ValueSource(strings = {"2026-11-30", "2025-11-27", "2026-02-30", "ayer", "", "null"})
    void rechazaFechasInvalidasSinConsultarLasFuentesNiCambiarLaBase(String fecha) throws Exception {
        String valor = fecha.equals("null") ? "null" : "\"" + fecha + "\"";
        long auditorias = auditorias();
        mvc.perform(admin(post(RUTA)).contentType(MediaType.APPLICATION_JSON).content("{\"fecha\":" + valor + "}"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(fuentes, correo);
        assertThat(fotografias.entre(HOY.minusDays(366), HOY)).isEmpty();
        assertThat(auditorias()).isEqualTo(auditorias);
    }

    @Test
    void hoyYElDiaDeHace366DiasSonValidosYLosLimitesUsanLaZonaDelNegocio() throws Exception {
        mvc.perform(admin(get(RUTA))).andExpect(status().isOk())
                .andExpect(jsonPath("$.desde").value(HOY.minusDays(366).toString()))
                .andExpect(jsonPath("$.hasta").value(HOY.toString()))
                .andExpect(jsonPath("$.sugerida").value(DIA.toString()));
        for (LocalDate fecha : List.of(HOY, HOY.minusDays(366))) {
            mvc.perform(admin(post(RUTA)).contentType(MediaType.APPLICATION_JSON).content(cuerpo(fecha)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.kpisCambiados").value(7));
        }
    }

    @Test
    void exigeIdentidadRolAdministradorYLosDosPermisosInclusoAccediendoAlServicio() throws Exception {
        mvc.perform(post(RUTA).contentType(MediaType.APPLICATION_JSON).content(cuerpo(DIA)))
                .andExpect(status().isUnauthorized());
        for (String rol : List.of("GERENTE_COMERCIAL", "AGENTE_ATENCION", "")) {
            mvc.perform(post(RUTA).header("X-Usuario", "alguien").header("X-Usuario-Permisos", PERMISOS).header("X-Usuario-Rol", rol)
                    .contentType(MediaType.APPLICATION_JSON).content(cuerpo(DIA))).andExpect(status().isForbidden());
            mvc.perform(get(RUTA).header("X-Usuario", "alguien").header("X-Usuario-Rol", rol)
                    .header("X-Usuario-Permisos", PERMISOS)).andExpect(status().isForbidden());
        }
        for (String permisos : List.of("REPORTES_CONSULTAR", "KPI_METAS_CONFIGURAR", "")) {
            mvc.perform(post(RUTA).header("X-Usuario", "admin.recalculo").header("X-Usuario-Rol", "ADMINISTRADOR_CRM")
                    .header("X-Usuario-Permisos", permisos).contentType(MediaType.APPLICATION_JSON).content(cuerpo(DIA)))
                    .andExpect(status().isForbidden());
        }
        verifyNoInteractions(fuentes, correo);
    }

    @Test
    void reevaluaAlertasSinDuplicarlasYLasCierraCuandoElKpiSeRecupera() throws Exception {
        jdbc.update("INSERT INTO seguridad.usuario(nombre_usuario, password_hash, nombre_completo, rol_id, correo) "
                + "SELECT 'recalculo.gerente', 'hash', 'Gerente', id, 'gerente@example.test' FROM seguridad.rol "
                + "WHERE codigo = 'GERENTE_COMERCIAL' ON CONFLICT (nombre_usuario) DO NOTHING");
        fuentes("40");
        try {
            recalculo.recalcular(DIA, "admin.recalculo");
            recalculo.recalcular(DIA, "admin.recalculo");
            assertThat(jdbc.queryForObject("SELECT count(*) FROM segmentacion.alerta_kpi WHERE codigo = 'K1'",
                    Integer.class)).isEqualTo(1);
            verify(correo, times(1)).send(any(SimpleMailMessage.class));
            assertThat(jdbc.queryForObject("SELECT correo_destinatarios FROM segmentacion.alerta_kpi WHERE codigo = 'K1'",
                    Integer.class)).isPositive();
            fuentes("70");
            assertThat(recalculo.recalcular(DIA, "admin.recalculo").kpisCambiados()).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT resuelta_fecha FROM segmentacion.alerta_kpi WHERE codigo = 'K1'",
                    LocalDate.class)).isEqualTo(DIA);
        } finally {
            jdbc.update("DELETE FROM seguridad.usuario WHERE nombre_usuario = 'recalculo.gerente'");
        }
    }

    @Test
    void unFalloDeAuditoriaRevierteFotografiasYAlertasSinEnviarCorreos() {
        fuentes("40");
        jdbc.execute("ALTER TABLE auditoria.evento ADD CONSTRAINT prueba_recalculo CHECK (usuario <> 'fallo.recalculo')");
        try {
            assertThatThrownBy(() -> recalculo.recalcular(DIA, "fallo.recalculo"))
                    .isInstanceOf(DataIntegrityViolationException.class);
            assertThat(fotografias.entre(DIA, DIA)).isEmpty();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM segmentacion.alerta_kpi", Integer.class)).isZero();
            verify(correo, never()).send(any(SimpleMailMessage.class));
        } finally {
            jdbc.execute("ALTER TABLE auditoria.evento DROP CONSTRAINT prueba_recalculo");
        }
    }

    @Test
    void dosRecalculosConcurrentesDelMismoDiaConservanSieteFotografiasYComparanEnOrden() throws Exception {
        var ejecutor = Executors.newFixedThreadPool(2);
        var inicio = new CountDownLatch(1);
        try {
            var primero = ejecutor.submit(() -> { inicio.await(); return recalculo.recalcular(DIA, "admin.uno"); });
            var segundo = ejecutor.submit(() -> { inicio.await(); return recalculo.recalcular(DIA, "admin.dos"); });
            inicio.countDown();
            assertThat(List.of(primero.get(30, TimeUnit.SECONDS).kpisCambiados(),
                    segundo.get(30, TimeUnit.SECONDS).kpisCambiados())).containsExactlyInAnyOrder(7, 0);
            assertThat(fotografias.entre(DIA, DIA)).hasSize(7);
        } finally {
            ejecutor.shutdownNow();
        }
    }

    @Test
    void elProcesoNocturnoSigueCalculandoElDiaAnteriorEnLaZonaDelNegocio() {
        proceso.ejecutar();
        assertThat(fotografias.entre(DIA, DIA)).hasSize(7);
        assertThat(fotografias.entre(HOY, HOY)).isEmpty();
    }

    private long auditorias() {
        return jdbc.queryForObject("SELECT count(*) FROM auditoria.evento WHERE operacion = 'KPIS_RECALCULADOS'", Long.class);
    }
    private static MockHttpServletRequestBuilder admin(MockHttpServletRequestBuilder solicitud) {
        return solicitud.header("X-Usuario", "admin.recalculo").header("X-Usuario-Rol", "ADMINISTRADOR_CRM")
                .header("X-Usuario-Permisos", PERMISOS);
    }
    private static String cuerpo(LocalDate fecha) { return "{\"fecha\":\"" + fecha + "\"}"; }
    private void fuentes(String retenidos) {
        when(fuentes.comportamiento(any(), any())).thenReturn(Optional.of(new Comportamiento(
                fraccion(retenidos, "100"), fraccion("9", "60"), fraccion("17500", "50"), fraccion("125000", "48"))));
        when(fuentes.fidelizacion(any(), any())).thenReturn(Optional.of(new Fidelizacion(800, 180)));
        when(fuentes.interacciones(any(), any())).thenReturn(Optional.of(new Interacciones(4, new BigDecimal("150"), 17, 20)));
    }
    private static Fraccion fraccion(String numerador, String denominador) {
        return new Fraccion(new BigDecimal(numerador), new BigDecimal(denominador));
    }
}
