import { FiltrosDashboardComponent } from './filtros-dashboard.component';
import { FiltroDashboard } from './filtros-dashboard';
import { DestroyRef } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';
import { DatePipe, DecimalPipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import {
  ConteoNivel,
  DashboardFidelizacion,
  DashboardFidelizacionService,
  MOTIVOS,
  PuntosMes,
  TarjetaFidelizacion,
  formatoFidelizacion,
} from './dashboard-fidelizacion.service';

type Serie = 'emitidos' | 'redimidos' | 'revertidos' | 'caducados';

const MESES = ['ene', 'feb', 'mar', 'abr', 'may', 'jun', 'jul', 'ago', 'sep', 'oct', 'nov', 'dic'];

/**
 * SCRUM-682 · Dashboard de fidelización del Gerente de Fidelización (SCRUM-663): la tasa de redención del periodo con
 * los puntos emitidos, redimidos y caducados y su variación (criterio 1), y el gráfico apilado de los puntos de cada
 * mes por tipo (criterio 2). Los ajustes manuales se muestran aparte: no entran en la tasa (criterio 4).
 * SCRUM-683 · La distribución de los clientes con puntos en BRONCE, PLATA y ORO (criterio 3).
 */
@Component({
  selector: 'app-dashboard-fidelizacion',
  standalone: true,
  imports: [FiltrosDashboardComponent, FormsModule, DatePipe, DecimalPipe, RouterLink],
  template: `
    <h1>Dashboard de fidelización</h1>
    <p class="subtitulo">Si el programa de puntos funciona: redención, puntos por mes y clientes por nivel.</p>

    <app-filtros-dashboard tipo="fidelizacion" [cargando]="cargando()"
      [listo]="!!dashboard() && !error()" (filtrar)="consultar($event)" />

    @if (error()) {
      <p class="error" role="status">{{ error() }}</p>
    }

    @if (dashboard(); as datos) {
      <p class="periodo">
        Del {{ datos.periodo.desde | date: 'dd/MM/yyyy' }} al {{ datos.periodo.hasta | date: 'dd/MM/yyyy' }}, frente al
        {{ datos.periodoAnterior.desde | date: 'dd/MM/yyyy' }} al {{ datos.periodoAnterior.hasta | date: 'dd/MM/yyyy' }}.
      </p>
      @if (!datos.disponible) {
        <p class="error" role="status">Los datos de puntos no están disponibles en este momento.</p>
      }

      <section class="tarjetas">
        @for (tarjeta of datos.tarjetas; track tarjeta.codigo) {
          <article class="tarjeta indicador">
            <span class="nombre">{{ tarjeta.nombre }}</span>
            <span class="valor" [class.sin-datos]="tarjeta.valor === null">{{ formato(tarjeta) }}</span>
            <span class="variacion" [class]="claseVariacion(tarjeta)">{{ textoVariacion(tarjeta) }}</span>
            @if (tarjeta.codigo === 'K5' && tarjeta.valor !== null) {
              <span class="detalle">Puntos redimidos por cada 100 emitidos</span>
            }
            @if (tarjeta.motivo && tarjeta.motivo !== 'SIN_DATOS') { <span class="detalle">{{ motivo(tarjeta) }}</span> }
            <!-- SCRUM-734: los clientes que redimieron en el periodo (SCRUM-714). -->
            @if (tarjeta.codigo === 'K5') {
              <a class="ver-clientes" [routerLink]="['/analisis/kpis', 'K5', 'clientes']"
                 [queryParams]="{ desde: datos.periodo.desde, hasta: datos.periodo.hasta, segmento: filtro?.segmento || null }">Ver clientes</a>
            }
          </article>
        }
      </section>

      @if (datos.ajustes; as ajustes) {
        <p class="tarjeta ajustes" role="note">
          @if (ajustes.cantidad > 0) {
            Ajustes manuales del periodo, aparte de la tasa: {{ ajustes.cantidad }}
            ({{ ajustes.sumados | number: '1.0-0' }} pts sumados y {{ ajustes.restados | number: '1.0-0' }} pts restados).
          } @else {
            No hubo ajustes manuales en el periodo.
          }
        </p>
      }

      <section class="tarjeta">
        <h2>Puntos por mes</h2>
        @if (hayMovimientos()) {
          <ul class="leyenda" aria-hidden="true">
            @for (serie of series; track serie.clave) {
              <li><span class="muestra" [class]="serie.clave"></span>{{ serie.texto }}</li>
            }
          </ul>
          <div class="grafico" role="img" [attr.aria-label]="descripcionGrafico()">
            @for (mes of datos.meses; track mes.mes) {
              <div class="columna">
                <div class="pila" [title]="tituloMes(mes)">
                  @for (serie of series; track serie.clave) {
                    <span class="segmento" [class]="serie.clave" [style.height.%]="alto(mes[serie.clave])"></span>
                  }
                </div>
                <span class="mes">{{ nombreMes(mes.mes) }}</span>
              </div>
            }
          </div>
          <table>
            <thead>
              <tr><th>Mes</th>@for (serie of series; track serie.clave) { <th>{{ serie.texto }}</th> }<th>Ajustes netos</th></tr>
            </thead>
            <tbody>
              @for (mes of datos.meses; track mes.mes) {
                <tr>
                  <td>{{ nombreMes(mes.mes) }}</td>
                  @for (serie of series; track serie.clave) { <td>{{ mes[serie.clave] | number: '1.0-0' }}</td> }
                  <td>{{ mes.ajustesNetos | number: '1.0-0' }}</td>
                </tr>
              }
            </tbody>
          </table>
        } @else {
          <p class="nota">Sin datos: no hubo movimientos de puntos en los últimos meses.</p>
        }
      </section>

      <section class="tarjeta niveles">
        <h2>Clientes por nivel</h2>
        @if (datos.clientesConPuntos > 0) {
          <div class="proporcion" role="img" [attr.aria-label]="descripcionNiveles()">
            @for (nivel of datos.niveles; track nivel.nivel) {
              @if (nivel.clientes > 0) {
                <span [class]="claseNivel(nivel)" [style.width.%]="porcentaje(nivel)" [title]="textoNivel(nivel)"></span>
              }
            }
          </div>
          @for (nivel of datos.niveles; track nivel.nivel) {
            <div class="barra">
              <span class="etiqueta"><span class="muestra" [class]="claseNivel(nivel)"></span>{{ nombreNivel(nivel) }}</span>
              <span class="pista"><span class="relleno" [class]="claseNivel(nivel)" [style.width.%]="porcentaje(nivel)"></span></span>
              <span class="cifra">{{ nivel.clientes | number: '1.0-0' }} ({{ porcentaje(nivel) | number: '1.0-1' }} %)</span>
            </div>
          }
          <p class="nota">{{ datos.clientesConPuntos | number: '1.0-0' }} clientes con movimientos en el periodo, según su nivel actual.</p>
        } @else if (datos.disponible) {
          <p class="nota">Sin datos: todavía ningún cliente tiene puntos.</p>
        } @else {
          <p class="nota">Los niveles no están disponibles en este momento.</p>
        }
      </section>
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
    .ajustes { padding: .75rem 1.25rem; margin: 0 0 1rem; color: var(--color-texto-suave); }
    h2 { font-size: 1.05rem; margin: 0 0 .75rem; }
    .leyenda { display: flex; flex-wrap: wrap; gap: 1rem; list-style: none; padding: 0; margin: 0 0 .75rem; font-size: .9rem; }
    .muestra { display: inline-block; width: .8rem; height: .8rem; border-radius: 2px; margin-right: .35rem; vertical-align: -1px; }
    .grafico { display: flex; gap: 1rem; align-items: stretch; height: 220px; padding-bottom: .25rem; margin-bottom: 1rem; }
    .columna { flex: 1; display: flex; flex-direction: column; align-items: center; gap: .35rem; min-width: 0; }
    .pila { flex: 1; width: min(3.5rem, 100%); display: flex; flex-direction: column-reverse; gap: 1px; }
    .segmento { display: block; width: 100%; }
    .segmento:last-child { border-radius: 4px 4px 0 0; }
    .mes { font-size: .85rem; color: var(--color-texto-suave); }
    .emitidos { background: var(--color-primario); }
    .redimidos { background: var(--color-acento); }
    .revertidos { background: var(--color-aviso); }
    .caducados { background: var(--color-error); }
    table { width: 100%; border-collapse: collapse; font-variant-numeric: tabular-nums; }
    th, td { text-align: right; padding: .35rem .5rem; border-bottom: 1px solid var(--color-borde); }
    th:first-child, td:first-child { text-align: left; }
    .niveles { margin-top: 1rem; }
    .proporcion { display: flex; height: 1.1rem; border-radius: 999px; overflow: hidden; gap: 2px; margin-bottom: 1rem; }
    .barra { display: grid; grid-template-columns: 8rem 1fr 8rem; gap: .6rem; align-items: center; margin-bottom: .45rem; }
    .pista { height: .8rem; background: #eef1f7; border-radius: 999px; overflow: hidden; }
    .relleno { display: block; height: 100%; border-radius: 999px; }
    .cifra { text-align: right; font-variant-numeric: tabular-nums; }
    .bronce { background: #a0612b; }
    .plata { background: #8a94a6; }
    .oro { background: #c99a06; }
    .sin-nivel { background: var(--color-borde-fuerte); }
  `,
})
export class DashboardFidelizacionComponent  {
  private readonly servicio = inject(DashboardFidelizacionService);

  readonly series: { clave: Serie; texto: string }[] = [
    { clave: 'emitidos', texto: 'Emitidos' },
    { clave: 'redimidos', texto: 'Redimidos' },
    { clave: 'revertidos', texto: 'Revertidos' },
    { clave: 'caducados', texto: 'Caducados' },
  ];

  fecha = '';
  filtro: FiltroDashboard | null = null;
  private peticion?: Subscription;
  private readonly destruir = inject(DestroyRef);
  readonly dashboard = signal<DashboardFidelizacion | null>(null);
  readonly cargando = signal(false);
  readonly error = signal<string | null>(null);
  /** Alto de la pila más alta: la suma de los cuatro tipos del mes con más puntos. */
  private readonly maximo = computed(() => Math.max(0, ...(this.dashboard()?.meses ?? []).map((m) => total(m))));
  readonly hayMovimientos = computed(() => this.maximo() > 0);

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
          : e.error?.mensaje ?? 'No se pudo consultar el dashboard de fidelización.');
      },
    });
  }

  formato(tarjeta: TarjetaFidelizacion): string {
    return formatoFidelizacion(tarjeta.valor, tarjeta.unidad);
  }

  motivo(tarjeta: TarjetaFidelizacion): string {
    return tarjeta.motivo ? MOTIVOS[tarjeta.motivo] : '';
  }

  alto(puntos: number): number {
    return this.maximo() > 0 ? (puntos / this.maximo()) * 100 : 0;
  }

  nombreMes(mes: string): string {
    const [anio, numero] = mes.split('-');
    return `${MESES[Number(numero) - 1]} ${anio}`;
  }

  tituloMes(mes: PuntosMes): string {
    return `${this.nombreMes(mes.mes)}: ` + this.series.map((s) => `${s.texto.toLowerCase()} ${mes[s.clave]}`).join(', ');
  }

  descripcionGrafico(): string {
    return 'Puntos por mes. ' + (this.dashboard()?.meses ?? []).map((m) => this.tituloMes(m)).join('. ');
  }

  porcentaje(nivel: ConteoNivel): number {
    const total = this.dashboard()?.clientesConPuntos ?? 0;
    return total > 0 ? (nivel.clientes / total) * 100 : 0;
  }

  claseNivel(nivel: ConteoNivel): string {
    return nivel.nivel ? nivel.nivel.toLowerCase() : 'sin-nivel';
  }

  nombreNivel(nivel: ConteoNivel): string {
    return nivel.nivel ? nivel.nivel.charAt(0) + nivel.nivel.slice(1).toLowerCase() : 'Sin nivel todavía';
  }

  textoNivel(nivel: ConteoNivel): string {
    return `${this.nombreNivel(nivel)}: ${nivel.clientes} clientes`;
  }

  descripcionNiveles(): string {
    return 'Clientes por nivel. ' + (this.dashboard()?.niveles ?? []).map((n) => this.textoNivel(n)).join(', ');
  }

  claseVariacion(tarjeta: TarjetaFidelizacion): string {
    return tarjeta.tendencia ? tarjeta.tendencia.toLowerCase() : 'sin-dato';
  }

  /** Flecha con la diferencia y el porcentaje frente al periodo anterior. */
  textoVariacion(tarjeta: TarjetaFidelizacion): string {
    if (tarjeta.variacion === null) {
      return tarjeta.valor === null ? 'Sin puntos emitidos en el periodo' : 'Sin periodo anterior para comparar';
    }
    const flecha = tarjeta.variacion > 0 ? '▲' : tarjeta.variacion < 0 ? '▼' : '=';
    const diferencia = tarjeta.unidad === 'PORCENTAJE'
      ? `${Math.abs(tarjeta.variacion).toLocaleString('es-BO', { maximumFractionDigits: 1 })} puntos porcentuales`
      : `${Math.abs(tarjeta.variacion).toLocaleString('es-BO', { maximumFractionDigits: 0 })} pts`;
    const porcentaje = tarjeta.variacionPorcentual === null ? ''
      : ` (${Math.abs(tarjeta.variacionPorcentual).toLocaleString('es-BO', { maximumFractionDigits: 1 })} %)`;
    return `${flecha} ${diferencia}${porcentaje} frente al periodo anterior`;
  }
}

function total(mes: PuntosMes): number {
  return mes.emitidos + mes.redimidos + mes.revertidos + mes.caducados;
}
