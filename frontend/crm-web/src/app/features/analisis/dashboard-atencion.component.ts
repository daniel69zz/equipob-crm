import { FiltrosDashboardComponent } from './filtros-dashboard.component';
import { FiltroDashboard } from './filtros-dashboard';
import { DestroyRef } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Subscription } from 'rxjs';
import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import {
  CargaAgente,
  DashboardAtencion,
  DashboardAtencionService,
  MOTIVOS,
  PorTipo,
  TarjetaAtencion,
  formatoAtencion,
} from './dashboard-atencion.service';

/**
 * SCRUM-689 · Dashboard de atención del Supervisor de Atención (SCRUM-664): CSAT (criterio 1) y tiempo promedio de
 * resolución (criterio 2) con su variación frente al periodo anterior, y las interacciones abiertas por agente y por
 * tipo en un gráfico de barras apiladas (criterio 3), para equilibrar la carga.
 */
@Component({
  selector: 'app-dashboard-atencion',
  standalone: true,
  imports: [FiltrosDashboardComponent, FormsModule, DatePipe, RouterLink],
  template: `
    <h1>Dashboard de atención</h1>
    <p class="subtitulo">Satisfacción, tiempo de resolución y carga de cada agente.</p>

    <app-filtros-dashboard tipo="atencion" [cargando]="cargando()"
      [listo]="!!dashboard() && !error()" (filtrar)="consultar($event)" />

    @if (error()) {
      <p class="error" role="status">{{ error() }}</p>
    }

    @if (dashboard(); as datos) {
      <p class="periodo">
        Del {{ datos.periodo.desde | date: 'dd/MM/yyyy' }} al {{ datos.periodo.hasta | date: 'dd/MM/yyyy' }}, frente al
        {{ datos.periodoAnterior.desde | date: 'dd/MM/yyyy' }} al {{ datos.periodoAnterior.hasta | date: 'dd/MM/yyyy' }}.
        La carga muestra las interacciones del periodo que siguen abiertas o en proceso.
      </p>
      @if (!datos.disponible) {
        <p class="error" role="status">Los datos de atención no están disponibles en este momento.</p>
      }

      <section class="tarjetas">
        @for (tarjeta of datos.tarjetas; track tarjeta.codigo) {
          <article class="tarjeta indicador">
            <span class="nombre">{{ tarjeta.nombre }}</span>
            <span class="valor" [class.sin-datos]="tarjeta.valor === null">{{ formato(tarjeta) }}</span>
            <span class="variacion" [class]="claseVariacion(tarjeta)">{{ textoVariacion(tarjeta) }}</span>
            @if (tarjeta.codigo === 'K6' && tarjeta.cantidad !== null) {
              <span class="detalle">De {{ tarjeta.cantidad }} calificaciones recibidas</span>
            }
            @if (tarjeta.codigo === 'K7' && tarjeta.cantidad !== null) {
              <span class="detalle">
                {{ tarjeta.cantidad }} consultas y reclamos cerrados
                @if (datos.reclamosPorCalificacion > 0) {
                  · {{ datos.reclamosPorCalificacion }} por calificación baja
                }
              </span>
            }
            @if (tarjeta.motivo === 'NO_DISPONIBLE') { <span class="detalle">{{ motivo(tarjeta) }}</span> }
            @if (tarjeta.codigo.startsWith('K')) {
                <a class="ver-clientes" [routerLink]="['/analisis/kpis', tarjeta.codigo, 'clientes']"
                   [queryParams]="{ desde: datos.periodo.desde, hasta: datos.periodo.hasta, segmento: filtro?.segmento || null }">Ver clientes</a>
              }
          </article>
        }
      </section>

      <section class="tarjeta">
        <h2>Interacciones abiertas por agente</h2>
        <p class="leyenda">
          <span class="muestra consulta"></span> Consultas
          <span class="muestra reclamo"></span> Reclamos
          <span class="muestra proceso"></span> En proceso
        </p>
        @for (agente of datos.carga; track agente.agente) {
          <div class="fila" [class.sin-asignar]="!agente.asignado">
            <span class="agente">{{ agente.agente }}</span>
            <span class="pista" [attr.aria-label]="descripcion(agente)" role="img">
              @for (segmento of segmentos(agente); track segmento.clase) {
                <span class="segmento" [class]="segmento.clase" [style.width.%]="segmento.ancho"
                      [attr.title]="segmento.texto"></span>
              }
            </span>
            <span class="total">{{ agente.total }}</span>
          </div>
        } @empty {
          <p class="nota">No hay interacciones abiertas.</p>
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
    .valor { font-size: 1.8rem; font-weight: 700; }
    .valor.sin-datos { color: var(--color-texto-suave); font-size: 1.3rem; }
    .variacion { font-weight: 600; font-size: .9rem; }
    .variacion.mejora { color: var(--color-exito); }
    .variacion.empeora { color: var(--color-error); }
    .variacion.igual, .variacion.sin-dato { color: var(--color-texto-suave); }
    .detalle { color: var(--color-texto-suave); font-size: .85rem; }
    .ver-clientes { font-size: .88rem; font-weight: 600; }
    h2 { font-size: 1.05rem; margin: 0 0 .5rem; }
    .leyenda { display: flex; gap: .4rem 1rem; align-items: center; flex-wrap: wrap; color: var(--color-texto-suave); font-size: .85rem; }
    .muestra { display: inline-block; width: .8rem; height: .8rem; border-radius: 3px; margin-right: -.6rem; }
    .fila { display: grid; grid-template-columns: 9rem 1fr 3rem; gap: .6rem; align-items: center; margin-bottom: .5rem; }
    .fila.sin-asignar .agente { font-style: italic; color: var(--color-texto-suave); }
    .agente { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .pista { display: flex; height: 1rem; background: #eef1f7; border-radius: 4px; overflow: hidden; }
    .total { text-align: right; font-weight: 600; font-variant-numeric: tabular-nums; }
    .consulta { background: var(--color-primario); }
    .reclamo { background: var(--color-error); }
    .proceso { background: var(--color-aviso); }
  `,
})
export class DashboardAtencionComponent  {
  private readonly servicio = inject(DashboardAtencionService);

  fecha = '';
  filtro: FiltroDashboard | null = null;
  private peticion?: Subscription;
  private readonly destruir = inject(DestroyRef);
  readonly dashboard = signal<DashboardAtencion | null>(null);
  readonly cargando = signal(false);
  readonly error = signal<string | null>(null);
  private readonly maximo = computed(() => Math.max(0, ...(this.dashboard()?.carga ?? []).map((a) => a.total)));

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
          : e.error?.mensaje ?? 'No se pudo consultar el dashboard de atención.');
      },
    });
  }

  /** Barras apiladas: consultas abiertas, reclamos abiertos y todo lo que está en proceso, a escala del más cargado. */
  segmentos(agente: CargaAgente): { clase: string; ancho: number; texto: string }[] {
    const escala = this.maximo() > 0 ? 100 / this.maximo() : 0;
    const de = (tipo: PorTipo['tipo']) => agente.porTipo.find((t) => t.tipo === tipo);
    const consultas = de('CONSULTA')?.abiertas ?? 0;
    const reclamos = de('RECLAMO')?.abiertas ?? 0;
    const enProceso = agente.porTipo.reduce((suma, t) => suma + t.enProceso, 0);
    return [
      { clase: 'consulta', ancho: consultas * escala, texto: `${consultas} consultas abiertas` },
      { clase: 'reclamo', ancho: reclamos * escala, texto: `${reclamos} reclamos abiertos` },
      { clase: 'proceso', ancho: enProceso * escala, texto: `${enProceso} en proceso` },
    ].filter((s) => s.ancho > 0);
  }

  descripcion(agente: CargaAgente): string {
    return `${agente.agente}: ` + agente.porTipo
      .map((t) => `${t.tipo === 'CONSULTA' ? 'consultas' : 'reclamos'} ${t.abiertas} abiertas y ${t.enProceso} en proceso`)
      .join(', ');
  }

  formato(tarjeta: TarjetaAtencion): string {
    return formatoAtencion(tarjeta.valor, tarjeta.unidad);
  }

  motivo(tarjeta: TarjetaAtencion): string {
    return tarjeta.motivo ? MOTIVOS[tarjeta.motivo] : '';
  }

  claseVariacion(tarjeta: TarjetaAtencion): string {
    return tarjeta.tendencia ? tarjeta.tendencia.toLowerCase() : 'sin-dato';
  }

  textoVariacion(tarjeta: TarjetaAtencion): string {
    if (tarjeta.codigo === 'ABIERTAS') {
      return tarjeta.cantidad === null ? '' : `Entre ${tarjeta.cantidad} agentes o sin asignar`;
    }
    if (tarjeta.variacion === null) {
      return tarjeta.valor === null ? 'Sin datos en el periodo' : 'Sin periodo anterior para comparar';
    }
    const flecha = tarjeta.variacion > 0 ? '▲' : tarjeta.variacion < 0 ? '▼' : '=';
    const unidad = tarjeta.unidad === 'PORCENTAJE' ? ' pts' : ' h';
    const diferencia = Math.abs(tarjeta.variacion).toLocaleString('es-BO', { maximumFractionDigits: 1 }) + unidad;
    return `${flecha} ${diferencia} frente al periodo anterior`;
  }
}
