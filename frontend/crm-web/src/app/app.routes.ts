import { Routes } from '@angular/router';
import { historialClienteGuard, preferenciasGuard, saldoPuntosGuard } from './core/auth/auth.guards';
import { PreferenciasComponent } from './features/clientes/preferencias.component';
import { administradorFidelizacionGuard, administradorSegmentacionGuard, autenticadoGuard, invitadoGuard, permisoGuard } from './core/auth/auth.guards';
import { CriteriosComponent } from './features/segmentacion/criterios.component';
import { ReglasAcumulacionComponent } from './features/fidelizacion/reglas-acumulacion.component';
import { NivelesComponent } from './features/fidelizacion/niveles.component';
import { ClientesSegmentoComponent } from './features/segmentacion/clientes-segmento.component';
import { Permisos } from './core/auth/sesion';
import { RetencionCohortesComponent } from './features/analisis/retencion-cohortes.component';
import { ReporteComportamientoComponent } from './features/analisis/reporte-comportamiento.component';
import { DashboardComercialComponent } from './features/analisis/dashboard-comercial.component';
import { DashboardFidelizacionComponent } from './features/analisis/dashboard-fidelizacion.component';
import { PanelIndicadoresComponent } from './features/analisis/panel-indicadores.component';
import { ClientesKpiComponent } from './features/analisis/clientes-kpi.component';
import { IndicadoresClaveComponent } from './features/analisis/indicadores-clave.component';
import { DashboardClientesComponent } from './features/analisis/dashboard-clientes.component';
import { MetasKpiComponent } from './features/analisis/metas-kpi.component';
import { ReporteComparativoComponent } from './features/analisis/reporte-comparativo.component';
import { DashboardAtencionComponent } from './features/analisis/dashboard-atencion.component';
import { ReportesProgramadosComponent } from './features/analisis/reportes-programados.component';
import { ParametrosGeneralesComponent } from './features/admin/parametros-generales.component';
import { AccesoDenegadoComponent } from './features/acceso-denegado/acceso-denegado.component';
import { AuditoriaComponent } from './features/auditoria/auditoria.component';
import { BuscarClientesComponent } from './features/clientes/buscar-clientes.component';
import { ClientesInactivosComponent } from './features/clientes/clientes-inactivos.component';
import { ConsentimientoComponent } from './features/clientes/consentimiento.component';
import { EvolucionConsumoComponent } from './features/clientes/evolucion-consumo.component';
import { FichaIntegralComponent } from './features/clientes/ficha-integral.component';
import { HistorialCambiosComponent } from './features/clientes/historial-cambios.component';
import { HistorialSegmentosComponent } from './features/clientes/historial-segmentos.component';
import { HistorialComprasComponent } from './features/clientes/historial-compras.component';
import { SaldoPuntosComponent } from './features/clientes/saldo-puntos.component';
import { AjustePuntosComponent } from './features/clientes/ajuste-puntos.component';
import { InteraccionesClienteComponent } from './features/interacciones/interacciones-cliente.component';
import { HistorialClienteComponent } from './features/interacciones/historial-cliente.component';
import { NotificacionesComponent } from './features/interacciones/notificaciones.component';
import { SugerenciasComponent } from './features/clientes/sugerencias.component';
import { BitacoraIngestaComponent } from './features/ingesta/bitacora-ingesta.component';
import { MonitoreoIntegracionComponent } from './features/ingesta/monitoreo-integracion.component';
import { RolesComponent } from './features/admin/roles.component';
import { UsuariosComponent } from './features/admin/usuarios.component';
import { InicioComponent } from './features/inicio/inicio.component';
import { LayoutComponent } from './features/layout/layout.component';
import { LoginComponent } from './features/login/login.component';
import { RevisionPerfilesComponent } from './features/perfiles/revision-perfiles.component';

export const routes: Routes = [
  { path: 'login', component: LoginComponent, canActivate: [invitadoGuard] },
  {
    path: '',
    component: LayoutComponent,
    canActivate: [autenticadoGuard],
    children: [
      { path: 'clientes/:id/preferencias', component: PreferenciasComponent, canActivate: [preferenciasGuard] },
      { path: '', component: InicioComponent },
      { path: 'segmentacion/criterios', component: CriteriosComponent, canActivate: [administradorSegmentacionGuard] },
      { path: 'fidelizacion/reglas', component: ReglasAcumulacionComponent, canActivate: [administradorFidelizacionGuard] },
      { path: 'fidelizacion/niveles', component: NivelesComponent, canActivate: [administradorFidelizacionGuard] },
      {
        path: 'segmentacion/clientes',
        component: ClientesSegmentoComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.SEGMENTOS_CONSULTAR },
      },
      {
        path: 'clientes',
        component: BuscarClientesComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.CLIENTE_CONSULTAR },
      },
      {
        path: 'clientes/:id/ficha-integral',
        component: FichaIntegralComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.FICHA_INTEGRAL_CONSULTAR },
      },
      {
        path: 'clientes/:id/historial',
        component: HistorialCambiosComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.CLIENTE_CONSULTAR },
      },
      {
        path: 'clientes/:id/historial-segmentos',
        component: HistorialSegmentosComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.SEGMENTOS_CONSULTAR },
      },
      {
        path: 'clientes/:id/consentimiento',
        component: ConsentimientoComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.CLIENTE_CONSULTAR },
      },
      {
        path: 'clientes/:id/compras',
        component: HistorialComprasComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.INDICADORES_CONSULTAR },
      },
      {
        path: 'clientes/:id/evolucion-consumo',
        component: EvolucionConsumoComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.EVOLUCION_CONSUMO_CONSULTAR },
      },
      {
        path: 'clientes/:id/puntos',
        component: SaldoPuntosComponent,
        canActivate: [saldoPuntosGuard],
      },
      // SCRUM-426: ajuste manual del saldo, solo el Administrador de CRM.
      { path: 'clientes/:id/ajuste-puntos', component: AjustePuntosComponent, canActivate: [administradorFidelizacionGuard] },
      // SCRUM-439: interacciones y compras del cliente para atenderlo, Administrador de CRM y Agente.
      { path: 'clientes/:id/historial-atencion', component: HistorialClienteComponent, canActivate: [historialClienteGuard] },
      // SCRUM-430: historial de interacciones del cliente, para los tres roles.
      {
        path: 'clientes/:id/interacciones',
        component: InteraccionesClienteComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.INTERACCIONES_CONSULTAR },
      },
      // SCRUM-459: interacciones asignadas al usuario, Administrador de CRM y Agente.
      {
        path: 'notificaciones',
        component: NotificacionesComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.INTERACCIONES_REGISTRAR },
      },
      {
        path: 'clientes/:id/sugerencias',
        component: SugerenciasComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.SUGERENCIAS_CONSULTAR },
      },
      {
        path: 'clientes-inactivos',
        component: ClientesInactivosComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.INDICADORES_CONSULTAR },
      },
      {
        path: 'analisis/cohortes',
        component: RetencionCohortesComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.INDICADORES_CONSULTAR },
      },
      // SCRUM-59 (SCRUM-477): panel de indicadores, con el permiso de los reportes.
      {
        path: 'analisis/panel',
        component: PanelIndicadoresComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.REPORTES_CONSULTAR },
      },
      // SCRUM-711: KPIs comparados con el periodo anterior, con el permiso de los reportes (SCRUM-639).
      {
        path: 'analisis/kpis',
        component: IndicadoresClaveComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.REPORTES_CONSULTAR },
      },
      // SCRUM-714: clientes que componen un KPI, con el permiso de los reportes.
      {
        path: 'analisis/kpis/:codigo/clientes',
        component: ClientesKpiComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.REPORTES_CONSULTAR },
      },
      // SCRUM-661: dashboard de clientes, con el permiso de los reportes (criterio 4).
      {
        path: 'analisis/dashboard-clientes',
        component: DashboardClientesComponent,
        canActivate: [permisoGuard],
        data: { permisos: [Permisos.REPORTES_CONSULTAR, Permisos.DASHBOARD_CLIENTES] },
      },
      // SCRUM-695: metas y umbrales de los KPIs (SCRUM-665); el servidor exige además REPORTES_CONSULTAR.
      {
        path: 'analisis/metas-kpi',
        component: MetasKpiComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.KPI_METAS_CONFIGURAR },
      },
      // SCRUM-62: comparativo entre periodos, con el permiso de los reportes (SCRUM-500).
      {
        path: 'analisis/comparativo',
        component: ReporteComparativoComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.REPORTES_CONSULTAR },
      },
      // SCRUM-664: dashboard de atención, con el permiso de los reportes.
      {
        path: 'analisis/dashboard-atencion',
        component: DashboardAtencionComponent,
        canActivate: [permisoGuard],
        data: { permisos: [Permisos.REPORTES_CONSULTAR, Permisos.DASHBOARD_ATENCION] },
      },
      // SCRUM-61: reportes programados; el servidor exige además consultar y exportar.
      {
        path: 'analisis/programaciones',
        component: ReportesProgramadosComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.REPORTES_PROGRAMAR },
      },
      // SCRUM-58: reporte de comportamiento de compra, con el permiso de los reportes (SCRUM-462).
      {
        path: 'analisis/comportamiento',
        component: ReporteComportamientoComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.REPORTES_CONSULTAR },
      },
      // SCRUM-662: dashboard comercial, con el permiso de los reportes.
      {
        path: 'analisis/dashboard-comercial',
        component: DashboardComercialComponent,
        canActivate: [permisoGuard],
        data: { permisos: [Permisos.REPORTES_CONSULTAR, Permisos.DASHBOARD_COMERCIAL] },
      },
      // SCRUM-663: dashboard de fidelización, con el permiso de los reportes.
      {
        path: 'analisis/dashboard-fidelizacion',
        component: DashboardFidelizacionComponent,
        canActivate: [permisoGuard],
        data: { permisos: [Permisos.REPORTES_CONSULTAR, Permisos.DASHBOARD_FIDELIZACION] },
      },
      {
        path: 'perfiles/revision',
        component: RevisionPerfilesComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.CLIENTE_CONSULTAR },
      },
      {
        path: 'eventos',
        component: BitacoraIngestaComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.EVENTOS_REPROCESAR },
      },
      // SCRUM-713: monitoreo de la integración con Marketplace y Ventas (RIO-CRM-07 y RIO-CRM-08).
      {
        path: 'eventos/monitoreo',
        component: MonitoreoIntegracionComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.EVENTOS_REPROCESAR },
      },
      // SCRUM-516: parámetros generales del CRM; el servicio exige además el rol de Administrador de CRM.
      {
        path: 'admin/parametros',
        component: ParametrosGeneralesComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.PARAMETROS_CONFIGURAR },
      },
      {
        path: 'admin/usuarios',
        component: UsuariosComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.USUARIOS_ADMINISTRAR },
      },
      {
        path: 'admin/roles',
        component: RolesComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.USUARIOS_ADMINISTRAR },
      },
      {
        path: 'admin/auditoria',
        component: AuditoriaComponent,
        canActivate: [permisoGuard],
        data: { permiso: Permisos.AUDITORIA_CONSULTAR },
      },
      { path: 'acceso-denegado', component: AccesoDenegadoComponent },
    ],
  },
  { path: '**', redirectTo: '' },
];
