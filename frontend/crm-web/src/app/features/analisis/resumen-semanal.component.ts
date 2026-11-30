import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Component, Injectable, OnInit, inject, signal } from '@angular/core';
import { finalize } from 'rxjs';

/** Suscripción del usuario actual al resumen semanal de KPIs (SCRUM-749). */
export interface EstadoSuscripcion {
  suscrito: boolean;
  correo: string | null;
  suscritaEn: string | null;
}

const URL = '/api/segmentacion/reportes/resumen-semanal/suscripcion';

@Injectable({ providedIn: 'root' })
export class ResumenSemanalService {
  private readonly http = inject(HttpClient);

  estado() {
    return this.http.get<EstadoSuscripcion>(URL);
  }

  suscribir() {
    return this.http.put<EstadoSuscripcion>(URL, null);
  }

  darDeBaja() {
    return this.http.delete<EstadoSuscripcion>(URL);
  }
}

/**
 * Casilla «Recibir cada lunes el resumen por correo» (SCRUM-749, SCRUM-717). El correo llega a la dirección del
 * usuario en el CRM; sin dirección no se puede suscribir y se indica a quién pedirla. Darse de baja aquí equivale al
 * enlace del correo.
 */
@Component({
  selector: 'app-resumen-semanal',
  standalone: true,
  template: `
    @if (estado(); as e) {
      <div class="resumen" role="group" aria-labelledby="resumen-titulo">
        <label class="casilla">
          <input type="checkbox" [checked]="e.suscrito" [disabled]="ocupado() || (!e.suscrito && !e.correo)"
                 (change)="alternar(e.suscrito, $event)" aria-describedby="resumen-ayuda" />
          <span id="resumen-titulo">Recibir cada lunes el resumen por correo</span>
        </label>
        <small id="resumen-ayuda" class="ayuda">
          @if (!e.correo) {
            Su usuario no tiene un correo registrado; pida al administrador del CRM que lo agregue.
          } @else if (e.suscrito) {
            Llega a {{ e.correo }} los lunes a las 08:00 con el semáforo y la variación de cada KPI.
          } @else {
            Se enviará a {{ e.correo }}.
          }
        </small>
        @if (error()) { <small class="error" role="alert">{{ error() }}</small> }
      </div>
    }
  `,
  styles: `
    .resumen { display: grid; gap: .2rem; max-width: 340px; }
    .casilla { display: flex; gap: .5rem; align-items: center; font-weight: 600; cursor: pointer; }
    .ayuda { color: var(--color-texto-suave); }
    .error { color: var(--color-error, #b42318); }
  `,
})
export class ResumenSemanalComponent implements OnInit {
  private readonly api = inject(ResumenSemanalService);

  readonly estado = signal<EstadoSuscripcion | null>(null);
  readonly ocupado = signal(false);
  readonly error = signal('');

  ngOnInit() {
    this.api.estado().subscribe({
      next: estado => this.estado.set(estado),
      // Sin el estado no se muestra la casilla: el resto de la pantalla sigue funcionando.
      error: () => this.estado.set(null),
    });
  }

  alternar(suscrito: boolean, evento: Event) {
    const casilla = evento.target as HTMLInputElement;
    this.error.set('');
    this.ocupado.set(true);
    (suscrito ? this.api.darDeBaja() : this.api.suscribir())
      .pipe(finalize(() => this.ocupado.set(false)))
      .subscribe({
        next: estado => this.estado.set(estado),
        error: (e: HttpErrorResponse) => {
          this.error.set(e.error?.mensaje ?? 'No se pudo cambiar la suscripción. Intente de nuevo.');
          // La casilla vuelve a mostrar el estado real.
          casilla.checked = suscrito;
        },
      });
  }
}
