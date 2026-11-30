import { HttpParams } from '@angular/common/http';

export interface FiltroDashboard {
  desde: string;
  hasta: string;
  segmento: string;
}

export function parametrosDashboard(filtro: FiltroDashboard | string): HttpParams {
  if (typeof filtro === 'string') return filtro ? new HttpParams().set('fecha', filtro) : new HttpParams();
  let params = new HttpParams().set('desde', filtro.desde).set('hasta', filtro.hasta);
  if (filtro.segmento) params = params.set('segmento', filtro.segmento);
  return params;
}

export function errorFiltroDashboard(filtro: FiltroDashboard): string | null {
  const fecha = (valor: string) => /^\d{4}-\d{2}-\d{2}$/.test(valor)
    && Number.isFinite(Date.parse(valor)) && new Date(valor).toISOString().slice(0, 10) === valor;
  if (!fecha(filtro.desde) || !fecha(filtro.hasta)) return 'Indique dos fechas válidas.';
  if (filtro.desde > filtro.hasta) return 'La fecha inicial no puede ser posterior a la final.';
  if ((Date.parse(filtro.hasta) - Date.parse(filtro.desde)) / 86400000 >= 366) return 'El periodo no puede superar 366 días.';
  if (filtro.segmento.length > 100) return 'El segmento no puede superar 100 caracteres.';
  return null;
}
