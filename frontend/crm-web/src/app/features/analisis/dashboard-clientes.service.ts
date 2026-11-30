import { FiltroDashboard, parametrosDashboard } from './filtros-dashboard';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

export type Tendencia = 'MEJORA' | 'EMPEORA' | 'IGUAL';
export type MotivoSinValor = 'SIN_DATOS' | 'NO_DISPONIBLE' | 'FUENTE_PENDIENTE';

export interface TarjetaDashboard {
  codigo: 'ACTIVOS' | 'NUEVOS' | 'K1' | 'K2';
  nombre: string;
  unidad: 'CLIENTES' | 'PORCENTAJE';
  sentido: 'SUBE' | 'BAJA';
  valor: number | null;
  anterior: number | null;
  variacion: number | null;
  variacionPorcentual: number | null;
  tendencia: Tendencia | null;
  cantidad: number | null;
  motivo: MotivoSinValor | null;
}

export interface Periodo {
  desde: string;
  hasta: string;
}

export interface PuntoMes {
  mes: string;
  valor: number | null;
  fecha: string | null;
}

export interface DashboardClientes {
  fecha: string;
  periodo: Periodo;
  periodoAnterior: Periodo;
  tarjetas: TarjetaDashboard[];
  retencionMensual: PuntoMes[];
}

export interface ClienteEnRiesgo {
  clienteId: number;
  puntaje: number;
  diasSinComprar: number;
  ultimaCompra: string | null;
  enSeguimientoDesde: string | null;
}

/** SCRUM-669: datos del dashboard de clientes (SCRUM-661). */
@Injectable({ providedIn: 'root' })
export class DashboardClientesService {
  private readonly http = inject(HttpClient);

  /** El dashboard al cierre de {@code fecha} (AAAA-MM-DD); sin fecha, el último día cerrado. */
  consultar(fecha: string | FiltroDashboard): Observable<DashboardClientes> {
    const params = parametrosDashboard(fecha);
    return this.http.get<DashboardClientes>('/api/segmentacion/reportes/dashboard-clientes', { params });
  }

  /** SCRUM-671: clientes en riesgo de abandono alto, del más riesgoso al menos (criterio 3). */
  clientesEnRiesgo(): Observable<{ clientes: ClienteEnRiesgo[]; total: number }> {
    const params = new HttpParams().set('riesgoAbandono', 'ALTO').set('tamanio', 100);
    return this.http
      .get<{ content: ClienteEnRiesgo[]; total: number }>('/api/comportamiento/clientes', { params })
      .pipe(map((pagina) => ({ clientes: pagina.content, total: pagina.total })));
  }
}

/** Valor de una tarjeta: porcentaje con un decimal o cantidad de clientes. */
export function formatoTarjeta(valor: number | null, unidad: TarjetaDashboard['unidad']): string {
  if (valor === null || valor === undefined) {
    return '—';
  }
  return unidad === 'PORCENTAJE'
    ? `${valor.toLocaleString('es-BO', { minimumFractionDigits: 1, maximumFractionDigits: 1 })} %`
    : valor.toLocaleString('es-BO');
}

export const MOTIVOS: Record<MotivoSinValor, string> = {
  SIN_DATOS: 'Sin datos en el periodo',
  NO_DISPONIBLE: 'Fuente no disponible',
  FUENTE_PENDIENTE: 'Fuente pendiente',
};
