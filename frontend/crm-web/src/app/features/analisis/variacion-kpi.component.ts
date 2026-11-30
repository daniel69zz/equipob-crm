import { Component, computed, input } from '@angular/core';
import { ComparacionKpi, UnidadKpi } from './kpis.service';

/**
 * Variación de un KPI frente al periodo anterior (SCRUM-721, criterio de aceptación 2 de SCRUM-711): flecha hacia
 * arriba o abajo según el valor suba o baje, en verde si el KPI mejora según su sentido (sube la retención, baja el
 * riesgo) y en rojo si empeora. Sin fotografías en el periodo anterior muestra «sin datos para comparar» (criterio 3).
 * Lo reutilizan los dashboards de KPIs.
 */
@Component({
  selector: 'app-variacion-kpi',
  standalone: true,
  template: `
    @if (comparacion().comparable) {
      <span [class]="'variacion ' + clase()" [attr.aria-label]="descripcion()">
        <span aria-hidden="true">{{ flecha() }}</span> {{ texto() }}
      </span>
    } @else {
      <span class="variacion sin-datos">{{ comparacion().motivo?.toLowerCase() }}</span>
    }
  `,
  styles: `
    .variacion { display: inline-flex; gap: .25rem; align-items: center; font-size: .85rem; font-weight: 600; }
    .mejora { color: #067647; }
    .empeora { color: #b42318; }
    .igual, .sin-datos { color: var(--color-texto-suave); font-weight: 400; }
  `,
})
export class VariacionKpiComponent {
  readonly comparacion = input.required<ComparacionKpi>();
  readonly unidad = input.required<UnidadKpi>();

  readonly clase = computed(() => (this.comparacion().tendencia ?? 'IGUAL').toLowerCase());

  readonly flecha = computed(() => {
    const variacion = this.comparacion().variacion ?? 0;
    return variacion > 0 ? '▲' : variacion < 0 ? '▼' : '=';
  });

  /** «+8,00 pp (+12,9 %)», «−Bs 20,00 (−5,7 %)» o «+2,50 h». */
  readonly texto = computed(() => {
    const c = this.comparacion();
    const variacion = c.variacion ?? 0;
    const signo = variacion > 0 ? '+' : variacion < 0 ? '−' : '';
    const absoluto = Math.abs(variacion).toLocaleString('es-BO', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
    const unidad = this.unidad();
    const enUnidad = unidad === 'PORCENTAJE' ? `${signo}${absoluto} pp` : unidad === 'BOLIVIANOS'
      ? `${signo}Bs ${absoluto}` : `${signo}${absoluto} h`;
    if (c.variacionPorcentual === null) { return enUnidad; }
    const porcentual = Math.abs(c.variacionPorcentual).toLocaleString('es-BO', { maximumFractionDigits: 1 });
    return `${enUnidad} (${signo}${porcentual} %)`;
  });

  readonly descripcion = computed(() => {
    const tendencia = this.comparacion().tendencia;
    const estado = tendencia === 'MEJORA' ? 'mejora' : tendencia === 'EMPEORA' ? 'empeora' : 'sin cambios';
    return `${this.texto()} frente al periodo anterior: ${estado}`;
  });
}
