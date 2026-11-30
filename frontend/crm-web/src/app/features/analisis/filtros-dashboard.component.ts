import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, EventEmitter, Input, OnInit, Output, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AuthService } from '../../core/auth/auth.service';
import { Permisos } from '../../core/auth/sesion';
import { descargarArchivo, motivoFalloExportacion } from './exportar-reporte.component';
import { ExportarKpisComponent } from './exportar-kpis.component';
import { errorFiltroDashboard, FiltroDashboard, parametrosDashboard } from './filtros-dashboard';

interface Opciones { desde: string; hasta: string; segmentos: string[]; }

/** SCRUM-706/707: el filtro aplicado vive en la URL; el formulario es solo un borrador. */
@Component({
  selector: 'app-filtros-dashboard', standalone: true, imports: [FormsModule, ExportarKpisComponent],
  template: `
    <form class="tarjeta filtros" (ngSubmit)="aplicar()">
      <label>Desde <input type="date" name="desde" [(ngModel)]="desde" required /></label>
      <label>Hasta <input type="date" name="hasta" [(ngModel)]="hasta" required /></label>
      <label>Segmento
        <select name="segmento" aria-label="Segmento" [(ngModel)]="segmento">
          <option value="">Todos los segmentos</option>
          @if (segmento && !segmentos().includes(segmento)) { <option [value]="segmento">{{ segmento }}</option> }
          @for (nombre of segmentos(); track nombre) { <option [value]="nombre">{{ nombre }}</option> }
        </select>
      </label>
      <button type="submit" [disabled]="cargando || !opcionesListas()">Aplicar filtros</button>
      @if (puedeExportar) {
        <button type="button" class="secundario" (click)="exportar()"
                [disabled]="!listo || cargando || exportando() || !aplicado">
          {{ exportando() ? 'Exportando…' : 'Exportar PDF' }}
        </button>
      }
      <!-- SCRUM-739: la serie de los KPIs del periodo filtrado en Excel o CSV (SCRUM-715). -->
      @if (aplicado) {
        <app-exportar-kpis url="/api/segmentacion/reportes/kpis/exportar" [parametros]="parametros(aplicado)"
                           [deshabilitado]="!listo || cargando" />
      }
    </form>
    <p class="aplicado">El segmento, el riesgo y el nivel de fidelización corresponden al estado actual del cliente. Los valores acumulados se miden hasta el cierre.</p>
    @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
    @if (errorOpciones()) { <button type="button" (click)="cargarOpciones()">Reintentar filtros</button> }
    @if (aplicado) {
      <p class="aplicado">Filtro aplicado: {{ aplicado.desde }} al {{ aplicado.hasta }} · {{ aplicado.segmento || 'Todos los segmentos' }}</p>
    }
  `,
  styles: `
    .filtros { display:flex; flex-wrap:wrap; align-items:end; gap:1rem; margin-bottom:1rem; }
    label { display:flex; flex-direction:column; gap:.3rem; }
    input, select { min-width:150px; }
    .aplicado { color:var(--color-texto-suave); font-size:.9rem; }
    @media(max-width:600px) { label { flex:1 1 100%; } button { flex:1; } }
  `,
})
export class FiltrosDashboardComponent implements OnInit {
  private readonly http = inject(HttpClient);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destruir = inject(DestroyRef);
  @Input({ required: true }) tipo!: string;
  @Input() cargando = false;
  @Input() listo = false;
  @Output() readonly filtrar = new EventEmitter<FiltroDashboard>();
  readonly puedeExportar = inject(AuthService).tienePermiso(Permisos.REPORTES_EXPORTAR);
  readonly segmentos = signal<string[]>([]);
  readonly opcionesListas = signal(false);
  readonly exportando = signal(false);
  readonly error = signal<string | null>(null);
  readonly errorOpciones = signal(false);
  desde = '';
  hasta = '';
  segmento = '';
  aplicado: FiltroDashboard | null = null;
  private suscrito = false;

  ngOnInit(): void { this.cargarOpciones(); }
  cargarOpciones(): void {
    this.errorOpciones.set(false);
    this.http.get<Opciones>('/api/segmentacion/reportes/dashboard-filtros').pipe(takeUntilDestroyed(this.destruir)).subscribe({
      next: (opciones) => {
        this.segmentos.set(opciones.segmentos);
        this.opcionesListas.set(true);
        if (!this.suscrito) {
          this.suscrito = true;
          this.ruta.queryParamMap.pipe(takeUntilDestroyed(this.destruir)).subscribe(p => {
            const soloUnaFecha = p.has('desde') !== p.has('hasta');
            this.hasta = p.get('hasta') ?? p.get('fecha') ?? opciones.hasta;
            const dias = (Date.parse(opciones.hasta) - Date.parse(opciones.desde)) / 86400000;
            const antigua = p.get('fecha');
            this.desde = p.get('desde') ?? (antigua && Number.isFinite(Date.parse(antigua))
              ? new Date(Date.parse(antigua) - dias * 86400000).toISOString().slice(0, 10) : opciones.desde);
            this.segmento = p.get('segmento')?.trim() ?? '';
            if (soloUnaFecha) {
              this.aplicado = null;
              this.error.set('Indique dos fechas válidas.');
              return;
            }
            if (!p.has('desde') && !p.has('hasta') && !errorFiltroDashboard(this.borrador())) {
              void this.guardarUrl(true);
              return;
            }
            this.emitir();
          });
        }
      },
      error: () => { this.error.set('No se pudieron cargar los filtros.'); this.errorOpciones.set(true); },
    });
  }
  aplicar(): void {
    const error = errorFiltroDashboard(this.borrador());
    this.error.set(error);
    if (error) return;
    const p = this.ruta.snapshot.queryParamMap;
    if (p.get('desde') === this.desde && p.get('hasta') === this.hasta && (p.get('segmento') ?? '') === this.segmento.trim()) {
      this.emitir();
    } else { void this.guardarUrl(false); }
  }
  private guardarUrl(replaceUrl: boolean): Promise<boolean> {
    return this.router.navigate([], { relativeTo: this.ruta, replaceUrl, queryParamsHandling: 'merge',
      queryParams: { desde: this.desde, hasta: this.hasta, segmento: this.segmento.trim() || null, fecha: null } });
  }
  private borrador(): FiltroDashboard { return { desde: this.desde, hasta: this.hasta, segmento: this.segmento.trim() }; }
  private emitir(): void {
    const filtro = this.borrador();
    const error = errorFiltroDashboard(filtro);
    this.error.set(error);
    this.aplicado = error ? null : filtro;
    if (!error) this.filtrar.emit(filtro);
  }
  parametros(filtro: FiltroDashboard) { return parametrosDashboard(filtro); }

  exportar(): void {
    if (!this.aplicado || !this.listo || this.cargando || this.exportando()) return;
    const filtro = this.aplicado;
    this.exportando.set(true);
    this.error.set(null);
    this.http.get(`/api/segmentacion/reportes/dashboard-${this.tipo}/exportar`, {
      params: parametrosDashboard(filtro), observe: 'response', responseType: 'blob',
    }).pipe(takeUntilDestroyed(this.destruir)).subscribe({
      next: respuesta => { descargarArchivo(respuesta, `dashboard-${this.tipo}.pdf`); this.exportando.set(false); },
      error: (e: HttpErrorResponse) => { this.error.set(motivoFalloExportacion(e, 'dashboard')); this.exportando.set(false); },
    });
  }
}
