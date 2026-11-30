import { FiltroDashboard, parametrosDashboard } from './filtros-dashboard';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { MOTIVOS, Periodo, TarjetaDashboard } from './dashboard-clientes.service';

export interface TarjetaAtencion extends Omit<TarjetaDashboard, 'codigo' | 'unidad'> {
  codigo: 'K6' | 'K7' | 'ABIERTAS';
  unidad: 'PORCENTAJE' | 'HORAS' | 'INTERACCIONES';
}

export interface PorTipo {
  tipo: 'CONSULTA' | 'RECLAMO';
  abiertas: number;
  enProceso: number;
}

export interface CargaAgente {
  agente: string;
  asignado: boolean;
  porTipo: PorTipo[];
  total: number;
}

export interface DashboardAtencion {
  fecha: string;
  periodo: Periodo;
  periodoAnterior: Periodo;
  disponible: boolean;
  tarjetas: TarjetaAtencion[];
  carga: CargaAgente[];
  reclamosPorCalificacion: number;
}

export { MOTIVOS };

/** SCRUM-689: datos del dashboard de atención (SCRUM-664). */
@Injectable({ providedIn: 'root' })
export class DashboardAtencionService {
  private readonly http = inject(HttpClient);

  consultar(fecha: string | FiltroDashboard): Observable<DashboardAtencion> {
    const params = parametrosDashboard(fecha);
    return this.http.get<DashboardAtencion>('/api/segmentacion/reportes/dashboard-atencion', { params });
  }
}

/** CSAT en porcentaje, resolución en horas o cantidad de interacciones; sin valor, «Sin datos». */
export function formatoAtencion(valor: number | null, unidad: TarjetaAtencion['unidad']): string {
  if (valor === null || valor === undefined) {
    return 'Sin datos';
  }
  const numero = valor.toLocaleString('es-BO', { maximumFractionDigits: 1 });
  return unidad === 'PORCENTAJE' ? `${numero} %` : unidad === 'HORAS' ? `${numero} h` : numero;
}
