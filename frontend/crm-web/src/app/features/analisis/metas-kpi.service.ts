import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';

export type UnidadKpi = 'PORCENTAJE' | 'BOLIVIANOS' | 'HORAS';
export type SentidoKpi = 'SUBE' | 'BAJA';
export type ColorSemaforo = 'VERDE' | 'AMARILLO' | 'ROJO' | 'GRIS';

/** Meta y umbral de alerta de un KPI (SCRUM-693). Sin meta: meta, umbralAlerta y version nulos. */
export interface MetaKpi {
  codigo: string;
  nombre: string;
  unidad: UnidadKpi;
  sentido: SentidoKpi;
  meta: number | null;
  umbralAlerta: number | null;
  version: number | null;
  actualizadoPor: string | null;
  actualizadoEn: string | null;
}

/** Un cambio de meta registrado en la auditoría (criterio 1 de SCRUM-665 y de SCRUM-718). */
export interface CambioMetaKpi {
  fecha: string;
  usuario: string;
  operacion: 'KPI_META_CONFIGURADA' | 'KPI_META_ELIMINADA';
  codigo: string;
  metaAnterior: number | null;
  umbralAnterior: number | null;
  metaNueva: number | null;
  umbralNuevo: number | null;
  /** Versión de la meta tras el cambio; nula si se quitó. */
  version: number | null;
}

/** Color del KPI en los dashboards según su último valor (SCRUM-694). */
export interface SemaforoKpi {
  color: ColorSemaforo;
  fecha: string | null;
  valor: number | null;
  meta: number | null;
  umbralAlerta: number | null;
  motivo: 'SIN_META' | 'SIN_DATOS' | null;
}

/** Lo que usan las tarjetas de los dashboards de cada KPI de GET /api/segmentacion/reportes/kpis. */
export interface KpiConSemaforo {
  codigo: string;
  nombre: string;
  unidad: UnidadKpi;
  sentido: SentidoKpi;
  semaforo: SemaforoKpi;
}

export interface SerieKpisConSemaforo {
  desde: string;
  hasta: string;
  kpis: KpiConSemaforo[];
}

const BASE = '/api/segmentacion/reportes/kpis';

/** Metas y umbrales de los KPIs (SCRUM-665) y el semáforo que pintan los dashboards (SCRUM-696). */
@Injectable({ providedIn: 'root' })
export class MetasKpiService {
  private readonly http = inject(HttpClient);

  listar() {
    return this.http.get<MetaKpi[]>(`${BASE}/metas`);
  }

  historial() {
    return this.http.get<CambioMetaKpi[]>(`${BASE}/metas/historial`);
  }

  /** SCRUM-753: los cambios de la meta y el umbral de un KPI, del más reciente al más antiguo (SCRUM-718). */
  historialKpi(codigo: string) {
    return this.http.get<CambioMetaKpi[]>(`${BASE}/metas/${codigo}/historial`);
  }

  guardar(codigo: string, meta: number, umbralAlerta: number, version: number | null) {
    return this.http.put<MetaKpi>(`${BASE}/metas/${codigo}`, { meta, umbralAlerta, version });
  }

  quitar(codigo: string, version: number | null) {
    const params = version == null ? undefined : new HttpParams().set('version', version);
    return this.http.delete<MetaKpi>(`${BASE}/metas/${codigo}`, { params });
  }

  /** Los KPIs de los últimos 30 días cerrados con el semáforo de su último valor. */
  semaforos() {
    return this.http.get<SerieKpisConSemaforo>(BASE);
  }
}

/** Valor en la unidad del KPI: 62,5 %, Bs 350,00 o 48,0 h. */
export function formatoValorKpi(valor: number | null, unidad: UnidadKpi): string {
  if (valor == null) return '—';
  const numero = (decimales: number) =>
    valor.toLocaleString('es-BO', { minimumFractionDigits: decimales, maximumFractionDigits: decimales });
  switch (unidad) {
    case 'PORCENTAJE': return `${numero(1)} %`;
    case 'BOLIVIANOS': return `Bs ${numero(2)}`;
    case 'HORAS': return `${numero(1)} h`;
  }
}

/** Símbolo de la unidad para las etiquetas de los campos. */
export function simboloUnidad(unidad: UnidadKpi): string {
  return unidad === 'PORCENTAJE' ? '%' : unidad === 'BOLIVIANOS' ? 'Bs' : 'h';
}

/**
 * La misma regla del servicio (ReglasMetaKpi): devuelve el motivo del rechazo o null. Se valida antes de enviar para
 * dar el mensaje al lado del campo; el servidor lo vuelve a comprobar.
 */
export function validarMetaKpi(kpi: Pick<MetaKpi, 'unidad' | 'sentido'>, meta: number | null,
                               umbral: number | null): string | null {
  if (meta == null || umbral == null || Number.isNaN(meta) || Number.isNaN(umbral)) {
    return 'Indique la meta y el umbral de alerta.';
  }
  if (meta < 0 || umbral < 0) return 'La meta y el umbral de alerta no pueden ser negativos.';
  if (!conDosDecimales(meta) || !conDosDecimales(umbral)) return 'Use como máximo 2 decimales.';
  if (kpi.unidad === 'PORCENTAJE' && (meta > 100 || umbral > 100)) {
    return 'Es un porcentaje: la meta y el umbral de alerta no pueden pasar de 100.';
  }
  if (kpi.sentido === 'SUBE' && umbral >= meta) {
    return 'Este KPI mejora cuando sube: el umbral de alerta debe ser menor que la meta.';
  }
  if (kpi.sentido === 'BAJA' && umbral <= meta) {
    return 'Este KPI mejora cuando baja: el umbral de alerta debe ser mayor que la meta.';
  }
  return null;
}

function conDosDecimales(valor: number) {
  return Math.abs(Math.round(valor * 100) - valor * 100) < 1e-6;
}
