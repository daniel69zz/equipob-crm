import { DatePipe } from '@angular/common';
import { Component, ElementRef, HostListener, OnInit, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { IconoComponent } from '../../core/ui/icono.component';
import { AlertaKpi, AlertasKpiService, formatoAlerta } from './alertas-kpi.service';

/**
 * SCRUM-702 · Campana de alertas de KPIs en rojo (criterio 3 de SCRUM-666): cuántas faltan leer y, al abrirla, las
 * últimas alertas con el KPI, el valor, la meta y si sigue en rojo, cada una con «Marcar como leída».
 */
@Component({
  selector: 'app-campana-alertas-kpi',
  standalone: true,
  imports: [DatePipe, RouterLink, IconoComponent],
  template: `
    <button type="button" class="campana" [attr.aria-expanded]="abierta()" (click)="alternar()"
            [attr.aria-label]="servicio.noLeidas() ? 'Alertas de KPIs: ' + servicio.noLeidas() + ' sin leer' : 'Alertas de KPIs'">
      <app-icono nombre="alerta" />
      @if (servicio.noLeidas()) { <span class="contador">{{ servicio.noLeidas() }}</span> }
    </button>
    @if (abierta()) {
      <section class="panel" role="dialog" aria-label="Alertas de KPIs en rojo">
        <header>
          <strong>Alertas de KPIs</strong>
          <a routerLink="/analisis/kpis" (click)="abierta.set(false)">Ver indicadores</a>
        </header>
        @if (cargando()) {
          <p class="nota">Consultando alertas…</p>
        } @else {
          @for (alerta of alertas(); track alerta.id) {
            <article class="alerta" [class.leida]="alerta.leidaEn">
              <p class="titulo"><span class="codigo">{{ alerta.codigo }}</span> {{ alerta.nombre }}</p>
              <p>
                {{ formato(alerta.valor, alerta) }} frente a la meta {{ formato(alerta.meta, alerta) }}
                · {{ alerta.fecha | date: 'dd/MM/yyyy' }}
              </p>
              <p class="estado">{{ alerta.abierta ? 'Sigue en rojo' : 'Ya salió del rojo' }}</p>
              @if (!alerta.leidaEn) {
                <button type="button" class="secundario" [disabled]="marcando() === alerta.id" (click)="marcar(alerta)">
                  Marcar como leída
                </button>
              }
            </article>
          } @empty {
            <p class="nota">No hay alertas de KPIs.</p>
          }
        }
      </section>
    }
  `,
  styles: `
    :host { position: relative; display: inline-block; }
    .campana {
      position: relative; display: inline-grid; place-items: center; width: 36px; height: 36px; margin-left: 0.5rem;
      border-radius: 10px; color: var(--color-texto-suave); background: transparent; padding: 0;
    }
    .campana:hover { background: var(--color-superficie); color: var(--color-texto); }
    .contador {
      position: absolute; top: 2px; right: 0; min-width: 18px; height: 18px; padding: 0 4px; border-radius: 9px;
      background: var(--color-error, #b42318); color: #fff; font-size: 0.7rem; font-weight: 700; line-height: 18px;
    }
    .panel {
      position: absolute; right: 0; top: 44px; z-index: 20; width: min(360px, 90vw); max-height: 70vh; overflow-y: auto;
      padding: .75rem; background: #fff; border: 1px solid var(--color-borde); border-radius: var(--radio);
      box-shadow: 0 12px 32px rgba(15, 23, 42, .16);
    }
    header { display: flex; justify-content: space-between; align-items: center; margin-bottom: .5rem; }
    .alerta { padding: .6rem; border-left: 4px solid var(--color-error); background: var(--color-error-claro); border-radius: 6px; margin-bottom: .5rem; }
    .alerta.leida { border-left-color: var(--color-borde); background: var(--color-superficie-suave); }
    .alerta p { margin: 0 0 .25rem; font-size: .88rem; }
    .titulo { font-weight: 600; }
    .codigo { font-family: monospace; }
    .estado, .nota { color: var(--color-texto-suave); }
  `,
})
export class CampanaAlertasKpiComponent implements OnInit {
  readonly servicio = inject(AlertasKpiService);
  private readonly elemento = inject(ElementRef<HTMLElement>);

  readonly abierta = signal(false);
  readonly cargando = signal(false);
  readonly alertas = signal<AlertaKpi[]>([]);
  readonly marcando = signal<number | null>(null);

  ngOnInit(): void {
    this.servicio.actualizarNoLeidas();
  }

  /** Cierra el panel al hacer clic fuera de la campana. */
  @HostListener('document:click', ['$event'])
  cerrarFuera(evento: MouseEvent): void {
    if (this.abierta() && !this.elemento.nativeElement.contains(evento.target as Node)) {
      this.abierta.set(false);
    }
  }

  alternar(): void {
    this.abierta.update((abierta) => !abierta);
    if (this.abierta()) {
      this.cargando.set(true);
      this.servicio.listar().subscribe({
        next: (alertas) => {
          this.alertas.set(alertas);
          this.cargando.set(false);
        },
        error: () => this.cargando.set(false),
      });
    }
  }

  marcar(alerta: AlertaKpi): void {
    this.marcando.set(alerta.id);
    this.servicio.marcarLeida(alerta).subscribe({
      next: () => {
        this.alertas.update((lista) => lista.map((a) => (a.id === alerta.id ? { ...a, leidaEn: new Date().toISOString() } : a)));
        this.marcando.set(null);
      },
      error: () => this.marcando.set(null),
    });
  }

  formato(valor: number, alerta: AlertaKpi): string {
    return formatoAlerta(valor, alerta.unidad);
  }
}
