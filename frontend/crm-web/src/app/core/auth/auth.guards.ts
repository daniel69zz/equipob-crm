import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';

/** Solo deja pasar si hay una sesión vigente; si no, envía al inicio de sesión. */
export const autenticadoGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  return auth.estaAutenticado() ? true : inject(Router).createUrlTree(['/login']);
};

/**
 * Exige el permiso indicado en la ruta: `data: { permiso: 'USUARIOS_ADMINISTRAR' }`, o todos los de
 * `data: { permisos: [...] }` (SCRUM-744: un dashboard exige el permiso de reportes y el suyo).
 * Sin el permiso, envía a la pantalla de acceso denegado.
 */
export const permisoGuard: CanActivateFn = (ruta) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (!auth.estaAutenticado()) {
    return router.createUrlTree(['/login']);
  }
  const permiso = ruta.data['permiso'] as string | undefined;
  const requeridos = (ruta.data['permisos'] as string[] | undefined) ?? (permiso ? [permiso] : []);
  return requeridos.every((p) => auth.tienePermiso(p)) ? true : router.createUrlTree(['/acceso-denegado']);
};

/** Evita mostrar el inicio de sesión a quien ya tiene una sesión vigente. */
export const invitadoGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  return auth.estaAutenticado() ? inject(Router).createUrlTree(['/']) : true;
};

/** SCRUM-47: saldo y movimientos de puntos, solo para el Administrador de CRM y el Agente. */
export const saldoPuntosGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  return auth.puedeConsultarSaldoPuntos() ? true : router.createUrlTree(['/acceso-denegado']);
};

/** SCRUM-53: historial del cliente con sus compras, para el Administrador de CRM y el Agente de Atención. */
export const historialClienteGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  return auth.puedeConsultarHistorialCliente() ? true : router.createUrlTree(['/acceso-denegado']);
};

export const preferenciasGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (!auth.estaAutenticado()) return router.createUrlTree(['/login']);
  return auth.puedeConsultarPreferencias() ? true : router.createUrlTree(['/acceso-denegado']);
};

/** SCRUM-25 exige también el rol, aunque otro rol reciba por error el permiso. */
export const administradorSegmentacionGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  return auth.estaAutenticado() && auth.sesion()?.rol === 'ADMINISTRADOR_CRM' && auth.tienePermiso('SEGMENTACION_CONFIGURAR')
    ? true : inject(Router).createUrlTree(['/acceso-denegado']);
};

/** SCRUM-46: la configuración del programa de puntos exige el rol de Administrador de CRM y su permiso. */
export const administradorFidelizacionGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  return auth.estaAutenticado() && auth.sesion()?.rol === 'ADMINISTRADOR_CRM' && auth.tienePermiso('FIDELIZACION_CONFIGURAR')
    ? true : inject(Router).createUrlTree(['/acceso-denegado']);
};
