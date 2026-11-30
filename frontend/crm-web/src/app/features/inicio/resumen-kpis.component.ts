import { DatePipe } from '@angular/common';
import { Component, DestroyRef, OnInit, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { Permisos } from '../../core/auth/sesion';
import { MetasKpiService, SerieKpisConSemaforo } from '../analisis/metas-kpi.service';
import { TarjetaKpiComponent } from '../analisis/tarjeta-kpi.component';

/** SCRUM-758: el inicio reutiliza los valores y el semáforo del servicio de KPIs. */
@Component({
  selector: 'app-resumen-kpis',
  standalone: true,
  imports: [DatePipe, RouterLink, TarjetaKpiComponent],
  template: `
    <section aria-labelledby="titulo-resumen-kpis" class="resumen-kpis">
      <header>
        <div>
          <h2 id="titulo-resumen-kpis">Resumen de KPIs</h2>
          <p>Último valor disponible de cada indicador en los últimos 30 días cerrados.</p>
        </div>
        <a routerLink="/analisis/kpis">Ver indicadores clave</a>
      </header>
      @if (cargando()) {
        <p role="status">Cargando los indicadores…</p>
      } @else if (error()) {
        <p role="alert">No se pudo cargar el resumen de KPIs. Los demás módulos siguen disponibles.</p>
        <button type="button" class="secundario" (click)="cargar()">Reintentar resumen de KPIs</button>
      } @else {
        @if (datos(); as resumen) {
        <p class="periodo">Del {{ resumen.desde | date: 'dd/MM/yyyy' }} al {{ resumen.hasta | date: 'dd/MM/yyyy' }}.</p>
        <ul class="kpis" aria-label="Resumen de los siete KPIs">
          @for (kpi of resumen.kpis; track kpi.codigo) {
            <li>
              <a class="enlace-kpi" [routerLink]="['/analisis/kpis', kpi.codigo, 'clientes']"
                 [queryParams]="{ desde: resumen.desde, hasta: resumen.hasta }"
                 [attr.aria-label]="'Ver clientes de ' + kpi.codigo + ' ' + kpi.nombre">
                <app-tarjeta-kpi [kpi]="kpi"><span class="ver-clientes">Ver clientes</span></app-tarjeta-kpi>
              </a>
            </li>
          } @empty {
            <li>No hay indicadores disponibles.</li>
          }
        </ul>
        }
      }
    </section>
  `,
  styles: `
    .resumen-kpis { margin-bottom: 2rem; }
    header { display: flex; justify-content: space-between; gap: 1rem; align-items: start; flex-wrap: wrap; }
    h2 { margin: 0; }
    header p, .periodo { color: var(--color-texto-suave); font-size: .9rem; }
    header p { margin: .4rem 0; }
    .kpis { list-style: none; margin: 0; padding: 0; display: grid; gap: 1rem;
      grid-template-columns: repeat(auto-fit, minmax(min(100%, 220px), 1fr)); }
    li { min-width: 0; }
    .enlace-kpi { display: block; height: 100%; color: inherit; border-radius: var(--radio); }
    .enlace-kpi:hover { text-decoration: none; box-shadow: var(--sombra-2); }
    .enlace-kpi:focus-visible { outline: 3px solid var(--color-primario); outline-offset: 3px; }
    app-tarjeta-kpi { height: 100%; }
    .ver-clientes { font-size: .85rem; color: var(--color-primario); }
  `,
})
export class ResumenKpisComponent implements OnInit {
  private readonly servicio = inject(MetasKpiService);
  private readonly auth = inject(AuthService);
  private readonly destruir = inject(DestroyRef);
  readonly datos = signal<SerieKpisConSemaforo | null>(null);
  readonly cargando = signal(false);
  readonly error = signal(false);

  ngOnInit(): void { this.cargar(); }

  cargar(): void {
    if (!this.auth.tienePermiso(Permisos.REPORTES_CONSULTAR) || this.cargando()) return;
    this.cargando.set(true);
    this.error.set(false);
    this.servicio.semaforos().pipe(takeUntilDestroyed(this.destruir)).subscribe({
      next: (datos) => { this.datos.set(datos); this.cargando.set(false); },
      error: () => { this.error.set(true); this.cargando.set(false); },
    });
  }
}
