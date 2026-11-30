import { FiltroDashboard, parametrosDashboard } from './filtros-dashboard';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { MOTIVOS, Periodo, TarjetaDashboard } from './dashboard-clientes.service';

export interface TarjetaComercial extends Omit<TarjetaDashboard, 'codigo' | 'unidad'> {
  codigo: 'K3' | 'K4' | 'FRECUENCIA';
  unidad: 'BOLIVIANOS' | 'COMPRAS_POR_CLIENTE';
}

export interface VentaCategoria {
  categoria: string;
  compras: number;
  monto: number;
  sinCategoria: boolean;
}

export interface ClienteValor {
  clienteId: number;
  compras: number;
  monto: number;
}

export interface DashboardComercial {
  fecha: string;
  periodo: Periodo;
  periodoAnterior: Periodo;
  disponible: boolean;
  tarjetas: TarjetaComercial[];
  categorias: VentaCategoria[];
  clientesTop: ClienteValor[];
  comprasAnuladas: number;
}

export { MOTIVOS };

/** SCRUM-675: datos del dashboard comercial (SCRUM-662). */
@Injectable({ providedIn: 'root' })
export class DashboardComercialService {
  private readonly http = inject(HttpClient);

  consultar(fecha: string | FiltroDashboard): Observable<DashboardComercial> {
    const params = parametrosDashboard(fecha);
    return this.http.get<DashboardComercial>('/api/segmentacion/reportes/dashboard-comercial', { params });
  }
}

/** Bolivianos con dos decimales o compras por cliente con uno; sin valor, «Sin datos». */
export function formatoComercial(valor: number | null, unidad: TarjetaComercial['unidad']): string {
  if (valor === null || valor === undefined) {
    return 'Sin datos';
  }
  return unidad === 'BOLIVIANOS'
    ? `Bs ${valor.toLocaleString('es-BO', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
    : `${valor.toLocaleString('es-BO', { minimumFractionDigits: 1, maximumFractionDigits: 1 })} compras por cliente`;
}
