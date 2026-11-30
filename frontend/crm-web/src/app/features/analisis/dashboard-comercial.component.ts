import { FiltrosDashboardComponent } from './filtros-dashboard.component';
import { FiltroDashboard } from './filtros-dashboard';
import { DestroyRef } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';
import { DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import {
  DashboardComercial,
  DashboardComercialService,
  MOTIVOS,
  TarjetaComercial,
  formatoComercial,
} from './dashboard-comercial.service';

/**
 * SCRUM-675, SCRUM-676 y SCRUM-677 · Dashboard comercial del Analista Comercial (SCRUM-662): ticket promedio, valor
 * promedio por cliente y frecuencia de compra con su variación frente al periodo anterior (criterio 1), las ventas por
 * categoría de mayor a menor y los 10 clientes de mayor valor (criterio 2). Sin compras en el periodo muestra «Sin
 * datos» en lugar de ceros (criterio 4).
 */
@Component({
  selector: 'app-dashboard-comercial',
  standalone: true,
  imports: [FiltrosDashboardComponent, FormsModule, DatePipe, DecimalPipe, RouterLink],
  template: `
    <h1>Dashboard comercial</h1>
    <p class="subtitulo">Qué impulsa los ingresos: ticket, valor por cliente, frecuencia y categorías.</p>

    <app-filtros-dashboard tipo="comercial" [cargando]="cargando()"
      [listo]="!!dashboard() && !error()" (filtrar)="consultar($event)" />

    @if (error()) {
      <p class="error" role="status">{{ error() }}</p>
    }

    @if (dashboard(); as datos) {
      <p class="periodo">
        Del {{ datos.periodo.desde | date: 'dd/MM/yyyy' }} al {{ datos.periodo.hasta | date: 'dd/MM/yyyy' }}, frente al
        {{ datos.periodoAnterior.desde | date: 'dd/MM/yyyy' }} al {{ datos.periodoAnterior.hasta | date: 'dd/MM/yyyy' }}.
        @if (datos.comprasAnuladas > 0) {
          No se cuentan {{ datos.comprasAnuladas }} compras anuladas.
        }
      </p>
      @if (!datos.disponible) {
        <p class="error" role="status">Los datos de compras no están disponibles en este momento.</p>
      }

      <section class="tarjetas">
        @for (tarjeta of datos.tarjetas; track tarjeta.codigo) {
          <article class="tarjeta indicador">
            <span class="nombre">{{ tarjeta.nombre }}</span>
            <span class="valor" [class.sin-datos]="tarjeta.valor === null">{{ formato(tarjeta) }}</span>
            <span class="variacion" [class]="claseVariacion(tarjeta)">{{ textoVariacion(tarjeta) }}</span>
            @if (tarjeta.motivo && tarjeta.motivo !== 'SIN_DATOS') { <span class="detalle">{{ motivo(tarjeta) }}</span> }
            @if (tarjeta.codigo.startsWith('K')) {
                <a class="ver-clientes" [routerLink]="['/analisis/kpis', tarjeta.codigo, 'clientes']"
                   [queryParams]="{ desde: datos.periodo.desde, hasta: datos.periodo.hasta, segmento: filtro?.segmento || null }">Ver clientes</a>
              }
          </article>
        }
      </section>

      <div class="columnas">
        <section class="tarjeta">
          <h2>Ventas por categoría</h2>
          @for (categoria of datos.categorias; track categoria.categoria) {
            <div class="barra">
              <span class="etiqueta" [class.sin-categoria]="categoria.sinCategoria">{{ categoria.categoria }}</span>
              <span class="pista"><span class="relleno" [style.width.%]="ancho(categoria.monto)"></span></span>
              <span class="monto">Bs {{ categoria.monto | number: '1.2-2' }}</span>
            </div>
          } @empty {
            <p class="nota">Sin datos: no hubo ventas en el periodo.</p>
          }
        </section>

        <section class="tarjeta">
          <h2>Los 10 clientes de mayor valor</h2>
          @if (datos.clientesTop.length) {
            <table>
              <thead><tr><th>#</th><th>Cliente</th><th>Compras</th><th>Monto</th></tr></thead>
              <tbody>
                @for (cliente of datos.clientesTop; track cliente.clienteId; let i = $index) {
                  <tr>
                    <td>{{ i + 1 }}</td>
                    <td>Cliente {{ cliente.clienteId }}</td>
                    <td>{{ cliente.compras }}</td>
                    <td>Bs {{ cliente.monto | number: '1.2-2' }}</td>
                  </tr>
                }
              </tbody>
            </table>
          } @else {
            <p class="nota">Sin datos: ningún cliente compró en el periodo.</p>
          }
        </section>
      </div>
    }
  `,
  styles: `
    .subtitulo, .periodo, .nota { color: var(--color-texto-suave); }
    .filtros { display: flex; gap: 1rem; align-items: end; margin-bottom: 1rem; }
    .tarjetas { display: grid; grid-template-columns: repeat(auto-fill, minmax(220px, 1fr)); gap: 1rem; margin-bottom: 1rem; }
    .indicador { display: flex; flex-direction: column; gap: .3rem; padding: 1rem 1.25rem; }
    .nombre { color: var(--color-texto-suave); font-size: .9rem; }
    .valor { font-size: 1.6rem; font-weight: 700; }
    .valor.sin-datos { color: var(--color-texto-suave); font-size: 1.3rem; }
    .variacion { font-weight: 600; font-size: .9rem; }
    .variacion.mejora { color: var(--color-exito); }
    .variacion.empeora { color: var(--color-error); }
    .variacion.igual, .variacion.sin-dato { color: var(--color-texto-suave); }
    .detalle { color: var(--color-texto-suave); font-size: .85rem; }
    .ver-clientes { font-size: .88rem; font-weight: 600; }
    .columnas { display: grid; grid-template-columns: repeat(auto-fit, minmax(320px, 1fr)); gap: 1rem; }
    h2 { font-size: 1.05rem; margin: 0 0 .75rem; }
    .barra { display: grid; grid-template-columns: 9rem 1fr 7.5rem; gap: .6rem; align-items: center; margin-bottom: .45rem; }
    .etiqueta { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .sin-categoria { font-style: italic; color: var(--color-texto-suave); }
    .pista { height: .8rem; background: #eef1f7; border-radius: 999px; overflow: hidden; }
    .relleno { display: block; height: 100%; background: var(--color-primario); border-radius: 999px; }
    .monto { text-align: right; font-variant-numeric: tabular-nums; }
  `,
})
export class DashboardComercialComponent  {
  private readonly servicio = inject(DashboardComercialService);

  fecha = '';
  filtro: FiltroDashboard | null = null;
  private peticion?: Subscription;
  private readonly destruir = inject(DestroyRef);
  readonly dashboard = signal<DashboardComercial | null>(null);
  readonly cargando = signal(false);
  readonly error = signal<string | null>(null);
  private readonly maximo = computed(() => Math.max(0, ...(this.dashboard()?.categorias ?? []).map((c) => c.monto)));

  consultar(filtro: FiltroDashboard): void {
    this.peticion?.unsubscribe();
    this.filtro = filtro;
    this.dashboard.set(null);
    this.cargando.set(true);
    this.error.set(null);
    this.peticion = this.servicio.consultar(filtro).pipe(takeUntilDestroyed(this.destruir)).subscribe({
      next: (datos) => {
        this.dashboard.set(datos);
        this.fecha = datos.fecha;
        this.cargando.set(false);
      },
      error: (e: HttpErrorResponse) => {
        this.cargando.set(false);
        this.error.set(e.status === 403 ? 'Su rol no tiene permiso para consultar los reportes.'
          : e.error?.mensaje ?? 'No se pudo consultar el dashboard comercial.');
      },
    });
  }

  formato(tarjeta: TarjetaComercial): string {
    return formatoComercial(tarjeta.valor, tarjeta.unidad);
  }

  motivo(tarjeta: TarjetaComercial): string {
    return tarjeta.motivo ? MOTIVOS[tarjeta.motivo] : '';
  }

  ancho(monto: number): number {
    return this.maximo() > 0 ? (monto / this.maximo()) * 100 : 0;
  }

  claseVariacion(tarjeta: TarjetaComercial): string {
    return tarjeta.tendencia ? tarjeta.tendencia.toLowerCase() : 'sin-dato';
  }

  /** SCRUM-677: flecha con la diferencia y el porcentaje frente al periodo anterior. */
  textoVariacion(tarjeta: TarjetaComercial): string {
    if (tarjeta.variacion === null) {
      return tarjeta.valor === null ? 'Sin compras en el periodo' : 'Sin periodo anterior para comparar';
    }
    const flecha = tarjeta.variacion > 0 ? '▲' : tarjeta.variacion < 0 ? '▼' : '=';
    const diferencia = tarjeta.unidad === 'BOLIVIANOS'
      ? `Bs ${Math.abs(tarjeta.variacion).toLocaleString('es-BO', { minimumFractionDigits: 2, maximumFractionDigits: 2 })}`
      : Math.abs(tarjeta.variacion).toLocaleString('es-BO', { maximumFractionDigits: 1 });
    const porcentaje = tarjeta.variacionPorcentual === null ? ''
      : ` (${Math.abs(tarjeta.variacionPorcentual).toLocaleString('es-BO', { maximumFractionDigits: 1 })} %)`;
    return `${flecha} ${diferencia}${porcentaje} frente al periodo anterior`;
  }
}
