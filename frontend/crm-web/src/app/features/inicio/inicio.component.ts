import { Component, OnInit, computed, inject, signal } from '@angular/core';
import { HttpErrorResponse } from '@angular/common/http';
import { RouterLink } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { Permisos } from '../../core/auth/sesion';
import { IconoComponent } from '../../core/ui/icono.component';
import { Bitacora, EventoRecibido, IngestaService } from '../ingesta/ingesta.service';
import { forkJoin } from 'rxjs';
import { ResumenKpisComponent } from './resumen-kpis.component';

interface Modulo {
  titulo: string;
  descripcion: string;
  permiso: string;
  icono: string;
  ruta?: string;
}

/** Módulos del CRM. Cada usuario ve solo los que su rol permite; los que no tienen ruta llegan en próximos sprints. */
const MODULOS: Modulo[] = [
  {
    titulo: 'Clientes',
    descripcion: 'Perfil único, historial de cambios, compras y consentimiento de cada cliente.',
    permiso: Permisos.CLIENTE_CONSULTAR,
    icono: 'clientes',
    ruta: '/clientes',
  },
  {
    titulo: 'Revisión de perfiles',
    descripcion: 'Perfiles incompletos o inconsistentes, con el motivo de cada uno.',
    permiso: Permisos.CLIENTE_CONSULTAR,
    icono: 'revision',
    ruta: '/perfiles/revision',
  },
  {
    titulo: 'Clientes inactivos',
    descripcion: 'Clientes que no compran desde hace un tiempo, para actuar antes de perderlos.',
    permiso: Permisos.INDICADORES_CONSULTAR,
    icono: 'inactivos',
    ruta: '/clientes-inactivos',
  },
  {
    titulo: 'Retención por cohortes',
    descripcion: 'Qué porcentaje de clientes vuelve a comprar en cada mes después de su primera compra.',
    permiso: Permisos.INDICADORES_CONSULTAR,
    icono: 'cohortes',
    ruta: '/analisis/cohortes',
  },
  {
    titulo: 'Eventos de venta',
    descripcion: 'Bitácora de lo que llega de Marketplace y Ventas, y reproceso de los fallidos.',
    permiso: Permisos.EVENTOS_REPROCESAR,
    icono: 'eventos',
    ruta: '/eventos',
  },
  {
    titulo: 'Usuarios',
    descripcion: 'Usuarios internos y asignación de roles.',
    permiso: Permisos.USUARIOS_ADMINISTRAR,
    icono: 'usuarios',
    ruta: '/admin/usuarios',
  },
  {
    titulo: 'Roles y permisos',
    descripcion: 'Roles del CRM y los permisos de cada uno.',
    permiso: Permisos.USUARIOS_ADMINISTRAR,
    icono: 'roles',
    ruta: '/admin/roles',
  },
  {
    titulo: 'Auditoría',
    descripcion: 'Quién consultó o modificó datos de un cliente, y cuándo.',
    permiso: Permisos.AUDITORIA_CONSULTAR,
    icono: 'auditoria',
    ruta: '/admin/auditoria',
  },
  {
    titulo: 'Criterios de segmentación',
    descripcion: 'Configura reglas por frecuencia, valor y categorías. Consulta cada cambio.',
    permiso: Permisos.SEGMENTACION_CONFIGURAR,
    icono: 'segmentos',
    ruta: '/segmentacion/criterios',
  },
  {
    titulo: 'Fidelización',
    descripcion: 'Saldo, nivel y canje de puntos.',
    permiso: Permisos.PUNTOS_CONSULTAR,
    icono: 'fidelizacion',
  },
  {
    titulo: 'Interacciones',
    descripcion: 'Atención y seguimiento de cada cliente.',
    permiso: Permisos.INTERACCIONES_CONSULTAR,
    icono: 'interacciones',
  },
];

@Component({
  selector: 'app-inicio',
  standalone: true,
  imports: [RouterLink, IconoComponent, ResumenKpisComponent],
  template: `
    <section class="bienvenida">
      <div>
        <p class="saludo">{{ saludo() }}</p>
        <h1>{{ auth.sesion()?.nombreCompleto }}</h1>
        <p class="subtitulo">Estos son los módulos disponibles para su rol.</p>
      </div>
    </section>

    @if (puedeVerReportes()) {
      <app-resumen-kpis />
    }

    @if (puedeVerEventos()) {
      <section class="resumen">
        <header>
          <h2>Eventos de Marketplace y Ventas</h2>
          <a routerLink="/eventos">Ver bitácora <app-icono nombre="flecha" [tamanio]="16" /></a>
        </header>
        @if (bitacora(); as datos) {
          <div class="indicadores">
            <article class="indicador">
              <span class="valor">{{ datos.total }}</span>
              <span class="nombre">Total de eventos</span>
            </article>
            <article class="indicador exito">
              <span class="valor">{{ datos.resumen.PROCESADO }}</span>
              <span class="nombre">Procesados</span>
            </article>
            <article class="indicador aviso">
              <span class="valor">{{ datos.resumen.DESCARTADO }}</span>
              <span class="nombre">Descartados por duplicado</span>
            </article>
            <article class="indicador error">
              <span class="valor">{{ datos.resumen.FALLIDO }}</span>
              <span class="nombre">Fallidos</span>
            </article>
            <article class="indicador aviso">
              <span class="valor">{{ datos.resumen.EN_ESPERA }}</span>
              <span class="nombre">En espera de revisión</span>
            </article>
          </div>
          <p class="periodo">Todo el historial</p>
        } @else if (errorResumen()) {
          <p class="sin-datos">No se pudo obtener el resumen de eventos.</p>
        } @else {
          <p class="sin-datos">Cargando resumen…</p>
        }
      </section>

      @if (notificacion(); as aviso) {
        <div class="notificacion" [class.error-notificacion]="aviso.tipo === 'error'" role="status" aria-live="polite">
          <span>{{ aviso.texto }}</span>
          <button type="button" class="secundario" aria-label="Cerrar notificación" (click)="notificacion.set(null)">×</button>
        </div>
      }
      <section class="resumen" aria-label="Notificaciones de eventos fallidos">
        <header>
          <h2>Eventos que requieren atención</h2>
          <button type="button" class="secundario" [disabled]="cargandoFallidos() || reprocesandoId() !== null" (click)="cargarFallidos()">Actualizar</button>
        </header>
        @if (errorFallidos()) {
          <p class="sin-datos" role="alert">No se pudieron consultar los eventos fallidos. Pulse Actualizar para reintentar.</p>
        } @else if (cargandoFallidos()) {
          <p class="sin-datos">Consultando eventos fallidos…</p>
        } @else {
          @for (evento of fallidos(); track evento.id) {
            <article class="evento-fallido" [attr.aria-label]="'Evento ' + evento.id">
              <div>
                <strong>{{ evento.tipoEvento === 'COMPRA_ANULADA' ? 'Anulación' : 'Compra' }} · {{ evento.idTransaccion ?? 'Evento ' + evento.id }}</strong>
                <p>{{ evento.causa ?? 'El evento no pudo procesarse.' }}</p>
                @if (evento.enRevision) { <small>En espera de revisión</small> }
              </div>
              <button type="button" [disabled]="reprocesandoId() !== null || evento.estado === 'EN_ESPERA'"
                      (click)="reprocesar(evento)">
                {{ reprocesandoId() === evento.id ? 'Enviando…' : evento.estado === 'EN_ESPERA' ? 'Reprocesado' : 'Reprocesar' }}
              </button>
            </article>
          } @empty {
            <p class="sin-datos">No hay eventos fallidos ni en espera de revisión.</p>
          }
          @if (fallidos().length > 0) {
            <a routerLink="/eventos" [queryParams]="{ estado: 'EN_ESPERA' }">Ver eventos en espera de revisión en la bitácora</a>
          }
        }
      </section>
    }

    <section>
      <h2 class="titulo-seccion">Módulos</h2>
      <div class="modulos">
        @for (modulo of disponibles(); track modulo.titulo) {
          <a class="modulo tarjeta" [routerLink]="modulo.ruta">
            <span class="icono"><app-icono [nombre]="modulo.icono" [tamanio]="22" /></span>
            <span class="texto">
              <strong>{{ modulo.titulo }}</strong>
              <span>{{ modulo.descripcion }}</span>
            </span>
            <app-icono class="ir" nombre="flecha" [tamanio]="18" />
          </a>
        }
      </div>
    </section>

    @if (proximos().length > 0) {
      <section>
        <h2 class="titulo-seccion">Próximos sprints</h2>
        <div class="modulos">
          @for (modulo of proximos(); track modulo.titulo) {
            <div class="modulo tarjeta proximo">
              <span class="icono"><app-icono [nombre]="modulo.icono" [tamanio]="22" /></span>
              <span class="texto">
                <strong>{{ modulo.titulo }}</strong>
                <span>{{ modulo.descripcion }}</span>
              </span>
              <span class="etiqueta">Próximamente</span>
            </div>
          }
        </div>
      </section>
    }
  `,
  styles: `
    .bienvenida { margin-bottom: 1.75rem; }
    .saludo { margin: 0; color: var(--color-primario); font-weight: 600; font-size: 0.9rem; }
    .subtitulo { margin-bottom: 0; }

    .resumen {
      margin-bottom: 2rem; padding: 1.25rem 1.5rem; border-radius: var(--radio);
      background: var(--color-superficie); border: 1px solid var(--color-borde); box-shadow: var(--sombra-1);
    }
    .resumen header { display: flex; align-items: center; justify-content: space-between; gap: 1rem; margin-bottom: 1rem; }
    .resumen h2 { margin: 0; }
    .resumen header a { display: inline-flex; align-items: center; gap: 0.3rem; font-size: 0.88rem; }
    .indicadores { display: grid; grid-template-columns: repeat(auto-fit, minmax(140px, 1fr)); gap: 0.85rem; }
    @media (max-width: 520px) { .indicadores { grid-template-columns: repeat(2, 1fr); } .valor { font-size: 1.45rem; } }
    .indicador {
      display: flex; flex-direction: column; gap: 0.15rem; padding: 0.9rem 1rem; border-radius: 8px;
      background: var(--color-superficie-suave); border: 1px solid var(--color-borde);
      border-left: 4px solid var(--color-primario);
    }
    .indicador.exito { border-left-color: var(--color-exito); }
    .indicador.aviso { border-left-color: var(--color-aviso); }
    .indicador.error { border-left-color: var(--color-error); }
    .valor { font-size: 1.75rem; font-weight: 700; letter-spacing: -0.02em; }
    .nombre { color: var(--color-texto-suave); font-size: 0.85rem; }
    .periodo, .sin-datos { margin: 0.75rem 0 0; color: var(--color-texto-suave); font-size: 0.82rem; }
    .notificacion { display: flex; justify-content: space-between; align-items: center; gap: 1rem; padding: 1rem; margin-bottom: 1rem; border: 1px solid var(--color-primario); border-radius: var(--radio); background: var(--color-primario-claro); }
    .error-notificacion { color: var(--color-error); border-color: var(--color-error); background: var(--color-error-claro); }
    .evento-fallido { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 0.75rem; padding: 1rem 0; border-top: 1px solid var(--color-borde); }
    .evento-fallido > div { flex: 1 1 220px; min-width: 0; overflow-wrap: anywhere; }
    .evento-fallido p { margin: 0.3rem 0; color: var(--color-texto-suave); }
    .evento-fallido small { color: var(--color-aviso); }

    .titulo-seccion { margin: 0 0 0.85rem; }
    section + section { margin-top: 2rem; }
    .modulos { display: grid; grid-template-columns: repeat(auto-fill, minmax(280px, 1fr)); gap: 0.9rem; }
    .modulo {
      display: flex; align-items: flex-start; gap: 0.9rem; padding: 1.1rem 1.2rem; color: var(--color-texto);
      transition: border-color 0.15s ease, box-shadow 0.15s ease, transform 0.15s ease;
    }
    a.modulo:hover { text-decoration: none; border-color: #b9c6ef; box-shadow: var(--sombra-2); transform: translateY(-1px); }
    .icono {
      display: grid; place-items: center; width: 42px; height: 42px; border-radius: 10px; flex-shrink: 0;
      background: var(--color-primario-claro); color: var(--color-primario);
    }
    .texto { display: flex; flex-direction: column; gap: 0.2rem; flex: 1; }
    .texto strong { font-size: 0.98rem; }
    .texto span { color: var(--color-texto-suave); font-size: 0.86rem; font-weight: 400; line-height: 1.4; }
    .ir { color: var(--color-borde-fuerte); margin-top: 0.6rem; }
    a.modulo:hover .ir { color: var(--color-primario); }
    .proximo { opacity: 0.75; }
    .proximo .icono { background: #eef1f7; color: var(--color-texto-suave); }
  `,
})
export class InicioComponent implements OnInit {
  readonly auth = inject(AuthService);
  private readonly ingesta = inject(IngestaService);

  readonly bitacora = signal<Bitacora | null>(null);
  readonly errorResumen = signal(false);
  readonly fallidos = signal<EventoRecibido[]>([]);
  readonly cargandoFallidos = signal(false);
  readonly errorFallidos = signal(false);
  readonly reprocesandoId = signal<number | null>(null);
  readonly notificacion = signal<{ tipo: 'exito' | 'aviso' | 'error'; texto: string } | null>(null);

  private readonly permisos = computed(() => this.auth.sesion()?.permisos ?? []);
  readonly puedeVerEventos = computed(() => this.permisos().includes(Permisos.EVENTOS_REPROCESAR));
  readonly puedeVerReportes = computed(() => this.permisos().includes(Permisos.REPORTES_CONSULTAR));
  readonly disponibles = computed(() => MODULOS.filter((m) => m.ruta && this.permisos().includes(m.permiso) &&
    (m.permiso !== Permisos.SEGMENTACION_CONFIGURAR || this.auth.sesion()?.rol === 'ADMINISTRADOR_CRM')));
  readonly proximos = computed(() => MODULOS.filter((m) => !m.ruta && this.permisos().includes(m.permiso)));

  readonly saludo = computed(() => {
    const hora = new Date().getHours();
    return hora < 12 ? 'Buenos días' : hora < 19 ? 'Buenas tardes' : 'Buenas noches';
  });

  ngOnInit(): void {
    if (!this.puedeVerEventos()) {
      return;
    }
    this.cargarResumen();
    this.cargarFallidos();
  }

  private cargarResumen(): void {
    this.errorResumen.set(false);
    this.ingesta.buscar({ desde: '', hasta: '', estado: '', transaccion: '' }, 0, 1).subscribe({
      next: (datos) => this.bitacora.set(datos),
      error: () => this.errorResumen.set(true),
    });
  }

  cargarFallidos(): void {
    this.cargandoFallidos.set(true);
    this.errorFallidos.set(false);
    forkJoin({
      fallidos: this.ingesta.buscar({ desde: '', hasta: '', estado: 'FALLIDO', transaccion: '' }, 0, 5),
      espera: this.ingesta.buscar({ desde: '', hasta: '', estado: 'EN_ESPERA', transaccion: '' }, 0, 5),
    }).subscribe({
      next: (datos) => {
        this.fallidos.set([...datos.fallidos.eventos, ...datos.espera.eventos].slice(0, 5));
        this.cargandoFallidos.set(false);
      },
      error: () => {
        this.errorFallidos.set(true);
        this.cargandoFallidos.set(false);
      },
    });
  }

  reprocesar(evento: EventoRecibido): void {
    if (this.reprocesandoId() !== null || evento.estado === 'EN_ESPERA') return;
    this.reprocesandoId.set(evento.id);
    this.notificacion.set(null);
    this.ingesta.enviarARevision(evento.id).subscribe({
      next: () => {
        this.reprocesandoId.set(null);
        this.fallidos.update((eventos) => eventos.map((actual) => actual.id === evento.id
          ? { ...actual, estado: 'EN_ESPERA', reprocesado: true, enRevision: true }
          : actual));
        this.notificacion.set({ tipo: 'exito', texto: 'Evento enviado a revisión.' });
        this.cargarResumen();
      },
      error: (error: HttpErrorResponse) => {
        this.reprocesandoId.set(null);
        this.notificacion.set({ tipo: 'error', texto: error.error?.mensaje ?? 'No se pudo enviar el evento a revisión. Intente nuevamente.' });
      },
    });
  }
}
