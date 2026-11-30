import { DatePipe } from '@angular/common';
import { Component, computed, input } from '@angular/core';
import { ColorSemaforo, KpiConSemaforo, formatoValorKpi } from './metas-kpi.service';

const ETIQUETAS: Record<ColorSemaforo, string> = {
  VERDE: 'Cumple la meta',
  AMARILLO: 'Entre el umbral y la meta',
  ROJO: 'Pasa el umbral de alerta',
  GRIS: 'Sin semáforo',
};

/**
 * Tarjeta de un KPI pintada con su semáforo (SCRUM-696, criterios 3 y 4 de SCRUM-665): verde si cumple la meta,
 * amarilla si está entre el umbral y la meta, roja si pasa el umbral y gris si el KPI no tiene meta o no tiene datos.
 * El color no es la única señal: la tarjeta también dice el estado en texto. Es reutilizable en todos los dashboards
 * de KPIs: recibe el KPI tal como lo devuelve GET /api/segmentacion/reportes/kpis.
 */
@Component({
  selector: 'app-tarjeta-kpi',
  standalone: true,
  imports: [DatePipe],
  template: `
    <article class="tarjeta kpi" [class]="'semaforo-' + color()" [attr.aria-label]="kpi().codigo + ' ' + kpi().nombre">
      <header>
        <span class="codigo">{{ kpi().codigo }}</span> {{ kpi().nombre }}
      </header>
      <p class="valor">{{ valor(kpi().semaforo.valor) }}</p>
      <p class="estado"><span class="punto" aria-hidden="true"></span>{{ estado() }}</p>
      @if (kpi().semaforo.meta != null) {
        <p class="detalle">Meta {{ valor(kpi().semaforo.meta) }} · alerta {{ valor(kpi().semaforo.umbralAlerta) }}</p>
      }
      @if (kpi().semaforo.fecha) {
        <p class="detalle">Al {{ kpi().semaforo.fecha | date: 'dd/MM/yyyy' }}</p>
      }
      <ng-content />
    </article>
  `,
  styles: `
    :host { display: block; }
    .kpi { padding: 1rem 1.25rem; display: flex; flex-direction: column; gap: .3rem; height: 100%;
      border-left: 6px solid var(--semaforo); background: var(--fondo-semaforo, var(--color-superficie)); }
    header { font-weight: 600; font-size: .95rem; }
    .codigo { color: var(--color-texto-suave); margin-right: .25rem; }
    .valor { margin: 0; font-size: 1.6rem; font-weight: 700; font-variant-numeric: tabular-nums; }
    .estado { margin: 0; font-size: .85rem; font-weight: 600; display: flex; align-items: center; gap: .4rem; }
    .punto { width: .7rem; height: .7rem; border-radius: 50%; background: var(--semaforo); flex: none; }
    .detalle { margin: 0; font-size: .8rem; color: var(--color-texto-suave); }
    .semaforo-VERDE { --semaforo: var(--color-exito, #067647); --fondo-semaforo: var(--color-exito-claro); }
    .semaforo-AMARILLO { --semaforo: var(--color-aviso, #b54708); --fondo-semaforo: var(--color-aviso-claro); }
    .semaforo-ROJO { --semaforo: var(--color-error, #b42318); --fondo-semaforo: var(--color-error-claro); }
    .semaforo-GRIS { --semaforo: var(--color-borde-fuerte, #98a2b3); --fondo-semaforo: var(--color-superficie-suave); }
    .semaforo-GRIS .valor { color: var(--color-texto-suave); }
  `,
})
export class TarjetaKpiComponent {
  readonly kpi = input.required<KpiConSemaforo>();

  readonly color = computed(() => this.kpi().semaforo.color);

  readonly estado = computed(() => {
    const semaforo = this.kpi().semaforo;
    if (semaforo.motivo === 'SIN_META') return 'Sin meta configurada';
    if (semaforo.motivo === 'SIN_DATOS') return 'Sin datos en el periodo';
    return ETIQUETAS[semaforo.color];
  });

  valor(valor: number | null) {
    return formatoValorKpi(valor, this.kpi().unidad);
  }
}
