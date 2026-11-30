import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

export interface ClienteDelKpi {
  clienteId: number;
  nombre: string | null;
  segmento: string | null;
  valor: number;
}

export interface DetalleKpi {
  codigo: string;
  nombre: string;
  valor: string;
  desde: string;
  hasta: string;
  segmento: string | null;
  segmentos: string[];
  disponible: boolean;
  total: number;
  pagina: number;
  tamanio: number;
  clientes: ClienteDelKpi[];
  nombresDisponibles: boolean;
}

export interface FiltroDetalle {
  desde: string;
  hasta: string;
  segmento: string;
  pagina: number;
  soloClientesDelPeriodo?: boolean;
}

/** SCRUM-734: clientes que componen un KPI (SCRUM-714). */
@Injectable({ providedIn: 'root' })
export class ClientesKpiService {
  private readonly http = inject(HttpClient);

  consultar(codigo: string, filtro: FiltroDetalle, tamanio: number): Observable<DetalleKpi> {
    let params = new HttpParams().set('pagina', filtro.pagina).set('tamanio', tamanio);
    for (const clave of ['desde', 'hasta', 'segmento'] as const) {
      if (filtro[clave]) {
        params = params.set(clave, filtro[clave]);
      }
    }
    if (filtro.soloClientesDelPeriodo) params = params.set('soloClientesDelPeriodo', true);
    return this.http.get<DetalleKpi>(`/api/segmentacion/reportes/kpis/${codigo}/clientes`, { params });
  }
}
