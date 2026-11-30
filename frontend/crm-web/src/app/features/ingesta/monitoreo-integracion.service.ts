import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, forkJoin, map } from 'rxjs';

/** Situación de un evento fallido: el broker o el publicador lo reintentan, o ya no (mensaje muerto). */
export type Situacion = 'REINTENTANDO' | 'MENSAJE_MUERTO' | 'RESUELTO';

export interface ResumenCalificaciones {
  dia: string;
  conteos: {
    recibidos: number;
    procesados: number;
    descartados: number;
    enCurso: number;
    fallidos: number;
    mensajesMuertos: number;
  };
  ultimoRecibido: string | null;
  sinEventosRecientes: boolean;
  horasSinEventos: number;
}

export interface ResumenAvisosRiesgo {
  dia: string;
  conteos: { generados: number; publicados: number; pendientes: number; fallidos: number; mensajesMuertos: number };
  ultimoPublicado: string | null;
  maxIntentos: number;
}

interface EntregaCalificacion {
  id: number;
  idEvento: string | null;
  idCompra: string | null;
  estado: string;
  situacion: Situacion | null;
  causa: string | null;
  recibidoEn: string;
  reprocesadoPor: string | null;
  pendiente: boolean;
}

interface AvisoRiesgo {
  secuencia: number;
  idEvento: string;
  clienteId: number;
  estado: string;
  situacion: Situacion | null;
  intentos: number;
  creadoEn: string;
  proximoIntento: string;
  ultimoError: string | null;
  reprocesadoPor: string | null;
}

export type TipoEvento = 'RIO-CRM-07' | 'RIO-CRM-08';

/** Un evento fallido de cualquiera de los dos flujos, como lo muestra la tabla del panel. */
export interface EventoFallido {
  tipo: TipoEvento;
  id: number;
  idEvento: string | null;
  referencia: string;
  situacion: Situacion | null;
  motivo: string | null;
  fecha: string;
  intentos: number | null;
  reprocesadoPor: string | null;
}

export interface Monitoreo {
  calificaciones: ResumenCalificaciones;
  avisos: ResumenAvisosRiesgo;
  fallidos: EventoFallido[];
}

const CALIFICACIONES = '/api/interacciones/eventos/calificaciones';
const AVISOS = '/api/comportamiento/eventos/salidas-riesgo';

/** SCRUM-730: datos del panel de monitoreo de la integración con Marketplace y Ventas (SCRUM-713). */
@Injectable({ providedIn: 'root' })
export class MonitoreoIntegracionService {
  private readonly http = inject(HttpClient);

  /** Resumen y fallidos del día (AAAA-MM-DD) de los dos flujos; sin día, el de hoy en la zona del CRM. */
  consultar(dia: string): Observable<Monitoreo> {
    const params = dia ? new HttpParams().set('dia', dia) : new HttpParams();
    return forkJoin({
      calificaciones: this.http.get<ResumenCalificaciones>(`${CALIFICACIONES}/resumen`, { params }),
      avisos: this.http.get<ResumenAvisosRiesgo>(`${AVISOS}/resumen`, { params }),
      entregas: this.http.get<EntregaCalificacion[]>(`${CALIFICACIONES}/fallidos`, { params }),
      conError: this.http.get<AvisoRiesgo[]>(`${AVISOS}/fallidos`, { params }),
    }).pipe(
      map(({ calificaciones, avisos, entregas, conError }) => ({
        calificaciones,
        avisos,
        fallidos: [...entregas.map(deCalificacion), ...conError.map(deAviso)].sort((a, b) =>
          b.fecha.localeCompare(a.fecha),
        ),
      })),
    );
  }

  /** El mensaje original tal como llegó o se publica. */
  contenido(evento: EventoFallido): Observable<string> {
    return this.http.get<{ contenido: string }>(this.ruta(evento)).pipe(map((detalle) => detalle.contenido));
  }

  reprocesar(evento: EventoFallido): Observable<unknown> {
    return this.http.post(`${this.ruta(evento)}/reprocesar`, {});
  }

  private ruta(evento: EventoFallido): string {
    return `${evento.tipo === 'RIO-CRM-07' ? CALIFICACIONES : AVISOS}/${evento.id}`;
  }
}

function deCalificacion(e: EntregaCalificacion): EventoFallido {
  return {
    tipo: 'RIO-CRM-07',
    id: e.id,
    idEvento: e.idEvento,
    referencia: e.idCompra ? `Compra ${e.idCompra}` : 'Sin compra legible',
    situacion: e.situacion,
    motivo: e.causa,
    fecha: e.recibidoEn,
    intentos: null,
    reprocesadoPor: e.reprocesadoPor,
  };
}

function deAviso(a: AvisoRiesgo): EventoFallido {
  return {
    tipo: 'RIO-CRM-08',
    id: a.secuencia,
    idEvento: a.idEvento,
    referencia: `Cliente ${a.clienteId}`,
    situacion: a.situacion,
    motivo: a.ultimoError,
    fecha: a.creadoEn,
    intentos: a.intentos,
    reprocesadoPor: a.reprocesadoPor,
  };
}
