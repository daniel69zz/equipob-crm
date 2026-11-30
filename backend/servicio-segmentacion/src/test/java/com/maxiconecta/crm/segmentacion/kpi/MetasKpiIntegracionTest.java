package com.maxiconecta.crm.segmentacion.kpi;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-697 · Metas y semáforo de los KPIs (SCRUM-665) con PostgreSQL real: la meta se guarda con usuario y fecha en
 * la auditoría (criterio 1), un umbral incoherente se rechaza con un mensaje claro y la base también lo impide
 * (criterio 2), la serie de KPIs trae el color del semáforo (criterio 3) y un KPI sin meta queda en gris (criterio 4).
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class MetasKpiIntegracionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String METAS = "/api/segmentacion/reportes/kpis/metas";
    private static final String KPIS = "/api/segmentacion/reportes/kpis";
    private static final String PERMISOS_GERENTE = "CLIENTE_CONSULTAR,SEGMENTOS_CONSULTAR,REPORTES_CONSULTAR,"
            + "KPI_METAS_CONFIGURAR";
    private static final String PERMISOS_SOLO_CONSULTA = "CLIENTE_CONSULTAR,REPORTES_CONSULTAR";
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

    /** No se calcula nada aquí: las fotografías se insertan a mano. */
    @MockBean
    private FuentesKpis fuentes;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        jdbc.execute("TRUNCATE segmentacion.kpi_fotografia");
        jdbc.execute("DELETE FROM segmentacion.kpi_meta");
        jdbc.update("""
                INSERT INTO segmentacion.kpi_meta (codigo, meta, umbral_alerta, actualizado_por) VALUES
                    ('K1', 60, 50, 'sistema'), ('K2', 15, 20, 'sistema'), ('K3', 350, 300, 'sistema'),
                    ('K7', 48, 72, 'sistema')
                """);
    }

    // --- Criterio 1: la meta se guarda con usuario y fecha en la auditoría ---

    @Test
    void registrarLaMetaLaGuardaYDejaUsuarioFechaYValoresEnLaAuditoria() throws Exception {
        OffsetDateTime antes = OffsetDateTime.now().minusSeconds(5);

        mvc.perform(conIdentidad(put(METAS + "/K1"), PERMISOS_GERENTE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meta\": 65, \"umbralAlerta\": 55, \"version\": 1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta").value(65))
                .andExpect(jsonPath("$.umbralAlerta").value(55))
                .andExpect(jsonPath("$.version").value(2))
                .andExpect(jsonPath("$.actualizadoPor").value("gerente"));

        Map<String, Object> evento = jdbc.queryForMap("""
                SELECT usuario, operacion, entidad_id, detalle, ocurrido_en FROM auditoria.evento
                 WHERE entidad = 'KPI_META' ORDER BY id DESC LIMIT 1
                """);
        assertThat(evento).containsEntry("usuario", "gerente").containsEntry("operacion", "KPI_META_CONFIGURADA")
                .containsEntry("entidad_id", "K1");
        assertThat((String) evento.get("detalle")).contains("\"metaAnterior\":60").contains("\"metaNueva\":65");
        assertThat(((java.sql.Timestamp) evento.get("ocurrido_en")).toInstant()).isAfter(antes.toInstant());

        mvc.perform(conIdentidad(get(METAS + "/historial"), PERMISOS_SOLO_CONSULTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].codigo").value("K1"))
                .andExpect(jsonPath("$[0].usuario").value("gerente"))
                .andExpect(jsonPath("$[0].metaAnterior").value(60))
                .andExpect(jsonPath("$[0].metaNueva").value(65));
    }

    @Test
    void unaMetaNuevaParaUnKpiSinMetaSeCrea() throws Exception {
        mvc.perform(conIdentidad(put(METAS + "/K5"), PERMISOS_GERENTE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meta\": 25, \"umbralAlerta\": 15}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.version").value(1));
    }

    // --- Criterio 2: un umbral incoherente se rechaza con un mensaje claro ---

    @Test
    void unaAlertaPorEncimaDeLaMetaEnUnKpiQueSubeSeRechazaYNoCambiaNada() throws Exception {
        int eventos = eventosDeMetas();

        mvc.perform(conIdentidad(put(METAS + "/K1"), PERMISOS_GERENTE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meta\": 60, \"umbralAlerta\": 70}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje", containsString("mejora cuando sube")))
                .andExpect(jsonPath("$.mensaje", containsString("debe ser menor que la meta")));

        assertThat(jdbc.queryForObject("SELECT umbral_alerta FROM segmentacion.kpi_meta WHERE codigo = 'K1'",
                BigDecimal.class)).isEqualByComparingTo("50");
        assertThat(eventosDeMetas()).isEqualTo(eventos);
    }

    @Test
    void unaAlertaPorDebajoDeLaMetaEnUnKpiQueBajaSeRechaza() throws Exception {
        mvc.perform(conIdentidad(put(METAS + "/K7"), PERMISOS_GERENTE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meta\": 48, \"umbralAlerta\": 24}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.mensaje", containsString("debe ser mayor que la meta")));
    }

    @Test
    void laBaseTambienRechazaUnUmbralIncoherente() {
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE segmentacion.kpi_meta SET umbral_alerta = 70 WHERE codigo = 'K1'"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("debe ser menor que la meta");
        assertThatThrownBy(() -> jdbc.update(
                "UPDATE segmentacion.kpi_meta SET meta = 120, umbral_alerta = 90 WHERE codigo = 'K1'"))
                .isInstanceOf(DataAccessException.class).hasMessageContaining("100");
    }

    @Test
    void unKpiInexistenteResponde404YUnaVersionViejaResponde409() throws Exception {
        mvc.perform(conIdentidad(put(METAS + "/K9"), PERMISOS_GERENTE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meta\": 10, \"umbralAlerta\": 5}"))
                .andExpect(status().isNotFound());
        mvc.perform(conIdentidad(put(METAS + "/K1"), PERMISOS_GERENTE).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meta\": 65, \"umbralAlerta\": 55, \"version\": 7}"))
                .andExpect(status().isConflict());
    }

    @Test
    void sinElPermisoDeMetasSoloSeConsultan() throws Exception {
        mvc.perform(conIdentidad(get(METAS), PERMISOS_SOLO_CONSULTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(7)));
        mvc.perform(conIdentidad(put(METAS + "/K1"), PERMISOS_SOLO_CONSULTA).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meta\": 65, \"umbralAlerta\": 55}"))
                .andExpect(status().isForbidden());
        mvc.perform(conIdentidad(delete(METAS + "/K1"), PERMISOS_SOLO_CONSULTA)).andExpect(status().isForbidden());
        mvc.perform(put(METAS + "/K1").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized());
    }

    // --- Criterios 3 y 4: semáforo en la serie de KPIs; sin meta, gris ---

    @Test
    void laSerieDeKpisTraeElSemaforoDeCadaKpiSegunSuMeta() throws Exception {
        fotografia("K1", "62.00");   // sube, meta 60 -> verde
        fotografia("K2", "18.00");   // baja, meta 15, alerta 20 -> amarillo
        fotografia("K3", "280.00");  // sube, alerta 300 -> rojo
        fotografia("K4", "2600.00"); // sin meta -> gris
        fotografiaSinDatos("K7");    // con meta pero sin datos -> gris

        mvc.perform(conIdentidad(get(KPIS).param("desde", DIA.toString()).param("hasta", DIA.toString()),
                        PERMISOS_SOLO_CONSULTA))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kpis[0].semaforo.color").value("VERDE"))
                .andExpect(jsonPath("$.kpis[0].semaforo.meta").value(60))
                .andExpect(jsonPath("$.kpis[0].semaforo.umbralAlerta").value(50))
                .andExpect(jsonPath("$.kpis[1].semaforo.color").value("AMARILLO"))
                .andExpect(jsonPath("$.kpis[2].semaforo.color").value("ROJO"))
                .andExpect(jsonPath("$.kpis[3].semaforo.color").value("GRIS"))
                .andExpect(jsonPath("$.kpis[3].semaforo.motivo").value("SIN_META"))
                .andExpect(jsonPath("$.kpis[3].semaforo.valor").value(2600.00))
                .andExpect(jsonPath("$.kpis[6].semaforo.color").value("GRIS"))
                .andExpect(jsonPath("$.kpis[6].semaforo.motivo").value("SIN_DATOS"));
    }

    @Test
    void quitarLaMetaDejaElKpiEnGrisYQuedaAuditado() throws Exception {
        fotografia("K1", "62.00");

        mvc.perform(conIdentidad(delete(METAS + "/K1"), PERMISOS_GERENTE))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta", nullValue()));

        mvc.perform(conIdentidad(get(KPIS).param("desde", DIA.toString()).param("hasta", DIA.toString()),
                        PERMISOS_SOLO_CONSULTA))
                .andExpect(jsonPath("$.kpis[0].semaforo.color").value("GRIS"))
                .andExpect(jsonPath("$.kpis[0].semaforo.motivo").value("SIN_META"));
        assertThat(jdbc.queryForList("SELECT operacion FROM auditoria.evento WHERE entidad = 'KPI_META'", String.class))
                .contains("KPI_META_ELIMINADA");
        mvc.perform(conIdentidad(delete(METAS + "/K1"), PERMISOS_GERENTE)).andExpect(status().isNotFound());
    }

    private void fotografia(String codigo, String valor) {
        jdbc.update("""
                INSERT INTO segmentacion.kpi_fotografia (fecha, codigo, valor, numerador, denominador, sin_datos, motivo,
                       ventana_desde, ventana_hasta)
                VALUES (?, ?, ?, ?, 1, false, NULL, now() - interval '30 days', now())
                """, DIA, codigo, new BigDecimal(valor), new BigDecimal(valor));
    }

    private void fotografiaSinDatos(String codigo) {
        jdbc.update("""
                INSERT INTO segmentacion.kpi_fotografia (fecha, codigo, valor, numerador, denominador, sin_datos, motivo,
                       ventana_desde, ventana_hasta)
                VALUES (?, ?, NULL, 0, 0, true, 'SIN_DATOS', now() - interval '30 days', now())
                """, DIA, codigo);
    }

    private int eventosDeMetas() {
        return jdbc.queryForObject("SELECT count(*) FROM auditoria.evento WHERE entidad = 'KPI_META'", Integer.class);
    }

    private static MockHttpServletRequestBuilder conIdentidad(MockHttpServletRequestBuilder solicitud, String permisos) {
        return solicitud.header("X-Usuario", "gerente").header("X-Usuario-Permisos", permisos);
    }
}
