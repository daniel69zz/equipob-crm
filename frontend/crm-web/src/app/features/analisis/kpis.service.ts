import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

export type UnidadKpi = 'PORCENTAJE' | 'BOLIVIANOS' | 'HORAS';
export type SentidoKpi = 'SUBE' | 'BAJA';
export type TendenciaKpi = 'MEJORA' | 'EMPEORA' | 'IGUAL';

/** Valor de un día; sin datos, `valor` es null y `motivo` dice por qué (nunca 0). */
export interface PuntoKpi {
  fecha: string;
  valor: number | null;
  numerador: number | null;
  denominador: number | null;
  sinDatos: boolean;
  motivo: 'SIN_DATOS' | 'NO_DISPONIBLE' | 'FUENTE_PENDIENTE' | null;
}

/** Comparación con el periodo anterior de igual duración (SCRUM-711). */
export interface ComparacionKpi {
  anteriorDesde: string;
  anteriorHasta: string;
  actual: { fecha: string; valor: number } | null;
  anterior: { fecha: string; valor: number } | null;
  /** En la unidad del KPI (puntos porcentuales, Bs u horas). */
  variacion: number | null;
  variacionPorcentual: number | null;
  tendencia: TendenciaKpi | null;
  comparable: boolean;
  motivo: string | null;
}

export interface Kpi {
  codigo: string;
  nombre: string;
  formula: string;
  fuente: string;
  unidad: UnidadKpi;
  sentido: SentidoKpi;
  serie: PuntoKpi[];
  comparacion: ComparacionKpi;
}

export interface SerieKpis {
  desde: string;
  hasta: string;
  kpis: Kpi[];
}

/** KPIs del CRM por rango de fechas (SCRUM-634, GET /api/segmentacion/reportes/kpis). */
@Injectable({ providedIn: 'root' })
export class KpisService {
  private readonly http = inject(HttpClient);

  consultar(desde?: string, hasta?: string): Observable<SerieKpis> {
    let params = new HttpParams();
    if (desde) { params = params.set('desde', desde); }
    if (hasta) { params = params.set('hasta', hasta); }
    return this.http.get<SerieKpis>('/api/segmentacion/reportes/kpis', { params });
  }
}

/** Valor con su unidad: 62,00 %, Bs 350,00 o 37,5 h. */
export function formatoKpi(valor: number, unidad: UnidadKpi): string {
  const numero = valor.toLocaleString('es-BO', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  return unidad === 'PORCENTAJE' ? `${numero} %` : unidad === 'BOLIVIANOS' ? `Bs ${numero}` : `${numero} h`;
}
