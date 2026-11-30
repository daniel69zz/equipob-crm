import { FiltroDashboard, parametrosDashboard } from './filtros-dashboard';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { MOTIVOS, Periodo, TarjetaDashboard } from './dashboard-clientes.service';

export interface TarjetaFidelizacion extends Omit<TarjetaDashboard, 'codigo' | 'unidad'> {
  codigo: 'K5' | 'EMITIDOS' | 'REDIMIDOS' | 'CADUCADOS';
  unidad: 'PORCENTAJE' | 'PUNTOS';
}

/** Puntos de un mes (AAAA-MM) por tipo de movimiento; los ajustes manuales van aparte. */
export interface PuntosMes {
  mes: string;
  emitidos: number;
  redimidos: number;
  revertidos: number;
  caducados: number;
  ajustesNetos: number;
}

/** {@code nivel} nulo: clientes con puntos que todavía no alcanzan un nivel. */
export interface ConteoNivel {
  nivel: 'BRONCE' | 'PLATA' | 'ORO' | null;
  clientes: number;
}

export interface AjustesPeriodo {
  cantidad: number;
  sumados: number;
  restados: number;
}

export interface DashboardFidelizacion {
  fecha: string;
  periodo: Periodo;
  periodoAnterior: Periodo;
  disponible: boolean;
  tarjetas: TarjetaFidelizacion[];
  meses: PuntosMes[];
  niveles: ConteoNivel[];
  clientesConPuntos: number;
  ajustes: AjustesPeriodo | null;
}

export { MOTIVOS };

/** SCRUM-682: datos del dashboard de fidelización (SCRUM-663). */
@Injectable({ providedIn: 'root' })
export class DashboardFidelizacionService {
  private readonly http = inject(HttpClient);

  consultar(fecha: string | FiltroDashboard): Observable<DashboardFidelizacion> {
    const params = parametrosDashboard(fecha);
    return this.http.get<DashboardFidelizacion>('/api/segmentacion/reportes/dashboard-fidelizacion', { params });
  }
}

/** Porcentaje con un decimal o puntos enteros; sin valor, «Sin datos». */
export function formatoFidelizacion(valor: number | null, unidad: TarjetaFidelizacion['unidad']): string {
  if (valor === null || valor === undefined) {
    return 'Sin datos';
  }
  return unidad === 'PORCENTAJE'
    ? `${valor.toLocaleString('es-BO', { minimumFractionDigits: 1, maximumFractionDigits: 1 })} %`
    : `${valor.toLocaleString('es-BO', { maximumFractionDigits: 0 })} pts`;
}
