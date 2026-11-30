import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject, signal } from '@angular/core';
import { Observable, tap } from 'rxjs';

export interface AlertaKpi {
  id: number;
  codigo: string;
  nombre: string;
  unidad: 'PORCENTAJE' | 'BOLIVIANOS' | 'HORAS';
  fecha: string;
  valor: number;
  meta: number;
  umbralAlerta: number;
  creadaEn: string;
  abierta: boolean;
  leidaEn: string | null;
}

const RUTA = '/api/segmentacion/reportes/alertas-kpi';

/** SCRUM-702: alertas de KPIs en rojo de la campana (SCRUM-666) y cuántas faltan leer. */
@Injectable({ providedIn: 'root' })
export class AlertasKpiService {
  private readonly http = inject(HttpClient);
  readonly noLeidas = signal(0);

  actualizarNoLeidas(): void {
    this.http.get<{ cantidad: number }>(`${RUTA}/no-leidas`).subscribe({
      next: ({ cantidad }) => this.noLeidas.set(cantidad),
      error: () => this.noLeidas.set(0),
    });
  }

  listar(): Observable<AlertaKpi[]> {
    return this.http.get<AlertaKpi[]>(RUTA, { params: new HttpParams().set('limite', 20) });
  }

  marcarLeida(alerta: AlertaKpi): Observable<void> {
    return this.http.post<void>(`${RUTA}/${alerta.id}/leida`, {}).pipe(tap(() => this.actualizarNoLeidas()));
  }
}

/** Valor con la unidad del KPI. */
export function formatoAlerta(valor: number, unidad: AlertaKpi['unidad']): string {
  const numero = valor.toLocaleString('es-BO', { maximumFractionDigits: 2 });
  return unidad === 'PORCENTAJE' ? `${numero} %` : unidad === 'HORAS' ? `${numero} h` : `Bs ${numero}`;
}
