import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Component, DestroyRef, Input, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { AuthService } from '../../core/auth/auth.service';
import { Permisos } from '../../core/auth/sesion';
import { descargarArchivo, motivoFalloExportacion } from './exportar-reporte.component';

type Formato = 'xlsx' | 'csv';

/**
 * SCRUM-739 · Opciones de exportación de los KPIs a Excel y CSV (SCRUM-715): la serie de los KPIs desde los dashboards
 * y los indicadores clave, y el detalle de clientes de un KPI. Solo aparece con REPORTES_EXPORTAR; descarga el archivo
 * con el filtro que recibe.
 */
@Component({
  selector: 'app-exportar-kpis',
  standalone: true,
  template: `
    @if (puedeExportar) {
      <span class="exportar" role="group" [attr.aria-label]="'Exportar ' + descripcion">
        <button type="button" class="secundario" [disabled]="deshabilitado || exportando() !== null" (click)="exportar('xlsx')">
          {{ exportando() === 'xlsx' ? 'Exportando…' : 'Excel' }}
        </button>
        <button type="button" class="secundario" [disabled]="deshabilitado || exportando() !== null" (click)="exportar('csv')">
          {{ exportando() === 'csv' ? 'Exportando…' : 'CSV' }}
        </button>
      </span>
      @if (error()) { <span class="error" role="alert">{{ error() }}</span> }
    }
  `,
  styles: `
    :host { display: contents; }
    .exportar { display: inline-flex; gap: .5rem; }
    .error { flex-basis: 100%; }
  `,
})
export class ExportarKpisComponent {
  private readonly http = inject(HttpClient);
  private readonly destruir = inject(DestroyRef);
  readonly puedeExportar = inject(AuthService).tienePermiso(Permisos.REPORTES_EXPORTAR);

  /** Ruta de la exportación: la serie de los KPIs o el detalle de clientes de uno. */
  @Input({ required: true }) url!: string;
  /** desde, hasta y segmento del filtro aplicado. */
  @Input({ required: true }) parametros!: HttpParams;
  @Input() descripcion = 'los KPIs';
  @Input() deshabilitado = false;

  readonly exportando = signal<Formato | null>(null);
  readonly error = signal<string | null>(null);

  exportar(formato: Formato): void {
    this.exportando.set(formato);
    this.error.set(null);
    this.http.get(this.url, { params: this.parametros.set('formato', formato), observe: 'response', responseType: 'blob' })
      .pipe(takeUntilDestroyed(this.destruir)).subscribe({
        next: (respuesta) => {
          descargarArchivo(respuesta, `kpis.${formato}`);
          this.exportando.set(null);
        },
        error: (e: HttpErrorResponse) => {
          this.error.set(motivoFalloExportacion(e, 'archivo'));
          this.exportando.set(null);
        },
      });
  }
}
