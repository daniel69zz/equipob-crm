import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { finalize } from 'rxjs';
import {
  CambioMetaKpi,
  KpiConSemaforo,
  MetaKpi,
  MetasKpiService,
  formatoValorKpi,
  simboloUnidad,
  validarMetaKpi,
} from './metas-kpi.service';
import { TarjetaKpiComponent } from './tarjeta-kpi.component';
import { AuthService } from '../../core/auth/auth.service';
import { Permisos } from '../../core/auth/sesion';
import { RecalculoKpisComponent } from './recalculo-kpis.component';

interface Edicion {
  meta: number | null;
  umbral: number | null;
}

/**
 * Configuración de la meta y el umbral de alerta de cada KPI (SCRUM-695, SCRUM-665). El Gerente Comercial o el
 * Administrador de CRM fijan cuándo un KPI está en verde, amarillo o rojo en los dashboards. Se valida la coherencia
 * con el sentido del KPI antes de enviar (criterio 2), cada cambio queda en la auditoría con usuario y fecha
 * (criterio 1) y quitar la meta deja el KPI en gris (criterio 4).
 */
@Component({
  selector: 'app-metas-kpi',
  standalone: true,
  imports: [FormsModule, DatePipe, TarjetaKpiComponent, RecalculoKpisComponent],
  template: `
    <header>
      <p class="eyebrow">Análisis</p>
      <h1>Metas de los KPIs</h1>
      <p class="subtitulo">Defina la meta y el umbral de alerta de cada indicador. Los dashboards muestran el KPI en verde
        si cumple la meta, en amarillo si está entre el umbral y la meta, y en rojo si pasa el umbral.</p>
    </header>

    @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
    @if (exito()) { <p class="exito" role="status">{{ exito() }}</p> }
    @if (cargando()) { <p role="status">Cargando metas…</p> }

    <section class="tarjeta vista" aria-labelledby="titulo-vista">
      <h2 id="titulo-vista">Así se ven hoy en los dashboards</h2>
      <p class="ayuda">Semáforo del último valor de los últimos 30 días cerrados, con las metas vigentes.</p>
      @if (errorSemaforos()) { <p class="error" role="alert">{{ errorSemaforos() }}</p> }
      <ul class="semaforos" aria-label="Semáforo de los KPIs">
        @for (kpi of semaforos(); track kpi.codigo) {
          <li><app-tarjeta-kpi [kpi]="kpi" /></li>
        }
      </ul>
    </section>

    @if (puedeRecalcular()) { <app-recalculo-kpis (completado)="cargarSemaforos()" /> }

    <ul class="metas" aria-label="Metas de los KPIs">
      @for (kpi of metas(); track kpi.codigo) {
        <li class="tarjeta meta">
          <form (ngSubmit)="guardar(kpi)" novalidate [attr.aria-labelledby]="'titulo-' + kpi.codigo">
            <fieldset [disabled]="ocupado() === kpi.codigo">
              <div class="cabecera">
                <h2 [id]="'titulo-' + kpi.codigo"><span class="codigo">{{ kpi.codigo }}</span> {{ kpi.nombre }}</h2>
                <span class="sentido">{{ kpi.sentido === 'SUBE' ? 'Mejora si sube ↑' : 'Mejora si baja ↓' }}</span>
              </div>
              <div class="campos">
                <div class="campo">
                  <label [for]="'meta-' + kpi.codigo">Meta ({{ simbolo(kpi) }})</label>
                  <input [id]="'meta-' + kpi.codigo" [name]="'meta-' + kpi.codigo" type="number" min="0" step="0.01"
                    [max]="kpi.unidad === 'PORCENTAJE' ? 100 : null" [(ngModel)]="edicion[kpi.codigo].meta"
                    (ngModelChange)="limpiar(kpi.codigo)" [attr.aria-invalid]="!!errores()[kpi.codigo]" />
                </div>
                <div class="campo">
                  <label [for]="'umbral-' + kpi.codigo">Umbral de alerta ({{ simbolo(kpi) }})</label>
                  <input [id]="'umbral-' + kpi.codigo" [name]="'umbral-' + kpi.codigo" type="number" min="0" step="0.01"
                    [max]="kpi.unidad === 'PORCENTAJE' ? 100 : null" [(ngModel)]="edicion[kpi.codigo].umbral"
                    (ngModelChange)="limpiar(kpi.codigo)" [attr.aria-invalid]="!!errores()[kpi.codigo]" />
                </div>
              </div>
              <p class="ayuda">{{ ayuda(kpi) }}</p>
              @if (errores()[kpi.codigo]; as mensaje) { <p class="error-campo" role="alert">{{ mensaje }}</p> }
              @if (kpi.meta != null) {
                <small class="vigente">Vigente: meta {{ valor(kpi.meta, kpi) }}, alerta {{ valor(kpi.umbralAlerta, kpi) }}
                  · {{ kpi.actualizadoPor }}, {{ kpi.actualizadoEn | date: 'dd/MM/yyyy HH:mm' }}</small>
              } @else {
                <small class="vigente sin-meta">Sin meta: se muestra en gris, sin semáforo.</small>
              }
              <div class="acciones">
                <button type="submit">{{ ocupado() === kpi.codigo ? 'Guardando…' : 'Guardar' }}</button>
                @if (kpi.meta != null) {
                  <button type="button" class="secundario" (click)="quitar(kpi)">Quitar meta</button>
                }
                <button type="button" class="enlace" (click)="alternarHistorial(kpi)"
                  [attr.aria-expanded]="abierto() === kpi.codigo" [attr.aria-controls]="'historial-' + kpi.codigo">
                  {{ abierto() === kpi.codigo ? 'Ocultar historial' : 'Ver historial' }}
                </button>
              </div>
            </fieldset>
          </form>
          @if (abierto() === kpi.codigo) {
            <section class="historial-kpi" [id]="'historial-' + kpi.codigo"
              [attr.aria-label]="'Historial de la meta de ' + kpi.codigo">
              <h3>Historial de {{ kpi.codigo }}</h3>
              @if (cargandoHistorialKpi()) { <p role="status">Cargando historial…</p> }
              @else if (errorHistorialKpi()) { <p class="error" role="alert">{{ errorHistorialKpi() }}</p> }
              @else if (!historialKpi().length) { <p class="vacio">Esta meta todavía no tiene cambios registrados.</p> }
              @else {
                <ol class="cambios">
                  @for (cambio of historialKpi(); track $index) {
                    <li>
                      <span class="cuando">{{ cambio.fecha | date: 'dd/MM/yyyy HH:mm:ss' }} · {{ cambio.usuario }}</span>
                      <span>{{ resumen(cambio.metaAnterior, cambio.umbralAnterior, cambio.codigo) }}
                        → <strong>{{ resumen(cambio.metaNueva, cambio.umbralNuevo, cambio.codigo) }}</strong></span>
                    </li>
                  }
                </ol>
              }
            </section>
          }
        </li>
      }
    </ul>

    <section class="tarjeta" aria-labelledby="titulo-historial">
      <h2 id="titulo-historial">Historial de cambios</h2>
      @if (errorHistorial()) { <p class="error" role="alert">{{ errorHistorial() }}</p> }
      @if (!historial().length && !errorHistorial()) { <p class="vacio">Todavía no hay cambios registrados.</p> }
      @else if (historial().length) {
        <div class="tabla">
          <table>
            <thead><tr><th>Fecha</th><th>Usuario</th><th>KPI</th><th>Antes</th><th>Después</th></tr></thead>
            <tbody>
              @for (cambio of historial(); track $index) {
                <tr>
                  <td>{{ cambio.fecha | date: 'dd/MM/yyyy HH:mm:ss' }}</td>
                  <td>{{ cambio.usuario }}</td>
                  <td>{{ cambio.codigo }}</td>
                  <td>{{ resumen(cambio.metaAnterior, cambio.umbralAnterior, cambio.codigo) }}</td>
                  <td><strong>{{ resumen(cambio.metaNueva, cambio.umbralNuevo, cambio.codigo) }}</strong></td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      }
    </section>
  `,
  styles: `
    .eyebrow { color: var(--color-primario); text-transform: uppercase; letter-spacing: .08em; font-size: .72rem; font-weight: 700; margin: 0 0 .5rem; }
    .vista h2 { margin-bottom: .25rem; }
    .semaforos { list-style: none; margin: .75rem 0 0; padding: 0; display: grid; gap: .75rem;
      grid-template-columns: repeat(auto-fill, minmax(200px, 1fr)); }
    .metas { list-style: none; margin: 1rem 0; padding: 0; display: grid; gap: 1rem;
      grid-template-columns: repeat(auto-fill, minmax(300px, 1fr)); }
    .meta { border-top: 3px solid var(--color-primario); }
    fieldset { padding: 0; margin: 0; border: 0; min-width: 0; }
    .cabecera { display: flex; justify-content: space-between; align-items: baseline; gap: .5rem; flex-wrap: wrap; }
    h2 { margin: 0 0 .75rem; font-size: 1rem; }
    .codigo { color: var(--color-texto-suave); margin-right: .25rem; }
    .sentido { font-size: .78rem; color: var(--color-texto-suave); white-space: nowrap; }
    .campos { display: grid; grid-template-columns: 1fr 1fr; gap: .75rem; }
    .ayuda { color: var(--color-texto-suave); font-size: .8rem; margin: .6rem 0 .3rem; }
    .vigente { display: block; font-size: .8rem; margin: .3rem 0 .75rem; }
    .sin-meta { color: var(--color-texto-suave); font-style: italic; }
    .error-campo { color: var(--color-error, #b42318); font-size: .82rem; margin: .3rem 0 0; }
    input[aria-invalid='true'] { border-color: var(--color-error, #b42318); }
    .acciones { display: flex; flex-wrap: wrap; gap: .5rem; align-items: center; }
    .enlace { background: none; border: 0; padding: .25rem 0; color: var(--color-primario); text-decoration: underline;
      cursor: pointer; margin-left: auto; }
    .historial-kpi { border-top: 1px solid var(--color-borde); margin-top: .9rem; padding-top: .6rem; }
    .historial-kpi h3 { font-size: .9rem; margin: 0 0 .5rem; }
    .historial-kpi .vacio { padding: .5rem 0; text-align: left; }
    .cambios { list-style: none; margin: 0; padding: 0; display: grid; gap: .5rem; max-height: 260px; overflow-y: auto; }
    .cambios li { display: grid; gap: .1rem; font-size: .82rem; }
    .cuando { color: var(--color-texto-suave); }
    .tabla { overflow-x: auto; }
    table { min-width: 560px; }
    .vacio { padding: 1.5rem 1rem; text-align: center; color: var(--color-texto-suave); }
    @media (max-width: 720px) {
      .tabla { overflow: visible; } table { min-width: 0; }
      thead { display: none; } tbody, tr, td { display: block; }
      tbody tr { padding: .8rem 0; border-bottom: 1px solid var(--color-borde); }
      td { border: 0; padding: .2rem 0; }
    }
  `,
})
export class MetasKpiComponent {
  private readonly api = inject(MetasKpiService);
  private readonly auth = inject(AuthService);
  readonly puedeRecalcular = computed(() => this.auth.sesion()?.rol === 'ADMINISTRADOR_CRM'
    && this.auth.tienePermiso(Permisos.REPORTES_CONSULTAR)
    && this.auth.tienePermiso(Permisos.KPI_METAS_CONFIGURAR));

  readonly metas = signal<MetaKpi[]>([]);
  readonly historial = signal<CambioMetaKpi[]>([]);
  readonly cargando = signal(false);
  readonly ocupado = signal<string | null>(null);
  readonly error = signal('');
  readonly exito = signal('');
  readonly errorHistorial = signal('');
  readonly errores = signal<Record<string, string>>({});
  readonly semaforos = signal<KpiConSemaforo[]>([]);
  readonly errorSemaforos = signal('');
  /** SCRUM-753: KPI cuyo historial está abierto, con sus cambios del más reciente al más antiguo. */
  readonly abierto = signal<string | null>(null);
  readonly historialKpi = signal<CambioMetaKpi[]>([]);
  readonly cargandoHistorialKpi = signal(false);
  readonly errorHistorialKpi = signal('');
  edicion: Record<string, Edicion> = {};

  constructor() {
    this.cargar();
  }

  simbolo(kpi: MetaKpi) {
    return simboloUnidad(kpi.unidad);
  }

  valor(valor: number | null, kpi: MetaKpi) {
    return formatoValorKpi(valor, kpi.unidad);
  }

  ayuda(kpi: MetaKpi) {
    return kpi.sentido === 'SUBE'
      ? 'Verde desde la meta; amarillo entre el umbral y la meta; rojo por debajo del umbral.'
      : 'Verde hasta la meta; amarillo entre la meta y el umbral; rojo por encima del umbral.';
  }

  resumen(meta: number | null, umbral: number | null, codigo: string) {
    if (meta == null) return 'Sin meta';
    const kpi = this.metas().find(m => m.codigo === codigo);
    const unidad = kpi?.unidad ?? 'PORCENTAJE';
    return `Meta ${formatoValorKpi(meta, unidad)} · alerta ${formatoValorKpi(umbral, unidad)}`;
  }

  /** SCRUM-753: abre o cierra el historial de cambios de la meta de un KPI (SCRUM-718, criterio 2). */
  alternarHistorial(kpi: MetaKpi) {
    if (this.abierto() === kpi.codigo) {
      this.abierto.set(null);
      return;
    }
    this.abierto.set(kpi.codigo);
    this.cargarHistorialKpi(kpi.codigo);
  }

  limpiar(codigo: string) {
    this.errores.update(errores => ({ ...errores, [codigo]: '' }));
  }

  guardar(kpi: MetaKpi) {
    this.exito.set('');
    this.error.set('');
    const { meta, umbral } = this.edicion[kpi.codigo];
    const motivo = validarMetaKpi(kpi, numero(meta), numero(umbral));
    if (motivo) {
      this.errores.update(errores => ({ ...errores, [kpi.codigo]: motivo }));
      return;
    }
    this.ocupado.set(kpi.codigo);
    this.api.guardar(kpi.codigo, Number(meta), Number(umbral), kpi.version)
      .pipe(finalize(() => this.ocupado.set(null)))
      .subscribe({
        next: actualizada => {
          this.reemplazar(actualizada);
          this.exito.set(`Se guardó la meta de ${kpi.codigo} ${kpi.nombre}. Los dashboards ya usan los valores nuevos.`);
          this.cargarHistorial();
          this.cargarSemaforos();
        },
        error: (e: HttpErrorResponse) => this.fallo(kpi, e),
      });
  }

  quitar(kpi: MetaKpi) {
    if (!confirm(`¿Quitar la meta de ${kpi.codigo} ${kpi.nombre}? Se mostrará en gris, sin semáforo.`)) return;
    this.exito.set('');
    this.error.set('');
    this.ocupado.set(kpi.codigo);
    this.api.quitar(kpi.codigo, kpi.version).pipe(finalize(() => this.ocupado.set(null))).subscribe({
      next: sinMeta => {
        this.reemplazar(sinMeta);
        this.exito.set(`Se quitó la meta de ${kpi.codigo} ${kpi.nombre}.`);
        this.cargarHistorial();
        this.cargarSemaforos();
      },
      error: (e: HttpErrorResponse) => this.fallo(kpi, e),
    });
  }

  private fallo(kpi: MetaKpi, e: HttpErrorResponse) {
    if (e.status === 400) {
      this.errores.update(errores => ({ ...errores, [kpi.codigo]: e.error?.mensaje ?? 'Revise los valores.' }));
      return;
    }
    if (e.status === 409) {
      this.error.set(`Otro usuario cambió la meta de ${kpi.codigo} mientras tanto. Se cargaron los valores actuales.`);
      this.cargar();
      return;
    }
    this.error.set(this.mensaje(e));
  }

  private cargar() {
    this.cargando.set(true);
    this.api.listar().pipe(finalize(() => this.cargando.set(false))).subscribe({
      next: metas => {
        this.metas.set(metas);
        this.edicion = Object.fromEntries(metas.map(m => [m.codigo, { meta: m.meta, umbral: m.umbralAlerta }]));
      },
      error: e => this.error.set(this.mensaje(e)),
    });
    this.cargarHistorial();
    this.cargarSemaforos();
  }

  /** SCRUM-696: las mismas tarjetas que los dashboards, para ver el efecto de cada meta. */
  cargarSemaforos() {
    this.errorSemaforos.set('');
    this.api.semaforos().subscribe({
      next: serie => this.semaforos.set(serie.kpis),
      error: () => this.errorSemaforos.set('No se pudo cargar el semáforo de los KPIs.'),
    });
  }

  private reemplazar(meta: MetaKpi) {
    this.metas.update(metas => metas.map(m => (m.codigo === meta.codigo ? meta : m)));
    this.edicion[meta.codigo] = { meta: meta.meta, umbral: meta.umbralAlerta };
  }

  private cargarHistorial() {
    // Si el historial de un KPI está abierto, se actualiza con el cambio que se acaba de guardar.
    const abierto = this.abierto();
    if (abierto) this.cargarHistorialKpi(abierto);
    this.errorHistorial.set('');
    this.api.historial().subscribe({
      next: cambios => this.historial.set(cambios),
      error: e => this.errorHistorial.set(this.mensaje(e)),
    });
  }

  private cargarHistorialKpi(codigo: string) {
    this.historialKpi.set([]);
    this.errorHistorialKpi.set('');
    this.cargandoHistorialKpi.set(true);
    this.api.historialKpi(codigo).pipe(finalize(() => this.cargandoHistorialKpi.set(false))).subscribe({
      next: cambios => {
        if (this.abierto() === codigo) this.historialKpi.set(cambios);
      },
      error: e => this.errorHistorialKpi.set(this.mensaje(e)),
    });
  }

  private mensaje(e: HttpErrorResponse) {
    if (e.status === 403) return 'Su rol no tiene permiso para configurar las metas de los KPIs.';
    return e.error?.mensaje ?? 'No se pudo completar la operación. Compruebe la conexión e intente de nuevo.';
  }
}

function numero(valor: number | null): number | null {
  return valor === null || valor === undefined || (valor as unknown) === '' ? null : Number(valor);
}
