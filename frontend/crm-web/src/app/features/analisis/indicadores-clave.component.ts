import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { HttpParams } from '@angular/common/http';
import { ExportarKpisComponent } from './exportar-kpis.component';
import { RouterLink } from '@angular/router';
import { Kpi, KpisService, SerieKpis, formatoKpi } from './kpis.service';
import { VariacionKpiComponent } from './variacion-kpi.component';
import { ResumenSemanalComponent } from './resumen-semanal.component';

/**
 * Indicadores clave del CRM (SCRUM-711): los 7 KPIs del periodo elegido, cada uno con su valor al cierre del periodo,
 * el del periodo anterior de igual duración y la variación con flecha y color según su sentido. Sin fechas muestra
 * los últimos 30 días cerrados. Lo ven quienes tienen el permiso de los reportes (REPORTES_CONSULTAR).
 */
@Component({
  selector: 'app-indicadores-clave',
  standalone: true,
  imports: [DatePipe, FormsModule, RouterLink, VariacionKpiComponent, ExportarKpisComponent, ResumenSemanalComponent],
  template: `
    <div class="encabezado">
      <div>
        <h1>Indicadores clave</h1>
        <p class="subtitulo">Los 7 KPIs del CRM, comparados con el periodo anterior de igual duración.</p>
      </div>
      <!-- SCRUM-749: resumen semanal por correo (SCRUM-717). -->
      <app-resumen-semanal />
    </div>

    <form class="tarjeta filtros" (ngSubmit)="cargar()" novalidate aria-label="Periodo">
      <div>
        <label for="kpi-desde">Desde</label>
        <input id="kpi-desde" name="desde" type="date" [(ngModel)]="desde" />
      </div>
      <div>
        <label for="kpi-hasta">Hasta</label>
        <input id="kpi-hasta" name="hasta" type="date" [(ngModel)]="hasta" />
      </div>
      <button type="submit" [disabled]="cargando()">Consultar</button>
      @if (datos(); as d) {
        <app-exportar-kpis url="/api/segmentacion/reportes/kpis/exportar" [parametros]="periodo(d.desde, d.hasta)"
                           [deshabilitado]="cargando()" />
      }
    </form>

    @if (error()) { <p class="error" role="alert">{{ error() }}</p> }

    @if (datos(); as d) {
      <p class="periodo" role="status">
        Periodo {{ d.desde | date: 'dd/MM/yyyy' }} – {{ d.hasta | date: 'dd/MM/yyyy' }}
        @if (d.kpis[0]; as primero) {
          · anterior {{ primero.comparacion.anteriorDesde | date: 'dd/MM/yyyy' }} – {{ primero.comparacion.anteriorHasta | date: 'dd/MM/yyyy' }}
        }
      </p>
      <ul class="kpis" aria-label="Indicadores clave">
        @for (kpi of d.kpis; track kpi.codigo) {
          <li class="tarjeta kpi">
            <header><span class="codigo">{{ kpi.codigo }}</span> {{ kpi.nombre }}</header>
            @if (kpi.comparacion.actual; as actual) {
              <p class="valor">{{ valor(actual.valor, kpi) }}</p>
              @if (kpi.comparacion.anterior; as anterior) {
                <p class="anterior">Periodo anterior: {{ valor(anterior.valor, kpi) }}</p>
              }
              <app-variacion-kpi [comparacion]="kpi.comparacion" [unidad]="kpi.unidad" />
            } @else {
              <p class="valor sin-datos">Sin datos</p>
              <p class="anterior">No hay fotografías con valor en el periodo.</p>
            }
            <!-- SCRUM-734: los clientes detrás del número (SCRUM-714). -->
            <a class="ver-clientes" [routerLink]="['/analisis/kpis', kpi.codigo, 'clientes']"
               [queryParams]="{ desde: d.desde, hasta: d.hasta }">Ver clientes</a>
          </li>
        }
      </ul>
    }
  `,
  styles: `
    .encabezado { display: flex; justify-content: space-between; align-items: flex-start; gap: 1rem; flex-wrap: wrap; }
    .filtros { display: flex; gap: 1rem; align-items: end; flex-wrap: wrap; margin: 1rem 0; }
    .periodo { color: var(--color-texto-suave); font-size: .9rem; margin: 0 0 .75rem; }
    .kpis { list-style: none; margin: 0; padding: 0; display: grid; gap: .75rem;
      grid-template-columns: repeat(auto-fill, minmax(220px, 1fr)); }
    .kpi { padding: 1rem 1.25rem; display: flex; flex-direction: column; gap: .35rem; }
    .kpi header { font-weight: 600; font-size: .95rem; }
    .codigo { color: var(--color-texto-suave); margin-right: .25rem; }
    .valor { margin: 0; font-size: 1.6rem; font-weight: 700; }
    .ver-clientes { margin-top: auto; font-size: .88rem; font-weight: 600; }
    .valor.sin-datos { color: var(--color-texto-suave); font-size: 1.2rem; }
    .anterior { margin: 0; color: var(--color-texto-suave); font-size: .85rem; }
    .error { color: var(--color-error, #b42318); }
  `,
})
export class IndicadoresClaveComponent implements OnInit {
  private readonly servicio = inject(KpisService);

  desde = '';
  hasta = '';
  readonly datos = signal<SerieKpis | null>(null);
  readonly cargando = signal(false);
  readonly error = signal<string | null>(null);

  ngOnInit(): void {
    this.cargar();
  }

  valor(valor: number, kpi: Kpi): string {
    return formatoKpi(valor, kpi.unidad);
  }

  /** SCRUM-739: la exportación usa el periodo consultado. */
  periodo(desde: string, hasta: string): HttpParams {
    return new HttpParams().set('desde', desde).set('hasta', hasta);
  }

  cargar(): void {
    this.cargando.set(true);
    this.error.set(null);
    this.servicio.consultar(this.desde || undefined, this.hasta || undefined).subscribe({
      next: (datos) => {
        this.datos.set(datos);
        this.desde = datos.desde;
        this.hasta = datos.hasta;
        this.cargando.set(false);
      },
      error: (respuesta: HttpErrorResponse) => {
        this.error.set(respuesta.status === 400 && respuesta.error?.message
          ? respuesta.error.message : 'No se pudieron consultar los indicadores; intente de nuevo.');
        this.cargando.set(false);
      },
    });
  }
}
