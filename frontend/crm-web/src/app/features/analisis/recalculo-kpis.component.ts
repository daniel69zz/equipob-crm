import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, EventEmitter, OnInit, Output, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';

interface LimitesRecalculo { desde: string; hasta: string; sugerida: string; }
interface ResultadoRecalculo { fecha: string; kpisCalculados: number; kpisCambiados: number; codigosCambiados: string[]; }
const API = '/api/segmentacion/reportes/kpis/recalculo';

/** SCRUM-762: recálculo administrativo desde las metas, con límites de fecha del servidor. */
@Component({
  selector: 'app-recalculo-kpis',
  standalone: true,
  imports: [FormsModule],
  template: `
    <section class="tarjeta" aria-labelledby="titulo-recalculo">
      <h2 id="titulo-recalculo">Recalcular KPIs de un día</h2>
      <p>Vuelve a consultar las fuentes, reemplaza los siete indicadores de la fecha y reevalúa sus alertas.
        El cambio queda registrado con su usuario. Puede elegir hoy o cualquiera de los últimos 366 días.</p>
      @if (cargando()) { <p role="status">Cargando fechas disponibles…</p> }
      @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
      @if (!cargando() && !limites()) {
        <button type="button" class="secundario" (click)="cargarLimites()">Reintentar fechas disponibles</button>
      }
      @if (limites(); as rango) {
        <form (ngSubmit)="recalcular()" novalidate>
          <fieldset [disabled]="ocupado()">
            <div class="campo">
              <label for="fecha-recalculo">Día a recalcular</label>
              <input id="fecha-recalculo" name="fechaRecalculo" type="date" required
                [min]="rango.desde" [max]="rango.hasta" [(ngModel)]="fecha"
                (ngModelChange)="limpiar()" aria-describedby="ayuda-fecha-recalculo" [attr.aria-invalid]="!!error()" />
              <small id="ayuda-fecha-recalculo">Entre {{ rango.desde }} y {{ rango.hasta }}, inclusive (fecha del negocio).</small>
            </div>
            <button type="submit">{{ ocupado() ? 'Recalculando…' : 'Recalcular KPIs' }}</button>
          </fieldset>
        </form>
      }
      @if (resultado(); as resumen) {
        <p class="exito" role="status">Recálculo del {{ resumen.fecha }} completado:
          {{ resumen.kpisCalculados }} KPIs calculados. KPIs con cambios: {{ resumen.kpisCambiados }}.
          @if (resumen.codigosCambiados.length) { Indicadores cambiados: {{ resumen.codigosCambiados.join(', ') }}. }
          @else { Los valores ya coincidían con las fuentes. }
        </p>
      }
    </section>
  `,
  styles: `
    section { margin: 1rem 0; } h2 { margin-top: 0; font-size: 1.1rem; }
    p, small { font-size: .9rem; } small { display: block; color: var(--color-texto-suave); }
    fieldset { border: 0; padding: 0; margin: 0; min-width: 0; display: flex; flex-wrap: wrap; gap: 1rem; align-items: center; }
    .campo { max-width: 100%; } input { box-sizing: border-box; max-width: 100%; }
  `,
})
export class RecalculoKpisComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly destruir = inject(DestroyRef);
  @Output() readonly completado = new EventEmitter<void>();
  readonly limites = signal<LimitesRecalculo | null>(null);
  readonly resultado = signal<ResultadoRecalculo | null>(null);
  readonly cargando = signal(false);
  readonly ocupado = signal(false);
  readonly error = signal('');
  fecha = '';

  ngOnInit(): void { this.cargarLimites(); }

  cargarLimites(): void {
    if (this.cargando()) return;
    this.cargando.set(true);
    this.error.set('');
    this.http.get<LimitesRecalculo>(API).pipe(takeUntilDestroyed(this.destruir)).subscribe({
      next: rango => { this.limites.set(rango); this.fecha = rango.sugerida; this.cargando.set(false); },
      error: () => { this.error.set('No se pudieron cargar las fechas disponibles. Intente de nuevo.'); this.cargando.set(false); },
    });
  }

  limpiar(): void { this.error.set(''); this.resultado.set(null); }

  recalcular(): void {
    if (this.ocupado()) return;
    this.limpiar();
    const rango = this.limites();
    if (!rango || !/^\d{4}-\d{2}-\d{2}$/.test(this.fecha) || this.fecha < rango.desde || this.fecha > rango.hasta) {
      this.error.set(`Indique una fecha entre ${rango?.desde ?? 'el límite permitido'} y ${rango?.hasta ?? 'hoy'} (inclusive).`);
      return;
    }
    this.ocupado.set(true);
    this.http.post<ResultadoRecalculo>(API, { fecha: this.fecha }).pipe(takeUntilDestroyed(this.destruir)).subscribe({
      next: resultado => { this.resultado.set(resultado); this.ocupado.set(false); this.completado.emit(); },
      error: (e: HttpErrorResponse) => {
        this.error.set(e.status === 403 ? 'Su usuario no tiene permiso para recalcular los KPIs.'
          : e.error?.mensaje ?? 'No se pudo completar el recálculo. Intente de nuevo.');
        this.ocupado.set(false);
      },
    });
  }
}
