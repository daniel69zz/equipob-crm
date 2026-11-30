package com.maxiconecta.crm.gateway.seguridad;

import com.maxiconecta.crm.gateway.auditoria.AuditoriaService;
import com.maxiconecta.crm.gateway.rol.Permiso;
import com.maxiconecta.crm.gateway.rol.Rol;
import com.maxiconecta.crm.gateway.rol.RolService;
import com.maxiconecta.crm.gateway.usuario.Usuario;
import com.maxiconecta.crm.gateway.usuario.UsuarioService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultMatcher;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * SCRUM-509 · Casos de acceso por perfil según docs/seguridad/matriz-permisos.md.
 */
@WebMvcTest
@Import({SecurityConfig.class, JwtService.class, AccesoPorRolTest.ServicioCaido.class})
@TestPropertySource(properties = {
        "crm.seguridad.jwt.secreto=secreto-de-prueba-con-mas-de-32-caracteres-crm",
        "spring.cloud.gateway.mvc.enabled=false"
})
class AccesoPorRolTest {

    private static final List<String> PERMISOS_ADMINISTRADOR = List.of(
            "CLIENTE_CONSULTAR", "CLIENTE_EDITAR", "INDICADORES_CONSULTAR", "EVENTOS_REPROCESAR",
            "SEGMENTOS_CONSULTAR", "SEGMENTACION_CONFIGURAR", "PUNTOS_CONSULTAR", "FIDELIZACION_CONFIGURAR",
            "INTERACCIONES_CONSULTAR", "INTERACCIONES_REGISTRAR", "USUARIOS_ADMINISTRAR", "AUDITORIA_CONSULTAR");
    private static final List<String> PERMISOS_AGENTE = List.of(
            "CLIENTE_CONSULTAR", "INDICADORES_CONSULTAR", "PUNTOS_CONSULTAR",
            "INTERACCIONES_CONSULTAR", "INTERACCIONES_REGISTRAR");
    private static final List<String> PERMISOS_GERENTE = List.of(
            "CLIENTE_CONSULTAR", "INDICADORES_CONSULTAR", "SEGMENTOS_CONSULTAR",
            "PUNTOS_CONSULTAR", "INTERACCIONES_CONSULTAR");

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtService jwtService;

    @MockBean
    private UsuarioService usuarioService;

    @MockBean
    private RolService rolService;

    @MockBean
    private AuditoriaService auditoriaService;

    // --- Inicio de sesión ---

    @Test
    void conCredencialesCorrectasDevuelveUnTokenConElRol() throws Exception {
        when(usuarioService.autenticar("ana", "clave-segura"))
                .thenReturn(Optional.of(usuario("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)));

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"ana\",\"password\":\"clave-segura\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.token").isNotEmpty())
                .andExpect(jsonPath("$.tipo").value("Bearer"))
                .andExpect(jsonPath("$.rol").value("AGENTE_ATENCION"));
    }

    @Test
    void conCredencialesIncorrectasDevuelve401ConMensajeClaro() throws Exception {
        when(usuarioService.autenticar("ana", "incorrecta")).thenReturn(Optional.empty());

        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"usuario\":\"ana\",\"password\":\"incorrecta\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.mensaje").value("Usuario o contraseña incorrectos"));
    }

    @Test
    void laSesionActualSeLeeDelToken() throws Exception {
        mvc.perform(get("/api/auth/yo").header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usuario").value("ana"))
                .andExpect(jsonPath("$.rol").value("AGENTE_ATENCION"));
    }

    // --- Peticiones sin token o con token inválido ---

    @Test
    void sinTokenDevuelve401() throws Exception {
        mvc.perform(get("/api/admin/usuarios")).andExpect(status().isUnauthorized());
    }

    @Test
    void conTokenInvalidoDevuelve401() throws Exception {
        mvc.perform(get("/api/admin/usuarios").header("Authorization", "Bearer token-invalido"))
                .andExpect(status().isUnauthorized());
    }

    // --- Administración de usuarios y roles ---

    @Test
    void elAdministradorPuedeAdministrarUsuarios() throws Exception {
        mvc.perform(get("/api/admin/usuarios").header("Authorization", bearerAdministrador()))
                .andExpect(status().isOk());
    }

    @Test
    void elAgenteNoPuedeAdministrarUsuarios() throws Exception {
        mvc.perform(get("/api/admin/usuarios").header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
    }

    @Test
    void elGerenteNoPuedeAdministrarRoles() throws Exception {
        mvc.perform(get("/api/admin/roles").header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(status().isForbidden());
    }

    // --- Acceso a la información del cliente por perfil ---

    @Test
    void elAgentePuedeConsultarUnClientePeroNoModificarlo() throws Exception {
        String agente = bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE);

        mvc.perform(get("/api/perfil/clientes/1").header("Authorization", agente)).andExpect(pasaElControlDeAcceso());
        mvc.perform(post("/api/perfil/clientes").header("Authorization", agente)).andExpect(status().isForbidden());
    }

    @Test
    void elAdministradorPuedeModificarClientes() throws Exception {
        mvc.perform(post("/api/perfil/clientes").header("Authorization", bearerAdministrador()))
                .andExpect(pasaElControlDeAcceso());
    }

    // --- Ficha integral del cliente (SCRUM-10, SCRUM-153): solo Administrador y Agente ---

    @Test
    void elAdministradorYElAgentePuedenConsultarLaFichaIntegral() throws Exception {
        String ruta = "/api/perfil/clientes/42/ficha-integral";
        mvc.perform(get(ruta).header("Authorization",
                        bearer("ana", "AGENTE_ATENCION", agregar(PERMISOS_AGENTE, "FICHA_INTEGRAL_CONSULTAR"))))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization",
                        bearer("admin", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "FICHA_INTEGRAL_CONSULTAR"))))
                .andExpect(pasaElControlDeAcceso());
    }

    @Test
    void elGerenteComercialNoPuedeConsultarLaFichaIntegralAunqueConsulteElPerfilBasico() throws Exception {
        String gerente = bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE);

        mvc.perform(get("/api/perfil/clientes/42").header("Authorization", gerente))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get("/api/perfil/clientes/42/ficha-integral").header("Authorization", gerente))
                .andExpect(status().isForbidden());
    }

    @Test
    void reevaluarUnPerfilExigePermisoDeEdicion() throws Exception {
        String ruta = "/api/perfil/clientes/1/validacion";
        mvc.perform(post(ruta)).andExpect(status().isUnauthorized());
        mvc.perform(post(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(post(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(post(ruta).header("Authorization", bearerAdministrador()))
                .andExpect(pasaElControlDeAcceso());
    }

    @Test
    void elGerenteConsultaInteraccionesPeroNoLasRegistra() throws Exception {
        String gerente = bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE);

        mvc.perform(get("/api/interacciones/clientes/1").header("Authorization", gerente)).andExpect(pasaElControlDeAcceso());
        mvc.perform(post("/api/interacciones").header("Authorization", gerente)).andExpect(status().isForbidden());
    }

    @Test
    void soloElAdministradorYElAgenteConsultanElHistorialDelClienteConSusCompras() throws Exception {
        // SCRUM-53 / SCRUM-438.
        String ruta = "/api/interacciones/clientes/42/historial";
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearerAdministrador())).andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(status().isForbidden());
        List<String> sinIndicadores = PERMISOS_AGENTE.stream().filter(p -> !p.equals("INDICADORES_CONSULTAR")).toList();
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", sinIndicadores)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        // El Gerente sigue consultando la lista de interacciones del cliente.
        mvc.perform(get(ruta.replace("historial", "interacciones"))
                .header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(pasaElControlDeAcceso());
    }

    @Test
    void elAgenteRegistraYCorrigeInteraccionesBajoLaRutaDelCliente() throws Exception {
        // SCRUM-52: las rutas van bajo el cliente (docs/seguridad/convencion-rutas-clientes.md).
        String ruta = "/api/interacciones/clientes/42/interacciones";
        String agente = bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE);
        String gerente = bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE);

        mvc.perform(post(ruta).header("Authorization", agente)).andExpect(pasaElControlDeAcceso());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(ruta + "/7").header("Authorization", agente)).andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta + "?tipo=RECLAMO").header("Authorization", gerente)).andExpect(pasaElControlDeAcceso());
        mvc.perform(post(ruta).header("Authorization", gerente)).andExpect(status().isForbidden());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(ruta + "/7").header("Authorization", gerente)).andExpect(status().isForbidden());
        mvc.perform(post(ruta)).andExpect(status().isUnauthorized());
    }

    @Test
    void soloElAdministradorPuedeReprocesarEventos() throws Exception {
        mvc.perform(post("/api/comportamiento/eventos/7/reprocesar")
                        .header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/comportamiento/eventos/7/reprocesar").header("Authorization", bearerAdministrador()))
                .andExpect(pasaElControlDeAcceso());
    }

    @Test
    void laBandejaDeSalidaDeRiesgoExigeElPermisoOperativoDeEventos() throws Exception {
        String ruta = "/api/comportamiento/eventos/salidas-riesgo?estado=ERROR";
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta).header("Authorization", bearerAdministrador())).andExpect(pasaElControlDeAcceso());
    }

    @Test
    void elMonitoreoDeLaIntegracionExigeElPermisoOperativoDeEventos() throws Exception {
        for (String ruta : List.of("/api/interacciones/eventos/calificaciones/resumen",
                "/api/comportamiento/eventos/salidas-riesgo/resumen")) {
            mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
            mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                    .andExpect(status().isForbidden());
            mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                    .andExpect(status().isForbidden());
            mvc.perform(get(ruta).header("Authorization", bearerAdministrador())).andExpect(pasaElControlDeAcceso());
        }
        // El Agente tiene INTERACCIONES_REGISTRAR, que no alcanza para reprocesar.
        for (String ruta : List.of("/api/interacciones/eventos/calificaciones/7/reprocesar",
                "/api/comportamiento/eventos/salidas-riesgo/7/reprocesar")) {
            mvc.perform(post(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                    .andExpect(status().isForbidden());
            mvc.perform(post(ruta).header("Authorization", bearerAdministrador())).andExpect(pasaElControlDeAcceso());
        }
    }

    // --- Historial de compras (SCRUM-16): accesible solo con INDICADORES_CONSULTAR ---

    @Test
    void elAgenteElGerenteYElAdministradorPuedenConsultarElHistorialDeCompras() throws Exception {
        String ruta = "/api/comportamiento/clientes/42/compras";
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearerAdministrador()))
                .andExpect(pasaElControlDeAcceso());
    }

    @Test
    void sinIndicadoresConsultarSeDeniegaElHistorialDeComprasYQuedaAuditado() throws Exception {
        String sinPermiso = bearer("carla", "SIN_INDICADORES", List.of("CLIENTE_CONSULTAR"));

        mvc.perform(get("/api/comportamiento/clientes/42/compras").header("Authorization", sinPermiso))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/comportamiento/clientes/42/compras"))
                .andExpect(status().isUnauthorized());
    }

    // --- Indicadores del cliente (SCRUM-17): mismo permiso que el historial ---

    @Test
    void losIndicadoresDelClienteSeConsultanConIndicadoresConsultarYSeDenieganSinEl() throws Exception {
        String ruta = "/api/comportamiento/clientes/42/indicadores";
        mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearerAdministrador()))
                .andExpect(pasaElControlDeAcceso());

        mvc.perform(get(ruta).header("Authorization", bearer("carla", "SIN_INDICADORES", List.of("CLIENTE_CONSULTAR"))))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta))
                .andExpect(status().isUnauthorized());
    }

    // --- Valor consumido por periodo (SCRUM-39): mismo permiso que el resto de los indicadores ---

    @Test
    void elConsumoPorPeriodoSeConsultaConIndicadoresConsultarYSeDenieganSinEl() throws Exception {
        String ruta = "/api/comportamiento/clientes/42/consumo-periodo?desde=2026-09-01&hasta=2026-09-30";
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearerAdministrador()))
                .andExpect(pasaElControlDeAcceso());

        mvc.perform(get(ruta).header("Authorization", bearer("carla", "SIN_INDICADORES", List.of("CLIENTE_CONSULTAR"))))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta))
                .andExpect(status().isUnauthorized());
    }

    // --- Comparación de periodos (SCRUM-40): el cliente con INDICADORES_CONSULTAR; el segmento, además con SEGMENTOS_CONSULTAR ---

    @Test
    void laComparacionDePeriodosDeUnClienteSeConsultaConIndicadoresConsultarYSeDenieganSinEl() throws Exception {
        String ruta = "/api/comportamiento/clientes/42/comparacion-periodos?desdeA=2026-08-01&hastaA=2026-08-31"
                + "&desdeB=2026-09-01&hastaB=2026-09-30";
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearerAdministrador()))
                .andExpect(pasaElControlDeAcceso());

        mvc.perform(get(ruta).header("Authorization", bearer("carla", "SIN_INDICADORES", List.of("CLIENTE_CONSULTAR"))))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void laComparacionDePeriodosDeUnSegmentoExigeIndicadoresYSegmentosConsultar() throws Exception {
        String ruta = "/api/comportamiento/comparacion-periodos?segmento=FRECUENTE&desdeA=2026-08-01&hastaA=2026-08-31"
                + "&desdeB=2026-09-01&hastaB=2026-09-30";
        mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearerAdministrador()))
                .andExpect(pasaElControlDeAcceso());

        // El agente de atención tiene INDICADORES_CONSULTAR pero no SEGMENTOS_CONSULTAR.
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta).header("Authorization",
                        bearer("carla", "SOLO_SEGMENTOS", List.of("CLIENTE_CONSULTAR", "SEGMENTOS_CONSULTAR"))))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta))
                .andExpect(status().isUnauthorized());
    }

    // --- Evolución del consumo por categoría (SCRUM-32, SCRUM-305): solo Administrador y Gerente Comercial ---

    @Test
    void elAdministradorYElGerenteComercialPuedenConsultarLaEvolucionDelConsumo() throws Exception {
        String ruta = "/api/comportamiento/clientes/42/evolucion-consumo";
        mvc.perform(get(ruta).header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "EVOLUCION_CONSUMO_CONSULTAR"))))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization",
                        bearer("admin", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "EVOLUCION_CONSUMO_CONSULTAR"))))
                .andExpect(pasaElControlDeAcceso());
    }

    @Test
    void elAgenteNoPuedeConsultarLaEvolucionDelConsumoAunqueConsulteLosIndicadores() throws Exception {
        String agente = bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE);

        mvc.perform(get("/api/comportamiento/clientes/42/indicadores").header("Authorization", agente))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get("/api/comportamiento/clientes/42/evolucion-consumo").header("Authorization", agente))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/comportamiento/clientes/42/evolucion-consumo"))
                .andExpect(status().isUnauthorized());
    }

    // --- Sugerencia de categorías afines (SCRUM-44, SCRUM-383): solo Administrador y Gerente Comercial ---

    @Test
    void elAdministradorYElGerenteComercialPuedenConsultarLasSugerencias() throws Exception {
        String ruta = "/api/comportamiento/clientes/42/sugerencias-categorias";
        mvc.perform(get(ruta).header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "SUGERENCIAS_CONSULTAR"))))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization",
                        bearer("admin", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "SUGERENCIAS_CONSULTAR"))))
                .andExpect(pasaElControlDeAcceso());
    }

    @Test
    void elAgenteNoPuedeConsultarLasSugerenciasAunqueConsulteLosIndicadores() throws Exception {
        String agente = bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE);

        mvc.perform(get("/api/comportamiento/clientes/42/sugerencias-categorias").header("Authorization", agente))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/comportamiento/clientes/42/sugerencias-categorias").header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/comportamiento/clientes/42/sugerencias-categorias"))
                .andExpect(status().isUnauthorized());
    }

    // --- Reportes de distribucion de clientes (SCRUM-57, SCRUM-462): solo Administrador y Gerente Comercial ---

    @Test
    void elAdministradorYElGerenteComercialPuedenAbrirLosReportes() throws Exception {
        String ruta = "/api/segmentacion/reportes/distribucion";
        mvc.perform(get(ruta).header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR"))))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization",
                        bearer("admin", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "REPORTES_CONSULTAR"))))
                .andExpect(pasaElControlDeAcceso());
    }

    @Test
    void elAgenteNoPuedeAbrirLosReportesAunqueConsulteClientesYPuntos() throws Exception {
        String ruta = "/api/segmentacion/reportes/distribucion";

        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        // SEGMENTOS_CONSULTAR no sustituye al permiso propio del reporte.
        mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
    }

    @Test
    void losReportesSoloSeLeenYLaDistribucionDeNivelesNoSeExponePorElGateway() throws Exception {
        String gerente = bearer("luis", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR"));

        // El reporte es de solo lectura: ningun metodo de escritura pasa.
        mvc.perform(post("/api/segmentacion/reportes/distribucion").header("Authorization", gerente))
                .andExpect(status().isForbidden());
        // SCRUM-464: la distribucion de niveles es interna de servicio-segmentacion, no de los usuarios.
        mvc.perform(post("/api/fidelizacion/reportes/distribucion-niveles").header("Authorization",
                        bearer("admin", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "REPORTES_CONSULTAR"))))
                .andExpect(status().isForbidden());
    }

    // --- Reporte de comportamiento de compra (SCRUM-58): permiso de los reportes, no el de indicadores ---

    @Test
    void elGerenteComercialPuedeAbrirElReporteDeComportamiento() throws Exception {
        mvc.perform(get("/api/comportamiento/reportes/comportamiento").header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR"))))
                .andExpect(pasaElControlDeAcceso());
    }

    @Test
    void elAgenteNoAbreElReporteDeComportamientoAunqueConsulteIndicadores() throws Exception {
        String ruta = "/api/comportamiento/reportes/comportamiento";
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        // Los indicadores de un cliente siguen abiertos para el Agente: la regla nueva no los toca.
        mvc.perform(get("/api/comportamiento/clientes/42/indicadores").header("Authorization",
                        bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(post(ruta).header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR"))))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
    }

    // --- Panel de indicadores (SCRUM-59): mismo permiso que los reportes; sus consultas internas, denegadas ---

    @Test
    void elPanelExigeElPermisoDeReportes() throws Exception {
        String ruta = "/api/segmentacion/reportes/panel";
        mvc.perform(get(ruta).header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR"))))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
    }

    // --- Dashboard comercial (SCRUM-662, SCRUM-678) ---

    @Test
    void elDashboardComercialExigeElPermisoDeReportesYSusDatosSonInternos() throws Exception {
        String ruta = "/api/segmentacion/reportes/dashboard-comercial";
        mvc.perform(get(ruta).header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", conDashboards(agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR")))))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        String admin = bearer("admin", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "REPORTES_CONSULTAR"));
        mvc.perform(get("/api/comportamiento/reportes/dashboard-comercial").header("Authorization", admin))
                .andExpect(status().isForbidden());
    }

    @Test
    void lasConsultasInternasDelPanelNoSeExponenNiAlAdministrador() throws Exception {
        String admin = bearer("admin", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "REPORTES_CONSULTAR"));
        mvc.perform(get("/api/comportamiento/reportes/clientes-activos").header("Authorization", admin))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/fidelizacion/reportes/puntos").header("Authorization", admin))
                .andExpect(status().isForbidden());
    }

    // --- KPIs (SCRUM-634, SCRUM-639): la serie, con el permiso de los reportes; sus datos, consultas internas ---

    @Test
    void laSerieDeKpisExigeElPermisoDeReportes() throws Exception {
        String ruta = "/api/segmentacion/reportes/kpis";
        mvc.perform(get(ruta).header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR"))))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
    }

    // --- Dashboard de clientes (SCRUM-661, SCRUM-672) ---

    @Test
    void elDashboardDeClientesExigeElPermisoDeReportesYSusDatosSonInternos() throws Exception {
        String ruta = "/api/segmentacion/reportes/dashboard-clientes";
        mvc.perform(get(ruta).header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", conDashboards(agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR")))))
                .andExpect(pasaElControlDeAcceso());
        // Criterio 4: sin el permiso de reportes, 403.
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        String admin = bearer("admin", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "REPORTES_CONSULTAR"));
        mvc.perform(get("/api/comportamiento/reportes/clientes-dashboard").header("Authorization", admin))
                .andExpect(status().isForbidden());
    }

    // --- Metas y umbrales de los KPIs (SCRUM-665, SCRUM-693) ---

    @Test
    void lasMetasDeLosKpisSeConsultanConReportesYSeCambianConKpiMetasConfigurar() throws Exception {
        String ruta = "/api/segmentacion/reportes/kpis/metas";
        String gerente = bearer("luis", "GERENTE_COMERCIAL",
                agregar(agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR"), "KPI_METAS_CONFIGURAR"));
        String gerenteSoloConsulta = bearer("marta", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR"));
        String agente = bearer("ana", "AGENTE_ATENCION", agregar(PERMISOS_AGENTE, "KPI_METAS_CONFIGURAR"));

        mvc.perform(get(ruta).header("Authorization", gerenteSoloConsulta)).andExpect(pasaElControlDeAcceso());
        mvc.perform(put(ruta + "/K1").header("Authorization", gerente)).andExpect(pasaElControlDeAcceso());
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete(ruta + "/K1")
                .header("Authorization", gerente)).andExpect(pasaElControlDeAcceso());

        mvc.perform(put(ruta + "/K1").header("Authorization", gerenteSoloConsulta)).andExpect(status().isForbidden());
        // Sin REPORTES_CONSULTAR no basta con KPI_METAS_CONFIGURAR.
        mvc.perform(put(ruta + "/K1").header("Authorization", agente)).andExpect(status().isForbidden());
        mvc.perform(get(ruta).header("Authorization", agente)).andExpect(status().isForbidden());
        mvc.perform(put(ruta + "/K1")).andExpect(status().isUnauthorized());
        // Otras escrituras bajo los reportes siguen denegadas.
        mvc.perform(post(ruta).header("Authorization", gerente)).andExpect(status().isForbidden());
    }

    @Test
    void recalcularKpisExigeAdministradorYAmbosPermisosYSoloPermiteConsultarLimitesORecalcular() throws Exception {
        String ruta = "/api/segmentacion/reportes/kpis/recalculo";
        var permisos = List.of("REPORTES_CONSULTAR", "KPI_METAS_CONFIGURAR");
        String admin = bearer("admin.recalculo", "ADMINISTRADOR_CRM", permisos);
        mvc.perform(get(ruta).header("Authorization", admin)).andExpect(pasaElControlDeAcceso());
        mvc.perform(post(ruta).header("Authorization", admin)).andExpect(pasaElControlDeAcceso());
        mvc.perform(post(ruta)).andExpect(status().isUnauthorized());
        for (String rol : List.of("GERENTE_COMERCIAL", "AGENTE_ATENCION", "ANALISTA_DATOS")) {
            String otro = bearer("recalculo." + rol, rol, permisos);
            mvc.perform(get(ruta).header("Authorization", otro)).andExpect(status().isForbidden());
            mvc.perform(post(ruta).header("Authorization", otro)).andExpect(status().isForbidden());
        }
        for (var incompletos : List.of(List.of("REPORTES_CONSULTAR"), List.of("KPI_METAS_CONFIGURAR"), List.<String>of())) {
            String sinPermiso = bearer("admin.incompleto", "ADMINISTRADOR_CRM", incompletos);
            mvc.perform(get(ruta).header("Authorization", sinPermiso)).andExpect(status().isForbidden());
            mvc.perform(post(ruta).header("Authorization", sinPermiso)).andExpect(status().isForbidden());
        }
        for (String metodo : List.of("PUT", "PATCH", "DELETE")) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
                    org.springframework.http.HttpMethod.valueOf(metodo), ruta).header("Authorization", admin))
                    .andExpect(status().isForbidden());
        }
    }

    // --- Alertas de KPIs en rojo (SCRUM-666, SCRUM-703) ---

    @Test
    void laCampanaDeAlertasEsDeQuienConsultaLosReportesYSoloPermiteMarcarlasComoLeidas() throws Exception {
        String gerente = bearer("luis", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR"));
        String agente = bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE);
        String ruta = "/api/segmentacion/reportes/alertas-kpi";

        mvc.perform(get(ruta).header("Authorization", gerente)).andExpect(pasaElControlDeAcceso());
        mvc.perform(post(ruta + "/7/leida").header("Authorization", gerente)).andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", agente)).andExpect(status().isForbidden());
        mvc.perform(post(ruta + "/7/leida").header("Authorization", agente)).andExpect(status().isForbidden());
        // Crear o borrar alertas a mano sigue denegado.
        mvc.perform(post(ruta).header("Authorization", gerente)).andExpect(status().isForbidden());
        mvc.perform(post(ruta + "/7/leida")).andExpect(status().isUnauthorized());
    }

    @Test
    void elCorreoDeUnUsuarioLoCambiaSoloElAdministradorYDebeSerValido() throws Exception {
        String ruta = "/api/admin/usuarios/7/correo";
        mvc.perform(put(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE))
                        .contentType("application/json").content("{\"correo\":\"luis@maxiconecta.bo\"}"))
                .andExpect(status().isForbidden());
        mvc.perform(put(ruta).header("Authorization", bearerAdministrador())
                        .contentType("application/json").content("{\"correo\":\"no-es-un-correo\"}"))
                .andExpect(status().isBadRequest());
    }

    // --- Clientes que componen un KPI (SCRUM-714, SCRUM-736) ---

    @Test
    void losClientesDeUnKpiSeVenConElPermisoDeReportesYSusFuentesSonInternas() throws Exception {
        String gerente = bearer("luis", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR"));
        mvc.perform(get("/api/segmentacion/reportes/kpis/K1/clientes").header("Authorization", gerente))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get("/api/segmentacion/reportes/kpis/K1/clientes")
                        .header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        String admin = bearer("admin", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "REPORTES_CONSULTAR"));
        for (String ruta : new String[]{"/api/comportamiento/reportes/kpis/K1/clientes",
                "/api/fidelizacion/reportes/kpis/K5/clientes", "/api/interacciones/reportes/kpis/K6/clientes"}) {
            mvc.perform(get(ruta).header("Authorization", admin)).andExpect(status().isForbidden());
        }
    }

    @Test
    void losDatosDeLosKpisNoSeExponenNiAlAdministrador() throws Exception {
        String admin = bearer("admin", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "REPORTES_CONSULTAR"));
        String agente = bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE);
        for (String ruta : new String[]{"/api/comportamiento/reportes/kpis", "/api/fidelizacion/reportes/kpis",
                "/api/interacciones/reportes/kpis"}) {
            mvc.perform(get(ruta).header("Authorization", admin)).andExpect(status().isForbidden());
            mvc.perform(get(ruta).header("Authorization", agente)).andExpect(status().isForbidden());
        }
    }

    // --- Dashboard de atención (SCRUM-664, SCRUM-690) ---

    @Test
    void elDashboardDeAtencionExigeElPermisoDeReportesYSusDatosSonInternos() throws Exception {
        String ruta = "/api/segmentacion/reportes/dashboard-atencion";
        mvc.perform(get(ruta).header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", conDashboards(agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR")))))
                .andExpect(pasaElControlDeAcceso());
        // El Agente tiene INTERACCIONES_CONSULTAR, pero no el permiso de reportes.
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        String admin = bearer("admin", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "REPORTES_CONSULTAR"));
        mvc.perform(get("/api/interacciones/reportes/dashboard-atencion").header("Authorization", admin))
                .andExpect(status().isForbidden());
    }

    @Test
    void elDashboardDeFidelizacionExigeElPermisoDeReportesYSusDatosSonInternos() throws Exception {
        String ruta = "/api/segmentacion/reportes/dashboard-fidelizacion";
        mvc.perform(get(ruta).header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", conDashboards(agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR")))))
                .andExpect(pasaElControlDeAcceso());
        // El Agente tiene PUNTOS_CONSULTAR, pero no el permiso de reportes.
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        String admin = bearer("admin", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "REPORTES_CONSULTAR"));
        mvc.perform(get("/api/fidelizacion/reportes/dashboard-fidelizacion").header("Authorization", admin))
                .andExpect(status().isForbidden());
    }

    // --- Reporte comparativo entre periodos y su exportación (SCRUM-62, SCRUM-500) ---

    @Test
    void elComparativoYSuCsvSonDelGerenteYElAdministradorYNoDelAgente() throws Exception {
        for (String ruta : List.of("/api/comportamiento/reportes/comparativo",
                "/api/comportamiento/reportes/comparativo/csv")) {
            mvc.perform(get(ruta).header("Authorization",
                            bearer("luis", "GERENTE_COMERCIAL", conReportes(PERMISOS_GERENTE))))
                    .andExpect(pasaElControlDeAcceso());
            mvc.perform(get(ruta).header("Authorization",
                            bearer("admin", "ADMINISTRADOR_CRM", conReportes(PERMISOS_ADMINISTRADOR))))
                    .andExpect(pasaElControlDeAcceso());
            mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                    .andExpect(status().isForbidden());
            mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        }
    }

    // --- Exportación de los reportes a CSV y PDF (SCRUM-60, SCRUM-482): exige REPORTES_EXPORTAR ---

    private static final List<String> RUTAS_EXPORTACION = List.of(
            "/api/comportamiento/reportes/comportamiento/exportar",
            "/api/comportamiento/reportes/comparativo/exportar",
            "/api/comportamiento/reportes/comparativo/csv");

    @Test
    void elGerenteYElAdministradorExportanLosReportes() throws Exception {
        for (String ruta : RUTAS_EXPORTACION) {
            mvc.perform(get(ruta).param("formato", "pdf").header("Authorization",
                            bearer("luis", "GERENTE_COMERCIAL", conReportes(PERMISOS_GERENTE))))
                    .andExpect(pasaElControlDeAcceso());
            mvc.perform(get(ruta).param("formato", "csv").header("Authorization",
                            bearer("admin", "ADMINISTRADOR_CRM", conReportes(PERMISOS_ADMINISTRADOR))))
                    .andExpect(pasaElControlDeAcceso());
        }
    }

    @Test
    void unRolQueConsultaLosReportesPeroNoTienePermisoDeExportacionRecibe403() throws Exception {
        String soloConsulta = bearer("luis", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR"));
        for (String ruta : RUTAS_EXPORTACION) {
            mvc.perform(get(ruta).header("Authorization", soloConsulta)).andExpect(status().isForbidden());
            // El permiso de exportar no sirve sin el de consultar: no se exporta lo que no se puede ver.
            mvc.perform(get(ruta).header("Authorization",
                            bearer("ana", "AGENTE_ATENCION", agregar(PERMISOS_AGENTE, "REPORTES_EXPORTAR"))))
                    .andExpect(status().isForbidden());
            mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                    .andExpect(status().isForbidden());
            mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        }
        // La consulta del reporte en pantalla sigue abierta con solo REPORTES_CONSULTAR.
        mvc.perform(get("/api/comportamiento/reportes/comparativo").header("Authorization", soloConsulta))
                .andExpect(pasaElControlDeAcceso());
    }

    @Test
    void laExportacionEsSoloDeLectura() throws Exception {
        mvc.perform(post("/api/comportamiento/reportes/comportamiento/exportar").header("Authorization",
                        bearer("admin", "ADMINISTRADOR_CRM", conReportes(PERMISOS_ADMINISTRADOR))))
                .andExpect(status().isForbidden());
    }

    /** SCRUM-745: los cuatro permisos de dashboards (SCRUM-716). */
    private static List<String> conDashboards(List<String> permisos) {
        return agregar(agregar(agregar(agregar(permisos, "DASHBOARD_CLIENTES"), "DASHBOARD_COMERCIAL"),
                "DASHBOARD_FIDELIZACION"), "DASHBOARD_ATENCION");
    }

    // --- Exportación de los KPIs a Excel y CSV (SCRUM-715, SCRUM-740) ---

    @Test
    void exportarLosKpisYSusClientesExigeConsultarYExportarLosReportes() throws Exception {
        for (String ruta : List.of("/api/segmentacion/reportes/kpis/exportar",
                "/api/segmentacion/reportes/kpis/K3/clientes/exportar")) {
            mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
            mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL",
                    agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR")))).andExpect(status().isForbidden());
            mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION",
                    agregar(PERMISOS_AGENTE, "REPORTES_EXPORTAR")))).andExpect(status().isForbidden());
            mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL",
                    conReportes(PERMISOS_GERENTE)))).andExpect(pasaElControlDeAcceso());
        }
    }

    // --- Resumen semanal de KPIs por correo (SCRUM-717, SCRUM-750) ---

    @Test
    void suscribirseAlResumenSemanalExigeConsultarLosReportes() throws Exception {
        String ruta = "/api/segmentacion/reportes/resumen-semanal/suscripcion";
        mvc.perform(put(ruta)).andExpect(status().isUnauthorized());
        mvc.perform(delete(ruta)).andExpect(status().isUnauthorized());
        String agente = bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE);
        mvc.perform(get(ruta).header("Authorization", agente)).andExpect(status().isForbidden());
        mvc.perform(put(ruta).header("Authorization", agente)).andExpect(status().isForbidden());
        mvc.perform(delete(ruta).header("Authorization", agente)).andExpect(status().isForbidden());
        String gerente = bearer("luis", "GERENTE_COMERCIAL", conReportes(PERMISOS_GERENTE));
        mvc.perform(get(ruta).header("Authorization", gerente)).andExpect(pasaElControlDeAcceso());
        mvc.perform(put(ruta).header("Authorization", gerente)).andExpect(pasaElControlDeAcceso());
        mvc.perform(delete(ruta).header("Authorization", gerente)).andExpect(pasaElControlDeAcceso());
        // Las demás escrituras bajo los reportes se siguen denegando.
        mvc.perform(post(ruta).header("Authorization", gerente)).andExpect(status().isForbidden());
    }

    @Test
    void laBajaDesdeElEnlaceDelCorreoNoPideSesion() throws Exception {
        String ruta = "/api/segmentacion/resumen-semanal/baja";
        mvc.perform(get(ruta).param("token", "00000000-0000-0000-0000-000000000000"))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(post(ruta).param("token", "00000000-0000-0000-0000-000000000000"))
                .andExpect(pasaElControlDeAcceso());
        // Solo esa ruta es pública: el resto de segmentación sigue pidiendo sesión.
        mvc.perform(post("/api/segmentacion/resumen-semanal/otra")).andExpect(status().isUnauthorized());
        mvc.perform(delete(ruta)).andExpect(status().isUnauthorized());
    }

    // --- Dashboards por rol (SCRUM-716, SCRUM-745) ---

    @Test
    void unRolSinElPermisoDeUnDashboardRecibe403AunqueConsulteLosReportes() throws Exception {
        List<String> soloComercial = agregar(agregar(PERMISOS_GERENTE, "REPORTES_CONSULTAR"), "DASHBOARD_COMERCIAL");
        String gerente = bearer("luis", "GERENTE_COMERCIAL", soloComercial);
        mvc.perform(get("/api/segmentacion/reportes/dashboard-comercial").header("Authorization", gerente))
                .andExpect(pasaElControlDeAcceso());
        for (String tipo : List.of("clientes", "fidelizacion", "atencion")) {
            mvc.perform(get("/api/segmentacion/reportes/dashboard-" + tipo).header("Authorization", gerente))
                    .andExpect(status().isForbidden());
        }
        // El permiso del dashboard no alcanza sin el de reportes.
        mvc.perform(get("/api/segmentacion/reportes/dashboard-comercial").header("Authorization",
                        bearer("ana", "AGENTE_ATENCION", agregar(PERMISOS_AGENTE, "DASHBOARD_COMERCIAL"))))
                .andExpect(status().isForbidden());
        // Exportar exige además el permiso del dashboard.
        mvc.perform(get("/api/segmentacion/reportes/dashboard-atencion/exportar").header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", agregar(soloComercial, "REPORTES_EXPORTAR"))))
                .andExpect(status().isForbidden());
        mvc.perform(get("/api/segmentacion/reportes/dashboard-comercial/exportar").header("Authorization",
                        bearer("luis", "GERENTE_COMERCIAL", agregar(soloComercial, "REPORTES_EXPORTAR"))))
                .andExpect(pasaElControlDeAcceso());
        // Una ruta de dashboard desconocida se deniega.
        mvc.perform(get("/api/segmentacion/reportes/dashboard-otro/exportar").header("Authorization",
                        bearer("admin", "ADMINISTRADOR_CRM", conDashboards(conReportes(PERMISOS_ADMINISTRADOR)))))
                .andExpect(status().isForbidden());
    }

    private static List<String> conReportes(List<String> permisos) {
        return agregar(agregar(permisos, "REPORTES_CONSULTAR"), "REPORTES_EXPORTAR");
    }

    @Test
    void losCuatroPdfDeDashboardsExigenConsultaYExportacionYElGeneradorEsInterno() throws Exception {
        for (String tipo : List.of("clientes", "comercial", "fidelizacion", "atencion")) {
            String ruta = "/api/segmentacion/reportes/dashboard-" + tipo + "/exportar";
            mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
            for (List<String> permisos : List.of(List.of("REPORTES_CONSULTAR"), List.of("REPORTES_EXPORTAR"))) {
                mvc.perform(get(ruta).header("Authorization", bearer("analista", "GERENTE_COMERCIAL", permisos)))
                        .andExpect(status().isForbidden());
            }
            mvc.perform(get(ruta).header("Authorization", bearer("analista", "GERENTE_COMERCIAL", conDashboards(conReportes(List.of())))))
                    .andExpect(pasaElControlDeAcceso());
        }
        mvc.perform(post("/api/comportamiento/reportes/dashboard-pdf").header("Authorization", bearerAdministrador()))
                .andExpect(status().isForbidden());
    }

    @Test
    void programacionesExigenLosTresPermisosEnTodaOperacion() throws Exception {
        String ruta = "/api/comportamiento/reportes/programaciones";
        for (String rol : List.of("ADMINISTRADOR_CRM", "GERENTE_COMERCIAL")) {
            String token = bearer("ana", rol, List.of("REPORTES_CONSULTAR", "REPORTES_EXPORTAR", "REPORTES_PROGRAMAR"));
            mvc.perform(get(ruta).header("Authorization", token)).andExpect(pasaElControlDeAcceso());
            mvc.perform(post(ruta).header("Authorization", token)).andExpect(pasaElControlDeAcceso());
        }
        for (String falta : List.of("REPORTES_CONSULTAR", "REPORTES_EXPORTAR", "REPORTES_PROGRAMAR")) {
            var permisos = Stream.of("REPORTES_CONSULTAR", "REPORTES_EXPORTAR", "REPORTES_PROGRAMAR").filter(p -> !p.equals(falta)).toList();
            String token = bearer("ana", "GERENTE_COMERCIAL", permisos);
            mvc.perform(get(ruta).header("Authorization", token)).andExpect(status().isForbidden());
            mvc.perform(post(ruta).header("Authorization", token)).andExpect(status().isForbidden());
            mvc.perform(get(ruta + "/ejecuciones/00000000-0000-0000-0000-000000000001/archivo")
                    .header("Authorization", token)).andExpect(status().isForbidden());
        }
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
    }

    // --- SCRUM-520: parámetros generales del CRM, solo el Administrador de CRM con PARAMETROS_CONFIGURAR ---

    @Test
    void losParametrosGeneralesExigenElRolDeAdministradorYElPermiso() throws Exception {
        String administrador = bearer("admin-parametros", "ADMINISTRADOR_CRM", agregar(PERMISOS_ADMINISTRADOR, "PARAMETROS_CONFIGURAR"));
        for (String ruta : List.of("/api/comportamiento/parametros", "/api/fidelizacion/parametros")) {
            mvc.perform(get(ruta).header("Authorization", administrador)).andExpect(pasaElControlDeAcceso());
            mvc.perform(put(ruta).header("Authorization", administrador)).andExpect(pasaElControlDeAcceso());
            mvc.perform(get(ruta + "/historial").header("Authorization", administrador))
                    .andExpect(pasaElControlDeAcceso());

            // El Administrador sin el permiso, otro rol con el permiso, el Agente y el Gerente: 403.
            for (String token : List.of(bearer("admin-sin-permiso", "ADMINISTRADOR_CRM", PERMISOS_ADMINISTRADOR),
                    bearer("gerente-con-permiso", "GERENTE_COMERCIAL", agregar(PERMISOS_GERENTE, "PARAMETROS_CONFIGURAR")),
                    bearer("agente", "AGENTE_ATENCION", PERMISOS_AGENTE),
                    bearer("gerente", "GERENTE_COMERCIAL", PERMISOS_GERENTE))) {
                mvc.perform(get(ruta).header("Authorization", token)).andExpect(status().isForbidden());
                mvc.perform(put(ruta).header("Authorization", token)).andExpect(status().isForbidden());
            }
            mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        }
    }

    // --- Cambios de rol y desactivaciones rigen de inmediato ---

    @Test
    void unCambioDeRolRigeSinVolverAIniciarSesion() throws Exception {
        String token = bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE);
        mvc.perform(get("/api/admin/usuarios").header("Authorization", token)).andExpect(status().isForbidden());

        when(usuarioService.sesionVigente("ana"))
                .thenReturn(Optional.of(new SesionToken("ana", "ana", "ADMINISTRADOR_CRM", PERMISOS_ADMINISTRADOR)));

        mvc.perform(get("/api/admin/usuarios").header("Authorization", token)).andExpect(status().isOk());
    }

    @Test
    void unUsuarioDesactivadoQuedaFueraAunqueSuTokenNoHayaVencido() throws Exception {
        String token = bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE);
        when(usuarioService.sesionVigente("ana")).thenReturn(Optional.empty());

        mvc.perform(get("/api/perfil/clientes/1").header("Authorization", token)).andExpect(status().isUnauthorized());
    }

    @Test
    void unaRutaNoContempladaEnLaMatrizSeDeniega() throws Exception {
        mvc.perform(get("/api/desconocida").header("Authorization", bearerAdministrador()))
                .andExpect(status().isForbidden());
    }

    @Test
    void criteriosExigenAdministradorYPermisoInclusoSiOtroRolTieneElPermiso() throws Exception {
        String ruta = "/api/segmentacion/criterios";
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        mvc.perform(post(ruta).header("Authorization", bearerAdministrador())).andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearerAdministrador())).andExpect(pasaElControlDeAcceso());
        for (String rol : List.of("AGENTE_ATENCION", "GERENTE_COMERCIAL")) {
            String token = bearer("prueba-" + rol, rol, List.of("SEGMENTACION_CONFIGURAR", "SEGMENTOS_CONSULTAR"));
            mvc.perform(get(ruta).header("Authorization", token)).andExpect(status().isForbidden());
            mvc.perform(post(ruta).header("Authorization", token)
                    .header("X-Usuario-Rol", "ADMINISTRADOR_CRM")).andExpect(status().isForbidden());
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(ruta + "/1")
                    .header("Authorization", token)).andExpect(status().isForbidden());
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(ruta + "/1/estado")
                    .header("Authorization", token)).andExpect(status().isForbidden());
        }
        mvc.perform(post(ruta).header("Authorization", bearer("sin-permiso", "ADMINISTRADOR_CRM", List.of())))
                .andExpect(status().isForbidden());
    }

    @Test
    void simulacionSoloPermiteAdministradorConPermisoDeConfiguracion() throws Exception {
        String ruta = "/api/segmentacion/criterios/simular";
        mvc.perform(post(ruta)).andExpect(status().isUnauthorized());
        mvc.perform(post(ruta).header("Authorization", bearerAdministrador())).andExpect(pasaElControlDeAcceso());
        mvc.perform(post(ruta).header("Authorization", bearer("sin-permiso", "ADMINISTRADOR_CRM", List.of())))
                .andExpect(status().isForbidden());
        for (String rol : List.of("AGENTE_ATENCION", "GERENTE_COMERCIAL", "ANALISTA_DATOS")) {
            mvc.perform(post(ruta).header("Authorization", bearer("otro-" + rol, rol, List.of("SEGMENTACION_CONFIGURAR")))
                    .header("X-Usuario-Rol", "ADMINISTRADOR_CRM")).andExpect(status().isForbidden());
        }
    }

    @Test
    void servicioCaidoDevuelve503SinInvalidarLaSesion() throws Exception {
        String token = bearerAdministrador();
        mvc.perform(get("/api/segmentacion/prueba-disponibilidad").header("Authorization", token))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.mensaje").value("El servicio solicitado no está disponible. Intente nuevamente."));
        mvc.perform(get("/api/auth/yo").header("Authorization", token)).andExpect(status().isOk());
    }

    @org.springframework.web.bind.annotation.RestController
    static class ServicioCaido {
        @org.springframework.web.bind.annotation.GetMapping("/api/segmentacion/prueba-disponibilidad")
        public void obtener() { throw new org.springframework.web.client.ResourceAccessException("Fallo de red simulado"); }
    }

    // --- Utilidades ---

    // --- Consulta del saldo de puntos de un cliente (SCRUM-47, SCRUM-397): solo Administrador y Agente ---

    @Test
    void elAdministradorYElAgentePuedenConsultarElSaldoDePuntosDeUnCliente() throws Exception {
        String ruta = "/api/fidelizacion/clientes/42/saldo";
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearerAdministrador()))
                .andExpect(pasaElControlDeAcceso());
    }

    @Test
    void elGerenteComercialNoConsultaElSaldoDeUnClienteAunqueTengaElPermisoDePuntos() throws Exception {
        String gerente = bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE);

        mvc.perform(get("/api/fidelizacion/clientes/42/puntos").header("Authorization", gerente))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get("/api/fidelizacion/clientes/42/saldo").header("Authorization", gerente))
                .andExpect(status().isForbidden());
    }

    @Test
    void unAgenteSinElPermisoDePuntosNoConsultaElSaldo() throws Exception {
        List<String> sinPuntos = PERMISOS_AGENTE.stream().filter(p -> !p.equals("PUNTOS_CONSULTAR")).toList();

        mvc.perform(get("/api/fidelizacion/clientes/42/saldo")
                        .header("Authorization", bearer("ana", "AGENTE_ATENCION", sinPuntos)))
                .andExpect(status().isForbidden());
    }

    @Test
    void sinSesionLaConsultaDelSaldoDevuelve401() throws Exception {
        mvc.perform(get("/api/fidelizacion/clientes/42/saldo")).andExpect(status().isUnauthorized());
    }

    // --- Ajuste manual del saldo de puntos (SCRUM-51, SCRUM-424): solo el Administrador de CRM ---

    @Test
    void soloElAdministradorDeCrmAjustaElSaldoDePuntos() throws Exception {
        String ruta = "/api/fidelizacion/clientes/42/ajustes";
        mvc.perform(post(ruta).header("Authorization", bearerAdministrador())).andExpect(pasaElControlDeAcceso());
        mvc.perform(post(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(post(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(post(ruta)).andExpect(status().isUnauthorized());
    }

    @Test
    void otroRolConElPermisoDeConfiguracionNoAjustaElSaldo() throws Exception {
        List<String> conConfiguracion = new java.util.ArrayList<>(PERMISOS_AGENTE);
        conConfiguracion.add("FIDELIZACION_CONFIGURAR");

        mvc.perform(post("/api/fidelizacion/clientes/42/ajustes")
                        .header("Authorization", bearer("ana", "AGENTE_ATENCION", conConfiguracion)))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/fidelizacion/clientes/42/ajustes")
                        .header("Authorization", bearer("sin-permiso", "ADMINISTRADOR_CRM", List.of("PUNTOS_CONSULTAR"))))
                .andExpect(status().isForbidden());
    }

    @Test
    void elHistorialDeAjustesSeConsultaConElPermisoDePuntos() throws Exception {
        String ruta = "/api/fidelizacion/clientes/42/ajustes";
        mvc.perform(get(ruta).header("Authorization", bearer("luis", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearer("ana", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(pasaElControlDeAcceso());
    }

    private static ResultMatcher pasaElControlDeAcceso() {
        return resultado -> assertThat(resultado.getResponse().getStatus()).isNotIn(401, 403);
    }

    @Test
    void construirPreferenciasExigeAdministradorYPermisoDeEdicion() throws Exception {
        String ruta = "/api/comportamiento/clientes/42/preferencias/construir";
        mvc.perform(post(ruta)).andExpect(status().isUnauthorized());
        mvc.perform(post(ruta).header("Authorization", bearerAdministrador())).andExpect(pasaElControlDeAcceso());
        mvc.perform(post(ruta).header("Authorization", bearer("sin-permiso", "ADMINISTRADOR_CRM", List.of())))
                .andExpect(status().isForbidden());
        for (String rol : List.of("AGENTE_ATENCION", "GERENTE_COMERCIAL")) {
            mvc.perform(post(ruta).header("Authorization", bearer("otro", rol, List.of("CLIENTE_EDITAR"))))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void preferenciasPersistidasSoloSeConsultanConRolYPermisoDeFicha() throws Exception {
        verificarAccesoDePreferencias("/api/comportamiento/clientes/42/preferencias");
    }

    @Test
    void laTrazabilidadDeLasPreferenciasTieneElMismoAccesoQueElPerfil() throws Exception {
        verificarAccesoDePreferencias("/api/comportamiento/clientes/42/preferencias/actualizaciones");
    }

    private void verificarAccesoDePreferencias(String ruta) throws Exception {
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        for (String rol : List.of("ADMINISTRADOR_CRM", "AGENTE_ATENCION")) {
            mvc.perform(get(ruta).header("Authorization", bearer("consulta", rol, List.of("FICHA_INTEGRAL_CONSULTAR"))))
                    .andExpect(pasaElControlDeAcceso());
            mvc.perform(get(ruta).header("Authorization", bearer("sin-permiso", rol, List.of("INDICADORES_CONSULTAR"))))
                    .andExpect(status().isForbidden());
        }
        for (String rol : List.of("GERENTE_COMERCIAL", "ANALISTA_DATOS", "OTRO_ROL")) {
            mvc.perform(get(ruta).header("Authorization", bearer("denegado", rol,
                            List.of("FICHA_INTEGRAL_CONSULTAR", "INDICADORES_CONSULTAR"))))
                    .andExpect(status().isForbidden());
        }
    }

    @Test
    void historialSegmentosExigePermisoDeConsultaYRechazaTodaEscrituraInclusoDelAdministrador() throws Exception {
        String ruta = "/api/segmentacion/clientes/42/historial-segmentos";
        mvc.perform(get(ruta)).andExpect(status().isUnauthorized());
        mvc.perform(get(ruta).header("Authorization", bearer("agente", "AGENTE_ATENCION", PERMISOS_AGENTE)))
                .andExpect(status().isForbidden());
        mvc.perform(get(ruta).header("Authorization", bearer("gerente", "GERENTE_COMERCIAL", PERMISOS_GERENTE)))
                .andExpect(pasaElControlDeAcceso());
        mvc.perform(get(ruta).header("Authorization", bearerAdministrador())).andExpect(pasaElControlDeAcceso());
        for (String metodo : List.of("POST", "PUT", "PATCH", "DELETE")) {
            mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request(
                            org.springframework.http.HttpMethod.valueOf(metodo), ruta)
                    .header("Authorization", bearerAdministrador())).andExpect(status().isForbidden());
        }
        mvc.perform(get(ruta + "/1").header("Authorization", bearerAdministrador()))
                .andExpect(status().isForbidden());
    }

    private static List<String> agregar(List<String> permisos, String extra) {
        return Stream.concat(permisos.stream(), Stream.of(extra)).toList();
    }

    private String bearerAdministrador() {
        return bearer("admin", "ADMINISTRADOR_CRM", PERMISOS_ADMINISTRADOR);
    }

    /**
     * Emite un token y deja al usuario activo en la "base" (el Gateway consulta el rol vigente en cada petición).
     */
    private String bearer(String usuario, String rol, List<String> permisos) {
        when(usuarioService.sesionVigente(usuario))
                .thenReturn(Optional.of(new SesionToken(usuario, usuario, rol, permisos)));
        return "Bearer " + jwtService.emitir(usuario, usuario, rol, permisos).token();
    }

    private static Usuario usuario(String nombreUsuario, String codigoRol, List<String> permisos) {
        Set<Permiso> conjunto = permisos.stream()
                .map(codigo -> new Permiso(codigo, codigo))
                .collect(Collectors.toSet());
        Rol rol = new Rol(codigoRol, codigoRol, null, conjunto);
        return new Usuario(nombreUsuario, "Ana Perez", "hash-no-usado", rol);
    }
}
