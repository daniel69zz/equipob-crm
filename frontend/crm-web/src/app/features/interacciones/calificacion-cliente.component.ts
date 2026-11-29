import { DatePipe } from '@angular/common';
import { Component, effect, inject, input, signal } from '@angular/core';
import { CalificacionCompra, CalificacionesService } from './calificaciones.service';

/**
 * Última calificación post-compra del cliente en su ficha de interacciones (SCRUM-649, criterio de aceptación 5 de
 * SCRUM-643): las estrellas, el comentario, la compra y si generó un reclamo. Si no se pudo consultar, avisa sin
 * bloquear el resto de la pantalla.
 */
@Component({
  selector: 'app-calificacion-cliente',
  standalone: true,
  imports: [DatePipe],
  template: `
    <section class="tarjeta calificacion" aria-labelledby="titulo-calificacion">
      <h2 id="titulo-calificacion">Última calificación post-compra</h2>
      @if (cargando()) {
        <p class="suave">Cargando…</p>
      } @else if (error()) {
        <p class="suave" role="status">No se pudo consultar la calificación en este momento.</p>
      } @else {
        @if (ultima(); as calificacion) {
          <p class="estrellas" [class.baja]="calificacion.puntaje <= 2"
            [attr.aria-label]="calificacion.puntaje + ' de 5 estrellas'">
            <span aria-hidden="true">{{ estrellas(calificacion.puntaje) }}</span>
            <strong>{{ calificacion.puntaje }}/5</strong>
          </p>
          @if (calificacion.comentario) {
            <blockquote>«{{ calificacion.comentario }}»</blockquote>
          } @else {
            <p class="suave">Sin comentario.</p>
          }
          <p class="detalle">
            Compra {{ calificacion.idCompra }} ·
            <time [attr.datetime]="calificacion.calificadaEn">{{ calificacion.calificadaEn | date: 'dd/MM/yyyy HH:mm' }}</time>
            @if (calificacion.reclamoId) {
              · <span class="reclamo">Generó el reclamo n.º {{ calificacion.reclamoId }}</span>
            }
          </p>
        } @else {
          <p class="suave">El cliente todavía no calificó ninguna compra.</p>
        }
      }
    </section>
  `,
  styles: `
    .calificacion { padding: 1rem 1.25rem; margin: 1rem 0; }
    h2 { margin: 0 0 .5rem; font-size: 1rem; }
    .estrellas { display: flex; align-items: center; gap: .5rem; margin: 0; font-size: 1.3rem; color: #b54708; }
    .estrellas strong { font-size: .95rem; color: inherit; }
    .estrellas.baja { color: #b42318; }
    blockquote { margin: .5rem 0 0; font-style: italic; overflow-wrap: anywhere; }
    .detalle { margin: .5rem 0 0; color: var(--color-texto-suave); font-size: .85rem; }
    .reclamo { color: #b42318; font-weight: 600; }
    .suave { margin: 0; color: var(--color-texto-suave); }
  `,
})
export class CalificacionClienteComponent {
  readonly clienteId = input.required<number>();

  private readonly servicio = inject(CalificacionesService);
  readonly ultima = signal<CalificacionCompra | null>(null);
  readonly cargando = signal(true);
  readonly error = signal(false);

  constructor() {
    effect(() => this.cargar(this.clienteId()), { allowSignalWrites: true });
  }

  estrellas(puntaje: number): string {
    return '★'.repeat(puntaje) + '☆'.repeat(5 - puntaje);
  }

  private cargar(clienteId: number): void {
    this.cargando.set(true);
    this.error.set(false);
    this.servicio.delCliente(clienteId, 1).subscribe({
      next: (calificaciones) => {
        this.ultima.set(calificaciones[0] ?? null);
        this.cargando.set(false);
      },
      error: () => {
        this.error.set(true);
        this.cargando.set(false);
      },
    });
  }
}
