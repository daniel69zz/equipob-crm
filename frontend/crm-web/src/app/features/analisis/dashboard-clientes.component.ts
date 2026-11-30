import { FiltrosDashboardComponent } from './filtros-dashboard.component';
import { FiltroDashboard } from './filtros-dashboard';
import { DestroyRef } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';
import { DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { Permisos } from '../../core/auth/sesion';
import {
  ClienteEnRiesgo,
  DashboardClientes,
  DashboardClientesService,
  MOTIVOS,
  PuntoMes,
  TarjetaDashboard,
  formatoTarjeta,
} from './dashboard-clientes.service';

const ANCHO = 560;
const ALTO = 220;
const MARGEN = { izquierda: 44, derecha: 16, arriba: 16, abajo: 32 };
const MESES = ['ene', 'feb', 'mar', 'abr', 'may', 'jun', 'jul', 'ago', 'sep', 'oct', 'nov', 'dic'];

interface PuntoGrafico {
  x: number;
  y: number | null;
  etiqueta: string;
  valor: number | null;
}

/**
 * SCRUM-669, SCRUM-670 y SCRUM-671 · Dashboard de clientes del Gerente Comercial (SCRUM-661): tarjetas de clientes
 * activos, nuevos, tasa de retención y tasa de riesgo de abandono con su variación frente al periodo anterior
 * (criterio 1), la retención de los últimos 6 meses en un gráfico de líneas (criterio 2) y, al pulsar la tarjeta de
 * riesgo, la lista de clientes en riesgo alto con enlace a su ficha (criterio 3).
 */
@Component({
  selector: 'app-dashboard-clientes',
  standalone: true,
  imports: [FiltrosDashboardComponent, FormsModule, DatePipe, DecimalPipe, RouterLink],
  template: `
    <h1>Dashboard de clientes</h1>
    <p class="subtitulo">Si la base de clientes crece o se pierde, frente al periodo anterior.</p>

    <app-filtros-dashboard tipo="clientes" [cargando]="cargando()"
      [listo]="!!dashboard() && !error()" (filtrar)="consultar($event)" />

    @if (error()) {
      <p class="error" role="status">{{ error() }}</p>
    }

    @if (dashboard(); as datos) {
      <p class="periodo">
        Del {{ datos.periodo.desde | date: 'dd/MM/yyyy' }} al {{ datos.periodo.hasta | date: 'dd/MM/yyyy' }}, frente al
        {{ datos.periodoAnterior.desde | date: 'dd/MM/yyyy' }} al {{ datos.periodoAnterior.hasta | date: 'dd/MM/yyyy' }}.
      </p>

      <section class="tarjetas">
        @for (tarjeta of datos.tarjetas; track tarjeta.codigo) {
          @if (tarjeta.codigo === 'K2') {
            <button type="button" class="tarjeta indicador seleccionable" [class.abierta]="riesgoVisible()"
                    [attr.aria-expanded]="riesgoVisible()" (click)="alternarRiesgo()">
              <span class="nombre">{{ tarjeta.nombre }}</span>
              <span class="valor">{{ formato(tarjeta.valor, tarjeta.unidad) }}</span>
              <span class="variacion" [class]="claseVariacion(tarjeta)">{{ textoVariacion(tarjeta) }}</span>
              @if (tarjeta.cantidad !== null) {
                <span class="detalle">{{ tarjeta.cantidad | number: '1.0-0' }} clientes en riesgo alto · ver lista</span>
              }
              @if (tarjeta.motivo) { <span class="detalle">{{ motivo(tarjeta) }}</span> }
            </button>
          } @else {
            <article class="tarjeta indicador">
              <span class="nombre">{{ tarjeta.nombre }}</span>
              <span class="valor">{{ formato(tarjeta.valor, tarjeta.unidad) }}</span>
              <span class="variacion" [class]="claseVariacion(tarjeta)">{{ textoVariacion(tarjeta) }}</span>
              @if (tarjeta.motivo) { <span class="detalle">{{ motivo(tarjeta) }}</span> }
              @if (tarjeta.codigo.startsWith('K')) {
                <a class="ver-clientes" [routerLink]="['/analisis/kpis', tarjeta.codigo, 'clientes']"
                   [queryParams]="{ desde: datos.periodo.desde, hasta: datos.periodo.hasta, segmento: filtro?.segmento || null }">Ver clientes</a>
              }
            </article>
          }
        }
      </section>

      @if (riesgoVisible()) {
        <section class="tarjeta">
          <h2>Clientes en riesgo de abandono alto</h2>
          <!-- SCRUM-734: el detalle del KPI, con filtro de segmento y paginación (SCRUM-714). -->
          <a class="ver-clientes" [routerLink]="['/analisis/kpis', 'K2', 'clientes']"
             [queryParams]="{ desde: datos.periodo.desde, hasta: datos.periodo.hasta, segmento: filtro?.segmento || null }">Ver en el detalle del KPI</a>
          @if (cargandoRiesgo()) {
            <p>Consultando clientes…</p>
          } @else if (errorRiesgo()) {
            <p class="error">{{ errorRiesgo() }}</p>
          } @else {
            <table>
              <thead>
                <tr><th>Cliente</th><th>Puntaje</th><th>Días sin comprar</th><th>Última compra</th><th>En seguimiento desde</th></tr>
              </thead>
              <tbody>
                @for (cliente of riesgo(); track cliente.clienteId) {
                  <tr>
                    <td>
                      @if (puedeVerFicha) {
                        <a [routerLink]="['/clientes', cliente.clienteId, 'ficha-integral']">Cliente {{ cliente.clienteId }}</a>
                      } @else {
                        Cliente {{ cliente.clienteId }}
                      }
                    </td>
                    <td>{{ cliente.puntaje | number: '1.0-1' }}</td>
                    <td>{{ cliente.diasSinComprar }}</td>
                    <td>{{ cliente.ultimaCompra ? (cliente.ultimaCompra | date: 'dd/MM/yyyy') : '—' }}</td>
                    <td>{{ cliente.enSeguimientoDesde ? (cliente.enSeguimientoDesde | date: 'dd/MM/yyyy') : '—' }}</td>
                  </tr>
                } @empty {
                  <tr><td colspan="5">No hay clientes en riesgo alto.</td></tr>
                }
              </tbody>
            </table>
            @if (totalRiesgo() > riesgo().length) {
              <p class="nota">Se muestran {{ riesgo().length }} de {{ totalRiesgo() }} clientes.</p>
            }
          }
        </section>
      }

      <section class="tarjeta">
        <h2>Tasa de retención de los últimos 6 meses</h2>
        <svg [attr.viewBox]="'0 0 ' + ancho + ' ' + alto" role="img"
             [attr.aria-label]="descripcionGrafico()" class="grafico">
          @for (linea of guias; track linea.valor) {
            <line [attr.x1]="margen.izquierda" [attr.x2]="ancho - margen.derecha" [attr.y1]="linea.y" [attr.y2]="linea.y" class="guia" />
            <text [attr.x]="margen.izquierda - 8" [attr.y]="linea.y + 4" class="eje" text-anchor="end">{{ linea.valor }} %</text>
          }
          @if (trazo()) {
            <polyline [attr.points]="trazo()" class="linea" />
          }
          @for (punto of puntos(); track punto.etiqueta) {
            @if (punto.y !== null) {
              <circle [attr.cx]="punto.x" [attr.cy]="punto.y" r="4" class="punto">
                <title>{{ punto.etiqueta }}: {{ punto.valor }} %</title>
              </circle>
            }
            <text [attr.x]="punto.x" [attr.y]="alto - 10" class="eje" text-anchor="middle">{{ punto.etiqueta }}</text>
          }
        </svg>
        @if (sinDatosGrafico()) {
          <p class="nota">Todavía no hay fotografías de retención en estos meses.</p>
        }
      </section>
    }
  `,
  styles: `
    .subtitulo, .periodo, .nota { color: var(--color-texto-suave); }
    .filtros { display: flex; gap: 1rem; align-items: end; margin-bottom: 1rem; }
    .tarjetas { display: grid; grid-template-columns: repeat(auto-fill, minmax(200px, 1fr)); gap: 1rem; margin-bottom: 1rem; }
    .indicador { display: flex; flex-direction: column; gap: .3rem; padding: 1rem 1.25rem; text-align: left; font: inherit; color: inherit; }
    .seleccionable { cursor: pointer; border: 1px solid transparent; background: var(--color-superficie, #fff); }
    .seleccionable:hover, .seleccionable.abierta { border-color: var(--color-primario); }
    .nombre { color: var(--color-texto-suave); font-size: .9rem; }
    .valor { font-size: 1.8rem; font-weight: 700; }
    .variacion { font-weight: 600; font-size: .9rem; }
    .variacion.mejora { color: var(--color-exito); }
    .variacion.empeora { color: var(--color-error); }
    .variacion.igual, .variacion.sin-dato { color: var(--color-texto-suave); }
    .detalle { color: var(--color-texto-suave); font-size: .85rem; }
    .ver-clientes { font-size: .88rem; font-weight: 600; }
    h2 { font-size: 1.05rem; margin: 0 0 .75rem; }
    section.tarjeta { margin-bottom: 1rem; }
    .grafico { width: 100%; max-width: 720px; height: auto; }
    .guia { stroke: #e3e7ef; stroke-width: 1; }
    .eje { fill: var(--color-texto-suave); font-size: 11px; }
    .linea { fill: none; stroke: var(--color-primario); stroke-width: 2.5; }
    .punto { fill: var(--color-primario); }
  `,
})
export class DashboardClientesComponent  {
  private readonly servicio = inject(DashboardClientesService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);

  readonly ancho = ANCHO;
  readonly alto = ALTO;
  readonly margen = MARGEN;
  readonly puedeVerFicha = this.auth.tienePermiso(Permisos.FICHA_INTEGRAL_CONSULTAR);

  fecha = '';
  filtro: FiltroDashboard | null = null;
  private peticion?: Subscription;
  private readonly destruir = inject(DestroyRef);
  readonly dashboard = signal<DashboardClientes | null>(null);
  readonly cargando = signal(false);
  readonly error = signal<string | null>(null);
  readonly riesgoVisible = signal(false);
  readonly riesgo = signal<ClienteEnRiesgo[]>([]);
  readonly totalRiesgo = signal(0);
  readonly cargandoRiesgo = signal(false);
  readonly errorRiesgo = signal<string | null>(null);

  readonly guias = [0, 25, 50, 75, 100].map((valor) => ({ valor, y: this.y(valor) }));

  readonly puntos = computed<PuntoGrafico[]>(() => {
    const meses = this.dashboard()?.retencionMensual ?? [];
    const paso = meses.length > 1 ? (ANCHO - MARGEN.izquierda - MARGEN.derecha) / (meses.length - 1) : 0;
    return meses.map((punto: PuntoMes, i) => ({
      x: MARGEN.izquierda + i * paso,
      y: punto.valor === null ? null : this.y(punto.valor),
      etiqueta: etiquetaMes(punto.mes),
      valor: punto.valor,
    }));
  });

  /** Une los meses con valor; un mes sin fotografías no corta la línea. */
  readonly trazo = computed(() =>
    this.puntos()
      .filter((p) => p.y !== null)
      .map((p) => `${p.x},${p.y}`)
      .join(' '),
  );

  readonly sinDatosGrafico = computed(() => this.puntos().every((p) => p.y === null));

  readonly descripcionGrafico = computed(
    () =>
      'Tasa de retención por mes: ' +
      this.puntos()
        .map((p) => `${p.etiqueta} ${p.valor === null ? 'sin datos' : p.valor + ' %'}`)
        .join(', '),
  );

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
          : e.error?.mensaje ?? 'No se pudo consultar el dashboard de clientes.');
      },
    });
  }

  alternarRiesgo(): void {
    if (!this.filtro) return;
    void this.router.navigate(['/analisis/kpis', 'K2', 'clientes'], { queryParams: this.filtro });
  }

  formato(valor: number | null, unidad: TarjetaDashboard['unidad']): string {
    return formatoTarjeta(valor, unidad);
  }

  motivo(tarjeta: TarjetaDashboard): string {
    return tarjeta.motivo ? MOTIVOS[tarjeta.motivo] : '';
  }

  claseVariacion(tarjeta: TarjetaDashboard): string {
    return tarjeta.tendencia ? tarjeta.tendencia.toLowerCase() : 'sin-dato';
  }

  /** Flecha según suba o baje, con la diferencia y el porcentaje; el color dice si es mejor o peor. */
  textoVariacion(tarjeta: TarjetaDashboard): string {
    if (tarjeta.variacion === null) {
      return 'Sin periodo anterior para comparar';
    }
    const flecha = tarjeta.variacion > 0 ? '▲' : tarjeta.variacion < 0 ? '▼' : '=';
    const diferencia = tarjeta.unidad === 'PORCENTAJE'
      ? `${Math.abs(tarjeta.variacion).toLocaleString('es-BO', { maximumFractionDigits: 1 })} pts`
      : Math.abs(tarjeta.variacion).toLocaleString('es-BO');
    const porcentaje = tarjeta.variacionPorcentual === null ? ''
      : ` (${Math.abs(tarjeta.variacionPorcentual).toLocaleString('es-BO', { maximumFractionDigits: 1 })} %)`;
    return `${flecha} ${diferencia}${porcentaje} frente al periodo anterior`;
  }

  private y(valor: number): number {
    const alto = ALTO - MARGEN.arriba - MARGEN.abajo;
    return MARGEN.arriba + alto - (Math.min(Math.max(valor, 0), 100) / 100) * alto;
  }
}

function etiquetaMes(mes: string): string {
  const [anio, numero] = mes.split('-');
  return `${MESES[Number(numero) - 1]} ${anio.slice(2)}`;
}
