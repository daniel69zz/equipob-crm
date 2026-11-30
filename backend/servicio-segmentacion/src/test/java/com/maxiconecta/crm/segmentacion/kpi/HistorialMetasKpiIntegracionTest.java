package com.maxiconecta.crm.segmentacion.kpi;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.OffsetDateTime;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.greaterThan;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-754 · Historial de cambios de las metas y umbrales de los KPIs (SCRUM-718) con PostgreSQL real: cada cambio
 * queda con el valor anterior, el nuevo, el usuario y la fecha (criterio 1) y el historial de un KPI los devuelve del
 * más reciente al más antiguo, solo de ese KPI (criterio 2).
 *
 * <p>La auditoría es de solo inserción, así que los eventos de una prueba siguen ahí en la siguiente: cada prueba
 * parte de la meta inicial de K1 y K2 y comprueba solo los cambios más recientes.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Testcontainers
class HistorialMetasKpiIntegracionTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private static final String METAS = "/api/segmentacion/reportes/kpis/metas";
    private static final String PERMISOS_ADMIN = "REPORTES_CONSULTAR,KPI_METAS_CONFIGURAR";
    private static final String PERMISOS_SOLO_CONSULTA = "CLIENTE_CONSULTAR,REPORTES_CONSULTAR";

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

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private MockMvc mvc;

    @BeforeEach
    void preparar() {
        jdbc.execute("DELETE FROM segmentacion.kpi_meta");
        jdbc.update("""
                INSERT INTO segmentacion.kpi_meta (codigo, meta, umbral_alerta, actualizado_por) VALUES
                    ('K1', 60, 50, 'sistema'), ('K2', 15, 20, 'sistema')
                """);
    }

    // --- Criterio 1: valor anterior, nuevo, usuario y fecha de cada cambio ---

    @Test
    void cadaCambioQuedaConElValorAnteriorElNuevoElUsuarioYLaFecha() throws Exception {
        OffsetDateTime antes = OffsetDateTime.now().minusSeconds(5);

        cambiar("K1", "65", "55", 1, "gerente");

        mvc.perform(conIdentidad(get(METAS + "/K1/historial"), PERMISOS_SOLO_CONSULTA, "consulta"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].codigo").value("K1"))
                .andExpect(jsonPath("$[0].operacion").value("KPI_META_CONFIGURADA"))
                .andExpect(jsonPath("$[0].usuario").value("gerente"))
                .andExpect(jsonPath("$[0].metaAnterior").value(60))
                .andExpect(jsonPath("$[0].umbralAnterior").value(50))
                .andExpect(jsonPath("$[0].metaNueva").value(65))
                .andExpect(jsonPath("$[0].umbralNuevo").value(55))
                .andExpect(jsonPath("$[0].version").value(2))
                .andExpect(jsonPath("$[0].fecha").value(despuesDe(antes)));
    }

    @Test
    void cambiarSoloElUmbralTambienQuedaRegistrado() throws Exception {
        cambiar("K1", "60", "45", 1, "admin");

        mvc.perform(conIdentidad(get(METAS + "/K1/historial"), PERMISOS_SOLO_CONSULTA, "consulta"))
                .andExpect(jsonPath("$[0].metaAnterior").value(60))
                .andExpect(jsonPath("$[0].metaNueva").value(60))
                .andExpect(jsonPath("$[0].umbralAnterior").value(50))
                .andExpect(jsonPath("$[0].umbralNuevo").value(45))
                .andExpect(jsonPath("$[0].usuario").value("admin"));
    }

    @Test
    void quitarLaMetaQuedaEnElHistorialSinValorNuevo() throws Exception {
        mvc.perform(conIdentidad(delete(METAS + "/K1"), PERMISOS_ADMIN, "admin")).andExpect(status().isOk());

        mvc.perform(conIdentidad(get(METAS + "/K1/historial"), PERMISOS_SOLO_CONSULTA, "consulta"))
                .andExpect(jsonPath("$[0].operacion").value("KPI_META_ELIMINADA"))
                .andExpect(jsonPath("$[0].usuario").value("admin"))
                .andExpect(jsonPath("$[0].metaAnterior").value(60))
                .andExpect(jsonPath("$[0].metaNueva", nullValue()))
                .andExpect(jsonPath("$[0].umbralNuevo", nullValue()))
                .andExpect(jsonPath("$[0].version", nullValue()));
    }

    @Test
    void unCambioRechazadoNoApareceEnElHistorial() throws Exception {
        cambiar("K1", "65", "55", 1, "gerente");
        // Umbral por encima de la meta en un KPI que sube: se rechaza y no se registra.
        mvc.perform(conIdentidad(put(METAS + "/K1"), PERMISOS_ADMIN, "admin").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meta\": 70, \"umbralAlerta\": 80, \"version\": 2}"))
                .andExpect(status().isBadRequest());

        mvc.perform(conIdentidad(get(METAS + "/K1/historial"), PERMISOS_SOLO_CONSULTA, "consulta"))
                .andExpect(jsonPath("$[0].usuario").value("gerente"))
                .andExpect(jsonPath("$[0].metaNueva").value(65));
    }

    // --- Criterio 2: el historial de un KPI, del más reciente al más antiguo ---

    @Test
    void elHistorialVaDelCambioMasRecienteAlMasAntiguo() throws Exception {
        cambiar("K1", "65", "55", 1, "gerente");
        cambiar("K1", "70", "58", 2, "admin");
        cambiar("K1", "68", "57", 3, "gerente");

        mvc.perform(conIdentidad(get(METAS + "/K1/historial"), PERMISOS_SOLO_CONSULTA, "consulta"))
                .andExpect(jsonPath("$.length()", greaterThan(2)))
                .andExpect(jsonPath("$[0].metaAnterior").value(70))
                .andExpect(jsonPath("$[0].metaNueva").value(68))
                .andExpect(jsonPath("$[0].version").value(4))
                .andExpect(jsonPath("$[1].metaAnterior").value(65))
                .andExpect(jsonPath("$[1].metaNueva").value(70))
                .andExpect(jsonPath("$[1].usuario").value("admin"))
                .andExpect(jsonPath("$[2].metaAnterior").value(60))
                .andExpect(jsonPath("$[2].metaNueva").value(65));
    }

    @Test
    void elHistorialDeUnKpiNoTraeLosCambiosDeOtros() throws Exception {
        cambiar("K1", "65", "55", 1, "gerente");
        cambiar("K2", "12", "18", 1, "gerente");

        mvc.perform(conIdentidad(get(METAS + "/K1/historial"), PERMISOS_SOLO_CONSULTA, "consulta"))
                .andExpect(jsonPath("$[*].codigo", everyItem(is("K1"))));
        mvc.perform(conIdentidad(get(METAS + "/K2/historial"), PERMISOS_SOLO_CONSULTA, "consulta"))
                .andExpect(jsonPath("$[0].codigo").value("K2"))
                .andExpect(jsonPath("$[0].metaNueva").value(12))
                .andExpect(jsonPath("$[*].codigo", everyItem(is("K2"))));
    }

    @Test
    void unKpiSinCambiosTieneElHistorialVacio() throws Exception {
        mvc.perform(conIdentidad(get(METAS + "/K5/historial"), PERMISOS_SOLO_CONSULTA, "consulta"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    void elLimiteRecortaElHistorialYElCodigoNoDistingueMayusculas() throws Exception {
        cambiar("K1", "65", "55", 1, "gerente");
        cambiar("K1", "70", "58", 2, "admin");

        mvc.perform(conIdentidad(get(METAS + "/k1/historial").param("limite", "1"), PERMISOS_SOLO_CONSULTA, "consulta"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(1)))
                .andExpect(jsonPath("$[0].codigo").value("K1"))
                .andExpect(jsonPath("$[0].metaNueva").value(70));
    }

    @Test
    void unKpiInexistenteResponde404YUnLimiteFueraDeRango400() throws Exception {
        mvc.perform(conIdentidad(get(METAS + "/K99/historial"), PERMISOS_SOLO_CONSULTA, "consulta"))
                .andExpect(status().isNotFound());
        mvc.perform(conIdentidad(get(METAS + "/K1/historial").param("limite", "0"), PERMISOS_SOLO_CONSULTA, "consulta"))
                .andExpect(status().isBadRequest());
        mvc.perform(conIdentidad(get(METAS + "/K1/historial").param("limite", "501"), PERMISOS_SOLO_CONSULTA,
                        "consulta"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void sinElPermisoDeReportesNoSeVeElHistorial() throws Exception {
        mvc.perform(conIdentidad(get(METAS + "/K1/historial"), "CLIENTE_CONSULTAR", "agente"))
                .andExpect(status().isForbidden());
        mvc.perform(get(METAS + "/K1/historial")).andExpect(status().isUnauthorized());
    }

    private void cambiar(String codigo, String meta, String umbral, int version, String usuario) throws Exception {
        mvc.perform(conIdentidad(put(METAS + "/" + codigo), PERMISOS_ADMIN, usuario)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"meta\": %s, \"umbralAlerta\": %s, \"version\": %d}".formatted(meta, umbral, version)))
                .andExpect(status().isOk());
    }

    private static org.hamcrest.Matcher<String> despuesDe(OffsetDateTime antes) {
        return new org.hamcrest.TypeSafeMatcher<>() {
            @Override
            protected boolean matchesSafely(String fecha) {
                return OffsetDateTime.parse(fecha).isAfter(antes);
            }

            @Override
            public void describeTo(org.hamcrest.Description descripcion) {
                descripcion.appendText("una fecha posterior a " + antes);
            }
        };
    }

    private static MockHttpServletRequestBuilder conIdentidad(MockHttpServletRequestBuilder solicitud, String permisos,
                                                              String usuario) {
        return solicitud.header("X-Usuario", usuario).header("X-Usuario-Permisos", permisos);
    }
}
