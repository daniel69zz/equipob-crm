import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';

/**
 * Calificación post-compra que el cliente dejó en Marketplace y Ventas (RIO-CRM-07, SCRUM-643,
 * docs/interacciones/calificaciones-compra.md).
 */
export interface CalificacionCompra {
  idCompra: string;
  /** De 1 a 5 estrellas. */
  puntaje: number;
  comentario: string | null;
  calificadaEn: string;
  /** Reclamo creado automáticamente si la calificación fue de 1 o 2, o null. */
  reclamoId: number | null;
}

@Injectable({ providedIn: 'root' })
export class CalificacionesService {
  private readonly http = inject(HttpClient);

  /** Calificaciones del cliente, de la más reciente a la más antigua (SCRUM-649). */
  delCliente(clienteId: number, limite = 5): Observable<CalificacionCompra[]> {
    const params = new HttpParams().set('limite', limite);
    return this.http.get<CalificacionCompra[]>(`/api/interacciones/clientes/${clienteId}/calificaciones`, { params });
  }
}
