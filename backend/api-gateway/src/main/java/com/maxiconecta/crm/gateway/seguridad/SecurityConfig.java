package com.maxiconecta.crm.gateway.seguridad;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.maxiconecta.crm.gateway.auditoria.AuditoriaAccesoFilter;
import com.maxiconecta.crm.gateway.auditoria.AuditoriaService;
import com.maxiconecta.crm.gateway.comun.ApiError;
import com.maxiconecta.crm.gateway.usuario.UsuarioService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static com.maxiconecta.crm.gateway.rol.Permisos.AUDITORIA_CONSULTAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.DASHBOARD_FIDELIZACION;
import static com.maxiconecta.crm.gateway.rol.Permisos.DASHBOARD_COMERCIAL;
import static com.maxiconecta.crm.gateway.rol.Permisos.DASHBOARD_CLIENTES;
import static com.maxiconecta.crm.gateway.rol.Permisos.DASHBOARD_ATENCION;
import static com.maxiconecta.crm.gateway.rol.Permisos.CLIENTE_CONSULTAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.CLIENTE_EDITAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.EVENTOS_REPROCESAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.EVOLUCION_CONSUMO_CONSULTAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.FICHA_INTEGRAL_CONSULTAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.FIDELIZACION_CONFIGURAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.INDICADORES_CONSULTAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.INTERACCIONES_CONSULTAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.INTERACCIONES_REGISTRAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.KPI_METAS_CONFIGURAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.PARAMETROS_CONFIGURAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.PUNTOS_CONSULTAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.PUNTOS_CONSULTAR_VENTAS;
import static com.maxiconecta.crm.gateway.rol.Permisos.REPORTES_CONSULTAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.REPORTES_EXPORTAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.REPORTES_PROGRAMAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.SEGMENTACION_CONFIGURAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.SEGMENTOS_CONSULTAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.SUGERENCIAS_CONSULTAR;
import static com.maxiconecta.crm.gateway.rol.Permisos.USUARIOS_ADMINISTRAR;

/**
 * Control de acceso del CRM. Implementa la tabla "Permiso requerido por ruta"
 * de docs/seguridad/matriz-permisos.md: la primera regla que coincide decide.
 */
@Configuration
@EnableWebSecurity
@EnableConfigurationProperties({JwtProperties.class, ClientesServicio.Propiedades.class})
public class SecurityConfig {

    @Bean
    public ClientesServicio clientesServicio(ClientesServicio.Propiedades propiedades) {
        return new ClientesServicio(propiedades);
    }

    @Bean
    public SecurityFilterChain cadenaDeSeguridad(HttpSecurity http, JwtService jwtService,
                                                 UsuarioService usuarioService, AuditoriaService auditoriaService,
                                                 ClientesServicio clientesServicio, ObjectMapper objectMapper)
            throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .sessionManagement(sesion -> sesion.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .exceptionHandling(errores -> errores
                        .authenticationEntryPoint((solicitud, respuesta, ex) -> escribirError(objectMapper, solicitud,
                                respuesta, HttpServletResponse.SC_UNAUTHORIZED, "No autenticado",
                                "Se requiere iniciar sesión con un token válido"))
                        .accessDeniedHandler((solicitud, respuesta, ex) -> escribirError(objectMapper, solicitud,
                                respuesta, HttpServletResponse.SC_FORBIDDEN, "Acceso denegado",
                                "Su rol no tiene permiso para esta operación")))
                .authorizeHttpRequests(reglas -> reglas
                        .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/servicio/token").permitAll()
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers("/api/auth/**").authenticated()

                        .requestMatchers("/api/admin/auditoria/**").hasAuthority(AUDITORIA_CONSULTAR)
                        .requestMatchers("/api/admin/**").hasAuthority(USUARIOS_ADMINISTRAR)

                        .requestMatchers("/api/comportamiento/eventos/**").hasAuthority(EVENTOS_REPROCESAR)
                        // SCRUM-520: parametros generales del CRM (SCRUM-65), en comportamiento y fidelizacion. Solo
                        // el Administrador de CRM con PARAMETROS_CONFIGURAR, para consultarlos y para cambiarlos.
                        .requestMatchers("/api/comportamiento/parametros", "/api/comportamiento/parametros/**",
                                "/api/fidelizacion/parametros", "/api/fidelizacion/parametros/**")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasRole("ADMINISTRADOR_CRM"),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(PARAMETROS_CONFIGURAR)))

                        // Ficha integral (SCRUM-10): permiso propio, mas restrictivo que el perfil basico
                        // (CLIENTE_CONSULTAR), asi que su regla va antes.
                        .requestMatchers(HttpMethod.GET, "/api/perfil/clientes/*/ficha-integral")
                            .hasAuthority(FICHA_INTEGRAL_CONSULTAR)
                        .requestMatchers(HttpMethod.GET, "/api/perfil/**").hasAuthority(CLIENTE_CONSULTAR)
                        .requestMatchers("/api/perfil/**").hasAuthority(CLIENTE_EDITAR)

                        // Evolucion del consumo por categoria (SCRUM-32, SCRUM-305): permiso propio de los
                        // perfiles de analisis comercial, mas restrictivo que INDICADORES_CONSULTAR.
                        .requestMatchers(HttpMethod.GET, "/api/comportamiento/clientes/*/evolucion-consumo")
                            .hasAuthority(EVOLUCION_CONSUMO_CONSULTAR)
                        // Sugerencia de categorias afines (SCRUM-44, SCRUM-383): mismo publico que la evolucion.
                        .requestMatchers(HttpMethod.GET, "/api/comportamiento/clientes/*/sugerencias-categorias")
                            .hasAuthority(SUGERENCIAS_CONSULTAR)
                        // SCRUM-41: construcción explícita administrativa y lectura del perfil persistido.
                        .requestMatchers(HttpMethod.POST, "/api/comportamiento/clientes/*/preferencias/construir")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasRole("ADMINISTRADOR_CRM"),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(CLIENTE_EDITAR)))
                        // SCRUM-42: la trazabilidad de las actualizaciones tiene el mismo acceso que el perfil.
                        .requestMatchers(HttpMethod.GET, "/api/comportamiento/clientes/*/preferencias",
                                "/api/comportamiento/clientes/*/preferencias/actualizaciones")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAnyRole("ADMINISTRADOR_CRM", "AGENTE_ATENCION"),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(FICHA_INTEGRAL_CONSULTAR)))
                        // Comparar periodos por segmento (SCRUM-40): ademas de los indicadores, exige poder
                        // consultar segmentos (el agente de atencion compara clientes, no segmentos).
                        .requestMatchers(HttpMethod.GET, "/api/comportamiento/comparacion-periodos")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(INDICADORES_CONSULTAR),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(SEGMENTOS_CONSULTAR)))
                        // Reportes de comportamiento de compra (SCRUM-58): permiso de los reportes (SCRUM-462), que
                        // el Agente no tiene aunque consulte INDICADORES_CONSULTAR; solo lectura.
                        // SCRUM-475: clientes activos del panel (SCRUM-59), consulta interna de servicio-segmentacion.
                        .requestMatchers("/api/comportamiento/reportes/clientes-activos").denyAll()
                        // SCRUM-674: datos del dashboard comercial (SCRUM-662), consulta interna de servicio-segmentacion.
                        .requestMatchers("/api/comportamiento/reportes/dashboard-comercial").denyAll()
                        .requestMatchers("/api/comportamiento/reportes/dashboard-pdf").denyAll()
                        // SCRUM-639: datos del calculo diario de KPIs (SCRUM-634), consulta interna de servicio-segmentacion.
                        .requestMatchers("/api/comportamiento/reportes/kpis", "/api/comportamiento/reportes/kpis/**").denyAll()
                        // SCRUM-668: clientes activos y nuevos del dashboard de clientes (SCRUM-661), consulta interna
                        // de servicio-segmentacion.
                        .requestMatchers("/api/comportamiento/reportes/clientes-dashboard").denyAll()
                        // SCRUM-482: exportar un reporte a CSV o PDF (SCRUM-60) exige ademas REPORTES_EXPORTAR.
                        .requestMatchers(HttpMethod.GET, "/api/comportamiento/reportes/*/exportar",
                                "/api/comportamiento/reportes/comparativo/csv")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(REPORTES_CONSULTAR),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(REPORTES_EXPORTAR)))
                        // SCRUM-61: los reportes programados generan y entregan archivos exportados, asi que exigen
                        // consultar, exportar y programar en todos los metodos (crear, editar, pausar, descargar).
                        .requestMatchers("/api/comportamiento/reportes/programaciones", "/api/comportamiento/reportes/programaciones/**")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(REPORTES_CONSULTAR),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(REPORTES_EXPORTAR),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(REPORTES_PROGRAMAR)))
                        .requestMatchers(HttpMethod.GET, "/api/comportamiento/reportes/**")
                            .hasAuthority(REPORTES_CONSULTAR)
                        .requestMatchers("/api/comportamiento/reportes/**").denyAll()
                        .requestMatchers(HttpMethod.GET, "/api/comportamiento/**").hasAuthority(INDICADORES_CONSULTAR)

                        .requestMatchers("/api/segmentacion/criterios", "/api/segmentacion/criterios/**")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasRole("ADMINISTRADOR_CRM"),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(SEGMENTACION_CONFIGURAR)))
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/clientes/*/historial-segmentos")
                            .hasAuthority(SEGMENTOS_CONSULTAR)
                        .requestMatchers("/api/segmentacion/clientes/*/historial-segmentos",
                                "/api/segmentacion/clientes/*/historial-segmentos/**").denyAll()
                        // SCRUM-693: cambiar o quitar la meta y el umbral de un KPI (SCRUM-665) exige ademas
                        // KPI_METAS_CONFIGURAR; consultarlas sigue la regla GET de los reportes. Va antes de esa
                        // regla, que deniega las escrituras bajo /api/segmentacion/reportes/**.
                        // SCRUM-743: cada dashboard exige su permiso (SCRUM-716), ademas de REPORTES_CONSULTAR, y
                        // REPORTES_EXPORTAR para exportarlo. Va antes de la regla generica de los reportes.
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/reportes/dashboard-clientes/exportar")
                            .access(dashboard(DASHBOARD_CLIENTES, REPORTES_EXPORTAR))
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/reportes/dashboard-comercial/exportar")
                            .access(dashboard(DASHBOARD_COMERCIAL, REPORTES_EXPORTAR))
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/reportes/dashboard-fidelizacion/exportar")
                            .access(dashboard(DASHBOARD_FIDELIZACION, REPORTES_EXPORTAR))
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/reportes/dashboard-atencion/exportar")
                            .access(dashboard(DASHBOARD_ATENCION, REPORTES_EXPORTAR))
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/reportes/dashboard-*/exportar").denyAll()
                        // SCRUM-738: exportar la serie de los KPIs y el detalle de clientes a Excel o CSV (SCRUM-715).
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/reportes/kpis/exportar",
                                "/api/segmentacion/reportes/kpis/*/clientes/exportar")
                            .access(dashboard(REPORTES_EXPORTAR))
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/reportes/dashboard-clientes")
                            .access(dashboard(DASHBOARD_CLIENTES))
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/reportes/dashboard-comercial")
                            .access(dashboard(DASHBOARD_COMERCIAL))
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/reportes/dashboard-fidelizacion")
                            .access(dashboard(DASHBOARD_FIDELIZACION))
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/reportes/dashboard-atencion")
                            .access(dashboard(DASHBOARD_ATENCION))
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/reportes/kpis/recalculo")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasRole("ADMINISTRADOR_CRM"),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(REPORTES_CONSULTAR),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(KPI_METAS_CONFIGURAR)))
                        .requestMatchers(HttpMethod.POST, "/api/segmentacion/reportes/kpis/recalculo")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasRole("ADMINISTRADOR_CRM"),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(REPORTES_CONSULTAR),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(KPI_METAS_CONFIGURAR)))
                        .requestMatchers(HttpMethod.PUT, "/api/segmentacion/reportes/kpis/metas/*")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(REPORTES_CONSULTAR),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(KPI_METAS_CONFIGURAR)))
                        .requestMatchers(HttpMethod.DELETE, "/api/segmentacion/reportes/kpis/metas/*")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(REPORTES_CONSULTAR),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(KPI_METAS_CONFIGURAR)))
                        // SCRUM-702: marcar como leida una alerta de KPI en rojo (SCRUM-666) es del mismo usuario que
                        // la ve; va antes de la regla que deniega las escrituras bajo /api/segmentacion/reportes/**.
                        .requestMatchers(HttpMethod.POST, "/api/segmentacion/reportes/alertas-kpi/*/leida")
                            .hasAuthority(REPORTES_CONSULTAR)
                        // SCRUM-749: cada usuario que ve los reportes se suscribe o se da de baja del resumen semanal
                        // de KPIs (SCRUM-717); va antes de la regla que deniega las escrituras bajo los reportes.
                        .requestMatchers(HttpMethod.PUT, "/api/segmentacion/reportes/resumen-semanal/suscripcion")
                            .hasAuthority(REPORTES_CONSULTAR)
                        .requestMatchers(HttpMethod.DELETE, "/api/segmentacion/reportes/resumen-semanal/suscripcion")
                            .hasAuthority(REPORTES_CONSULTAR)
                        // La baja desde el enlace del correo es publica: quien lo abre puede no tener sesion. El
                        // token de la suscripcion identifica al suscriptor; GET solo muestra la confirmacion.
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/resumen-semanal/baja").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/segmentacion/resumen-semanal/baja").permitAll()
                        // Reportes de distribucion de clientes (SCRUM-57, SCRUM-462): permiso propio de los
                        // perfiles de analisis comercial, asi que su regla va antes de la generica.
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/reportes/**")
                            .hasAuthority(REPORTES_CONSULTAR)
                        .requestMatchers("/api/segmentacion/reportes/**").denyAll()
                        .requestMatchers(HttpMethod.GET, "/api/segmentacion/**").hasAuthority(SEGMENTOS_CONSULTAR)
                        .requestMatchers("/api/segmentacion/**").hasAuthority(SEGMENTACION_CONFIGURAR)

                        // SCRUM-397: el saldo y los movimientos de un cliente, solo para el Administrador de CRM y el Agente.
                        .requestMatchers(HttpMethod.GET, "/api/fidelizacion/clientes/*/saldo")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAnyRole("ADMINISTRADOR_CRM", "AGENTE_ATENCION"),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(PUNTOS_CONSULTAR)))
                        // SCRUM-545 (RIO-CRM-04): la consulta de Marketplace y Ventas, solo con su token de servicio.
                        .requestMatchers(HttpMethod.GET, "/api/fidelizacion/ventas/clientes/*/puntos")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasRole(ClientesServicio.ROL),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(PUNTOS_CONSULTAR_VENTAS)))
                        // SCRUM-424: el ajuste manual del saldo, solo el Administrador de CRM con FIDELIZACION_CONFIGURAR.
                        .requestMatchers(HttpMethod.POST, "/api/fidelizacion/clientes/*/ajustes")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasRole("ADMINISTRADOR_CRM"),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(FIDELIZACION_CONFIGURAR)))
                        // SCRUM-464: la distribucion de niveles es una consulta interna que hace
                        // servicio-segmentacion para el reporte; no se expone a los usuarios por el Gateway,
                        // porque el Agente de Atencion tiene PUNTOS_CONSULTAR y el reporte no es para el.
                        .requestMatchers("/api/fidelizacion/reportes/**").denyAll()
                        .requestMatchers(HttpMethod.GET, "/api/fidelizacion/**").hasAuthority(PUNTOS_CONSULTAR)
                        .requestMatchers("/api/fidelizacion/**").hasAuthority(FIDELIZACION_CONFIGURAR)

                        // SCRUM-438: el historial del cliente con sus compras, solo el Administrador de CRM y el Agente.
                        .requestMatchers(HttpMethod.GET, "/api/interacciones/clientes/*/historial")
                            .access(org.springframework.security.authorization.AuthorizationManagers.allOf(
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAnyRole("ADMINISTRADOR_CRM", "AGENTE_ATENCION"),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(INTERACCIONES_CONSULTAR),
                                org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(INDICADORES_CONSULTAR)))
                        // SCRUM-639: el tiempo de resolucion de los KPIs (SCRUM-634) es una consulta interna de
                        // servicio-segmentacion; el Agente tiene INTERACCIONES_CONSULTAR y no debe verlo por aqui.
                        .requestMatchers("/api/interacciones/reportes/**").denyAll()
                        // SCRUM-713: monitoreo y reproceso de los eventos RIO-CRM-07, con el permiso operativo de la
                        // bitacora de eventos; va antes de la regla general, que dejaria pasar al Agente.
                        .requestMatchers("/api/interacciones/eventos/**").hasAuthority(EVENTOS_REPROCESAR)
                        .requestMatchers(HttpMethod.GET, "/api/interacciones/**").hasAuthority(INTERACCIONES_CONSULTAR)
                        .requestMatchers("/api/interacciones/**").hasAuthority(INTERACCIONES_REGISTRAR)

                        .anyRequest().denyAll())
                .addFilterBefore(new JwtAuthenticationFilter(jwtService, usuarioService, clientesServicio),
                        UsernamePasswordAuthenticationFilter.class)
                .addFilterBefore(new AuditoriaAccesoFilter(auditoriaService), JwtAuthenticationFilter.class)
                .addFilterAfter(new IdentidadHeadersFilter(), AuthorizationFilter.class);
        return http.build();
    }

    /**
     * SCRUM-743: un dashboard de KPIs (SCRUM-716) exige REPORTES_CONSULTAR, su propio permiso y, si se pide, uno más
     * (REPORTES_EXPORTAR para exportarlo). También sirve para las exportaciones de los KPIs (SCRUM-715):
     * REPORTES_CONSULTAR y REPORTES_EXPORTAR.
     */
    private static org.springframework.security.authorization.AuthorizationManager<
            org.springframework.security.web.access.intercept.RequestAuthorizationContext> dashboard(String... permisos) {
        java.util.List<org.springframework.security.authorization.AuthorizationManager<
                org.springframework.security.web.access.intercept.RequestAuthorizationContext>> requeridos =
                new java.util.ArrayList<>();
        requeridos.add(org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(REPORTES_CONSULTAR));
        for (String permiso : permisos) {
            requeridos.add(org.springframework.security.authorization.AuthorityAuthorizationManager.hasAuthority(permiso));
        }
        @SuppressWarnings("unchecked")
        var arreglo = requeridos.toArray(new org.springframework.security.authorization.AuthorizationManager[0]);
        return org.springframework.security.authorization.AuthorizationManagers.allOf(arreglo);
    }

    private static void escribirError(ObjectMapper objectMapper, HttpServletRequest solicitud,
                                      HttpServletResponse respuesta, int estado, String error, String mensaje)
            throws IOException {
        respuesta.setStatus(estado);
        respuesta.setContentType(MediaType.APPLICATION_JSON_VALUE);
        respuesta.setCharacterEncoding(StandardCharsets.UTF_8.name());
        objectMapper.writeValue(respuesta.getOutputStream(), ApiError.de(estado, error, mensaje, solicitud.getRequestURI()));
    }
}
