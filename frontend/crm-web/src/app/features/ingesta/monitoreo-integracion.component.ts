import { DatePipe } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, OnInit, inject, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { EventoFallido, Monitoreo, MonitoreoIntegracionService, Situacion } from './monitoreo-integracion.service';

const NOMBRES_SITUACION: Record<Situacion, string> = {
  REINTENTANDO: 'Reintentando',
  MENSAJE_MUERTO: 'Mensaje muerto',
  RESUELTO: 'Resuelto',
};

/**
 * SCRUM-730 · Panel de monitoreo de la integración con Marketplace y Ventas (SCRUM-713): por tipo de evento, los
 * recibidos o publicados, procesados, fallidos y en mensajes muertos del día (criterio 1); una advertencia si pasan
 * más de 24 horas sin calificaciones RIO-CRM-07 (criterio 2); y el motivo y el reproceso de cada fallido (criterio 3).
 */
@Component({
  selector: 'app-monitoreo-integracion',
  standalone: true,
  imports: [FormsModule, DatePipe],
  template: `
    <h1>Monitoreo de la integración</h1>
    <p class="subtitulo">Eventos intercambiados con Marketplace y Ventas por Pub/Sub y el resultado de cada uno.</p>

    <form class="tarjeta filtros" (ngSubmit)="consultar()">
      <div>
        <label for="dia">Día</label>
        <input id="dia" name="dia" type="date" [(ngModel)]="dia" />
      </div>
      <div class="acciones">
        <button type="submit" [disabled]="cargando()">Actualizar</button>
        <button type="button" class="secundario" (click)="hoy()">Hoy</button>
      </div>
    </form>

    @if (error()) {
      <p class="error" role="status">{{ error() }}</p>
    }
    @if (mensaje(); as aviso) {
      <div class="mensaje" [class.mensaje-error]="aviso.tipo === 'error'" role="status">
        <span>{{ aviso.texto }}</span>
        <button type="button" class="cerrar" aria-label="Cerrar mensaje" (click)="mensaje.set(null)">×</button>
      </div>
    }

    @if (monitoreo(); as datos) {
      @if (datos.calificaciones.sinEventosRecientes) {
        <div class="advertencia" role="alert">
          @if (datos.calificaciones.ultimoRecibido) {
            Hace más de {{ datos.calificaciones.horasSinEventos }} horas que no llegan calificaciones RIO-CRM-07: la
            última se recibió el {{ datos.calificaciones.ultimoRecibido | date: 'dd/MM/yyyy HH:mm' }}. Revise la
            suscripción de Pub/Sub.
          } @else {
            Todavía no se recibió ninguna calificación RIO-CRM-07. Revise la suscripción de Pub/Sub.
          }
        </div>
      }

      <section class="flujo">
        <h2>RIO-CRM-07 · Calificaciones recibidas</h2>
        <div class="resumen">
          <article class="tarjeta"><span class="cantidad">{{ datos.calificaciones.conteos.recibidos }}</span><span>Recibidos</span></article>
          <article class="tarjeta ok"><span class="cantidad">{{ datos.calificaciones.conteos.procesados }}</span><span>Procesados</span></article>
          <article class="tarjeta aviso"><span class="cantidad">{{ datos.calificaciones.conteos.descartados }}</span><span>Duplicados</span></article>
          <article class="tarjeta falla"><span class="cantidad">{{ datos.calificaciones.conteos.fallidos }}</span><span>Fallidos</span></article>
          <article class="tarjeta muerto"><span class="cantidad">{{ datos.calificaciones.conteos.mensajesMuertos }}</span><span>Mensajes muertos</span></article>
        </div>
        <p class="nota">
          Última recepción:
          {{ datos.calificaciones.ultimoRecibido ? (datos.calificaciones.ultimoRecibido | date: 'dd/MM/yyyy HH:mm') : 'nunca' }}
        </p>
      </section>

      <section class="flujo">
        <h2>RIO-CRM-08 · Avisos de riesgo publicados</h2>
        <div class="resumen">
          <article class="tarjeta"><span class="cantidad">{{ datos.avisos.conteos.generados }}</span><span>Generados</span></article>
          <article class="tarjeta ok"><span class="cantidad">{{ datos.avisos.conteos.publicados }}</span><span>Publicados</span></article>
          <article class="tarjeta aviso"><span class="cantidad">{{ datos.avisos.conteos.pendientes }}</span><span>Pendientes</span></article>
          <article class="tarjeta falla"><span class="cantidad">{{ datos.avisos.conteos.fallidos }}</span><span>Fallidos</span></article>
          <article class="tarjeta muerto"><span class="cantidad">{{ datos.avisos.conteos.mensajesMuertos }}</span><span>Mensajes muertos</span></article>
        </div>
        <p class="nota">
          Un aviso con {{ datos.avisos.maxIntentos }} intentos fallidos cuenta como mensaje muerto. Última publicación:
          {{ datos.avisos.ultimoPublicado ? (datos.avisos.ultimoPublicado | date: 'dd/MM/yyyy HH:mm') : 'nunca' }}
        </p>
      </section>

      <div class="tarjeta">
        <h2>Eventos fallidos del día</h2>
        <table>
          <thead>
            <tr>
              <th>Fecha</th>
              <th>Tipo</th>
              <th>Referencia</th>
              <th>Situación</th>
              <th>Motivo</th>
              <th>Acciones</th>
            </tr>
          </thead>
          <tbody>
            @for (evento of datos.fallidos; track clave(evento)) {
              <tr [class.seleccionado]="seleccionado() === clave(evento)">
                <td class="fecha">{{ evento.fecha | date: 'dd/MM/yyyy HH:mm:ss' }}</td>
                <td>{{ evento.tipo }}</td>
                <td>{{ evento.referencia }}</td>
                <td>
                  <span class="etiqueta" [class]="'situacion-' + evento.situacion">{{ nombreSituacion(evento.situacion) }}</span>
                  @if (evento.intentos !== null) { <small>{{ evento.intentos }} intentos</small> }
                  @if (evento.reprocesadoPor) { <small>Reprocesado por {{ evento.reprocesadoPor }}</small> }
                </td>
                <td class="motivo">{{ evento.motivo ?? '—' }}</td>
                <td class="acciones-evento">
                  <button type="button" class="secundario" [attr.aria-expanded]="seleccionado() === clave(evento)"
                          (click)="seleccionar(evento)">
                    {{ seleccionado() === clave(evento) ? 'Ocultar' : 'Ver detalle' }}
                  </button>
                  <button type="button" [disabled]="procesando() !== null" (click)="reprocesar(evento)">
                    {{ procesando() === clave(evento) ? 'Enviando…' : 'Reprocesar' }}
                  </button>
                </td>
              </tr>
              @if (seleccionado() === clave(evento)) {
                <tr class="detalle">
                  <td colspan="6">
                    <p><strong>Motivo del error:</strong> {{ evento.motivo ?? 'No informado' }}</p>
                    <p><strong>Identificador del evento:</strong> <code>{{ evento.idEvento ?? 'sin identificador' }}</code></p>
                    @if (contenido() === null) {
                      <p>Consultando el mensaje…</p>
                    } @else {
                      <pre>{{ contenido() }}</pre>
                    }
                  </td>
                </tr>
              }
            } @empty {
              <tr><td colspan="6">No hay eventos fallidos pendientes en este día.</td></tr>
            }
          </tbody>
        </table>
      </div>
    }
  `,
  styles: `
    .subtitulo { color: var(--color-texto-suave); margin-top: 0; }
    .filtros { display: flex; flex-wrap: wrap; gap: 1rem; align-items: end; margin-bottom: 1rem; }
    .acciones { display: flex; gap: 0.5rem; }
    .advertencia {
      margin-bottom: 1rem; padding: 0.8rem 1rem; color: var(--color-aviso); background: var(--color-aviso-claro);
      border: 1px solid var(--color-aviso); border-radius: var(--radio); font-weight: 600;
    }
    .mensaje {
      display: flex; align-items: center; justify-content: space-between; gap: 1rem; margin-bottom: 1rem;
      padding: 0.8rem 1rem; color: var(--color-exito); background: var(--color-exito-claro);
      border: 1px solid var(--color-exito); border-radius: var(--radio);
    }
    .mensaje.mensaje-error { color: var(--color-error); background: var(--color-error-claro); border-color: var(--color-error); }
    .cerrar { padding: 0.1rem 0.4rem; color: inherit; background: transparent; font-size: 1.25rem; }
    .flujo h2, .tarjeta h2 { font-size: 1.05rem; margin: 0 0 0.6rem; }
    .resumen { display: grid; grid-template-columns: repeat(auto-fill, minmax(140px, 1fr)); gap: 1rem; }
    .resumen .tarjeta { display: flex; flex-direction: column; gap: 0.2rem; padding: 1rem; border-left-width: 4px; }
    .resumen .ok { border-left-color: var(--color-exito); }
    .resumen .aviso { border-left-color: var(--color-aviso); }
    .resumen .falla { border-left-color: var(--color-error); }
    .resumen .muerto { border-left-color: #6b1d1d; }
    .cantidad { font-size: 1.6rem; font-weight: 700; }
    .nota { color: var(--color-texto-suave); font-size: 0.9rem; margin: 0.5rem 0 1.25rem; }
    .fecha { white-space: nowrap; }
    .motivo { color: var(--color-texto-suave); font-size: 0.9rem; }
    small { display: block; margin-top: 0.3rem; color: var(--color-texto-suave); }
    .acciones-evento { display: flex; flex-direction: column; gap: 0.4rem; min-width: 130px; }
    .seleccionado > td { background: var(--color-superficie-suave); }
    .detalle > td { padding: 1rem; background: var(--color-superficie-suave); }
    .detalle p { margin: 0 0 0.5rem; }
    pre { margin: 0; padding: 0.75rem; overflow-x: auto; background: #fff; border-radius: var(--radio); font-size: 0.8rem; }
    .etiqueta { padding: 0.15rem 0.5rem; border-radius: 999px; font-size: 0.8rem; font-weight: 600; background: #eef1f7; }
    .situacion-REINTENTANDO { color: var(--color-aviso); background: var(--color-aviso-claro); }
    .situacion-MENSAJE_MUERTO { color: var(--color-error); background: var(--color-error-claro); }
  `,
})
export class MonitoreoIntegracionComponent implements OnInit {
  private readonly servicio = inject(MonitoreoIntegracionService);

  dia = '';
  readonly monitoreo = signal<Monitoreo | null>(null);
  readonly cargando = signal(false);
  readonly error = signal<string | null>(null);
  readonly mensaje = signal<{ tipo: 'exito' | 'error'; texto: string } | null>(null);
  readonly seleccionado = signal<string | null>(null);
  readonly contenido = signal<string | null>(null);
  readonly procesando = signal<string | null>(null);

  ngOnInit(): void {
    this.consultar();
  }

  consultar(): void {
    this.cargando.set(true);
    this.error.set(null);
    this.servicio.consultar(this.dia).subscribe({
      next: (datos) => {
        this.monitoreo.set(datos);
        this.dia = datos.calificaciones.dia;
        this.cargando.set(false);
      },
      error: (e: HttpErrorResponse) => {
        this.cargando.set(false);
        this.error.set(e.error?.mensaje ?? 'No se pudo consultar el monitoreo de la integración.');
      },
    });
  }

  hoy(): void {
    this.dia = '';
    this.consultar();
  }

  clave(evento: EventoFallido): string {
    return `${evento.tipo}-${evento.id}`;
  }

  nombreSituacion(situacion: Situacion | null): string {
    return situacion ? NOMBRES_SITUACION[situacion] : 'Fallido';
  }

  seleccionar(evento: EventoFallido): void {
    const clave = this.clave(evento);
    if (this.seleccionado() === clave) {
      this.seleccionado.set(null);
      return;
    }
    this.seleccionado.set(clave);
    this.contenido.set(null);
    this.servicio.contenido(evento).subscribe({
      next: (contenido) => this.contenido.set(formatear(contenido)),
      error: () => this.contenido.set('No se pudo consultar el mensaje.'),
    });
  }

  reprocesar(evento: EventoFallido): void {
    this.procesando.set(this.clave(evento));
    this.mensaje.set(null);
    this.servicio.reprocesar(evento).subscribe({
      next: () => {
        this.procesando.set(null);
        this.seleccionado.set(null);
        this.mensaje.set({
          tipo: 'exito',
          texto: evento.tipo === 'RIO-CRM-07'
            ? 'La calificación se volvió a procesar; su resultado queda en la bitácora.'
            : 'El aviso se publicará en el próximo ciclo del publicador.',
        });
        this.consultar();
      },
      error: (e: HttpErrorResponse) => {
        this.procesando.set(null);
        this.mensaje.set({ tipo: 'error', texto: e.error?.mensaje ?? 'No se pudo reprocesar el evento.' });
        this.consultar();
      },
    });
  }
}

/** Muestra el JSON con sangría; si no es JSON válido, tal como llegó. */
function formatear(contenido: string): string {
  try {
    return JSON.stringify(JSON.parse(contenido), null, 2);
  } catch {
    return contenido;
  }
}
