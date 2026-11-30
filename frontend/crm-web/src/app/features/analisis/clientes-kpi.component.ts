import { DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormsModule } from '@angular/forms';
import { HttpParams } from '@angular/common/http';
import { ExportarKpisComponent } from './exportar-kpis.component';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { Permisos } from '../../core/auth/sesion';
import { ClientesKpiService, DetalleKpi, FiltroDetalle } from './clientes-kpi.service';

const TAMANIO = 20;

/**
 * SCRUM-734 y SCRUM-735 · Clientes que componen un KPI (SCRUM-714): se abre al pulsar «Ver clientes» en una tarjeta de
 * KPI con el periodo del dashboard. Lista paginada con enlace a la ficha de cada cliente (criterio 1), filtros de
 * periodo y segmento que quedan en la URL (criterio 2) y «Sin clientes en este periodo» (criterio 3).
 */
@Component({
  selector: 'app-clientes-kpi',
  standalone: true,
  imports: [FormsModule, DatePipe, DecimalPipe, RouterLink, ExportarKpisComponent],
  template: `
    <a class="volver" routerLink="/analisis/kpis">← Indicadores clave</a>
    @if (detalle(); as d) {
      <h1><span class="codigo">{{ d.codigo }}</span> {{ d.nombre }}</h1>
      <p class="subtitulo">Clientes que forman el numerador del indicador, del que más aporta al que menos.</p>
    } @else {
      <h1>Clientes del KPI {{ codigo }}</h1>
    }

    <form class="tarjeta filtros" (ngSubmit)="aplicar()">
      <div>
        <label for="desde">Desde</label>
        <input id="desde" name="desde" type="date" [(ngModel)]="filtro.desde" />
      </div>
      <div>
        <label for="hasta">Hasta</label>
        <input id="hasta" name="hasta" type="date" [(ngModel)]="filtro.hasta" />
      </div>
      <div>
        <label for="segmento">Segmento</label>
        <select id="segmento" name="segmento" [(ngModel)]="filtro.segmento">
          <option value="">Todos</option>
          @for (segmento of detalle()?.segmentos ?? []; track segmento) {
            <option [value]="segmento">{{ segmento }}</option>
          }
        </select>
      </div>
      <button type="submit" [disabled]="cargando()">Aplicar</button>
      @if (detalle(); as d) {
        <app-exportar-kpis [url]="'/api/segmentacion/reportes/kpis/' + d.codigo + '/clientes/exportar'"
                           [parametros]="parametrosExportacion(d)" descripcion="los clientes del KPI"
                           [deshabilitado]="cargando() || !d.disponible || d.total === 0" />
      }
    </form>

    @if (error()) {
      <p class="error" role="status">{{ error() }}</p>
    }

    @if (detalle(); as d) {
      <p class="periodo">
        Del {{ d.desde | date: 'dd/MM/yyyy' }} al {{ d.hasta | date: 'dd/MM/yyyy' }}
        @if (d.segmento) { · segmento {{ d.segmento }} }
      </p>
      @if (!d.disponible) {
        <p class="error" role="status">Los datos de este indicador no están disponibles en este momento.</p>
      } @else if (d.total === 0) {
        <p class="tarjeta vacio">Sin clientes en este periodo.</p>
      } @else {
        <div class="tarjeta">
          @if (!d.nombresDisponibles) {
            <p class="nota">Los nombres no están disponibles; se muestran los identificadores.</p>
          }
          <table>
            <thead>
              <tr><th>Cliente</th><th>Segmento</th><th class="numero">{{ d.valor }}</th></tr>
            </thead>
            <tbody>
              @for (cliente of d.clientes; track cliente.clienteId) {
                <tr>
                  <td>
                    @if (puedeVerFicha) {
                      <a [routerLink]="['/clientes', cliente.clienteId, 'ficha-integral']">{{ nombre(cliente) }}</a>
                    } @else {
                      {{ nombre(cliente) }}
                    }
                  </td>
                  <td>{{ cliente.segmento ?? 'Sin segmento' }}</td>
                  <td class="numero">{{ cliente.valor | number: '1.0-2' }}</td>
                </tr>
              }
            </tbody>
          </table>
          <div class="paginacion">
            <span>{{ desdeRegistro() }}–{{ hastaRegistro() }} de {{ d.total }}</span>
            <button type="button" class="secundario" [disabled]="d.pagina === 0 || cargando()" (click)="irA(d.pagina - 1)">
              Anterior
            </button>
            <button type="button" class="secundario" [disabled]="hastaRegistro() >= d.total || cargando()" (click)="irA(d.pagina + 1)">
              Siguiente
            </button>
          </div>
        </div>
      }
    }
  `,
  styles: `
    .volver { display: inline-block; margin-bottom: .5rem; }
    .codigo { color: var(--color-texto-suave); margin-right: .35rem; }
    .subtitulo, .periodo, .nota { color: var(--color-texto-suave); }
    .filtros { display: flex; flex-wrap: wrap; gap: 1rem; align-items: end; margin-bottom: 1rem; }
    .vacio { padding: 1.25rem; color: var(--color-texto-suave); }
    .numero { text-align: right; font-variant-numeric: tabular-nums; }
    .paginacion { display: flex; align-items: center; justify-content: flex-end; gap: .75rem; margin-top: 1rem; }
  `,
})
export class ClientesKpiComponent implements OnInit {
  private readonly servicio = inject(ClientesKpiService);
  private readonly ruta = inject(ActivatedRoute);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly auth = inject(AuthService);

  readonly puedeVerFicha = this.auth.tienePermiso(Permisos.FICHA_INTEGRAL_CONSULTAR);
  codigo = '';
  filtro: FiltroDetalle = { desde: '', hasta: '', segmento: '', pagina: 0 };
  readonly detalle = signal<DetalleKpi | null>(null);
  readonly cargando = signal(false);
  readonly error = signal<string | null>(null);
  readonly desdeRegistro = computed(() => (this.detalle()?.pagina ?? 0) * TAMANIO + 1);
  readonly hastaRegistro = computed(() => (this.detalle()?.pagina ?? 0) * TAMANIO + (this.detalle()?.clientes.length ?? 0));

  ngOnInit(): void {
    // Los filtros viven en la URL: el enlace de cada tarjeta trae el periodo del dashboard.
    this.ruta.paramMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((p) => (this.codigo = p.get('codigo') ?? ''));
    this.ruta.queryParamMap.pipe(takeUntilDestroyed(this.destroyRef)).subscribe((q) => {
      this.filtro = {
        desde: q.get('desde') ?? '',
        hasta: q.get('hasta') ?? '',
        segmento: q.get('segmento') ?? '',
        soloClientesDelPeriodo: q.get('soloClientesDelPeriodo') === 'true',
        pagina: Math.max(0, Number(q.get('pagina') ?? 0) || 0),
      };
      this.consultar();
    });
  }

  /** SCRUM-739: el detalle completo con el periodo y el segmento que se están viendo. */
  parametrosExportacion(d: DetalleKpi): HttpParams {
    let params = new HttpParams().set('desde', d.desde).set('hasta', d.hasta);
    return d.segmento ? params.set('segmento', d.segmento) : params;
  }

    aplicar(): void {
    this.navegar({ ...this.filtro, pagina: 0 });
  }

  irA(pagina: number): void {
    this.navegar({ ...this.filtro, pagina });
  }

  nombre(cliente: { clienteId: number; nombre: string | null }): string {
    return cliente.nombre ?? `Cliente ${cliente.clienteId}`;
  }

  private navegar(filtro: FiltroDetalle): void {
    this.router.navigate([], {
      relativeTo: this.ruta,
      queryParams: {
        desde: filtro.desde || null,
        hasta: filtro.hasta || null,
        segmento: filtro.segmento || null,
        soloClientesDelPeriodo: filtro.soloClientesDelPeriodo || null,
        pagina: filtro.pagina || null,
      },
    });
  }

  private consultar(): void {
    this.cargando.set(true);
    this.error.set(null);
    this.servicio.consultar(this.codigo, this.filtro, TAMANIO).subscribe({
      next: (detalle) => {
        this.detalle.set(detalle);
        this.filtro.desde = detalle.desde;
        this.filtro.hasta = detalle.hasta;
        this.cargando.set(false);
      },
      error: (e: HttpErrorResponse) => {
        this.cargando.set(false);
        this.error.set(e.status === 404 ? 'Ese indicador no existe.'
          : e.status === 403 ? 'Su rol no tiene permiso para consultar los reportes.'
          : e.error?.mensaje ?? 'No se pudo consultar la lista de clientes.');
      },
    });
  }
}
