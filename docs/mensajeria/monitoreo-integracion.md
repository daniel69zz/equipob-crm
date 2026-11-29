# Monitoreo de la integración con Marketplace y Ventas (SCRUM-713)

Panel para que el Administrador de CRM vea cuántos eventos se recibieron, publicaron y fallaron en la integración
asíncrona por Pub/Sub, y detecte a tiempo si dejó de funcionar. Cubre los dos flujos del Sprint 4:

| Flujo | Sentido | Bitácora | Servicio |
|---|---|---|---|
| RIO-CRM-07 calificación post-compra ([contrato](../contratos-eventos/RIO-CRM-07-calificacion-compra.md)) | Marketplace y Ventas → CRM | `interacciones.evento_calificacion` (una fila por entrega) | servicio-interacciones |
| RIO-CRM-08 cliente en riesgo de abandono ([contrato](../contratos-eventos/RIO-CRM-08-cliente-riesgo-abandono.md)) | CRM → Marketplace y Ventas | `comportamiento.salida_riesgo_abandono` (bandeja de salida) | servicio-comportamiento |

Pantalla: **Integración › Monitoreo de la integración** (`/eventos/monitoreo`), con el permiso `EVENTOS_REPROCESAR`,
el mismo de la bitácora de eventos de venta. Diagramas en [monitoreo-integracion-diagramas.md](monitoreo-integracion-diagramas.md).

## Criterios de aceptación

1. **Conteos del día por tipo de evento.** El día se toma en la zona del CRM (`America/La_Paz`, configurable con
   `MONITOREO_ZONA`). Sin día, el de hoy.
2. **Advertencia tras 24 horas sin RIO-CRM-07.** Si la última calificación recibida tiene más de 24 horas, o nunca
   llegó una, el panel muestra una advertencia con la fecha de la última recepción.
3. **Motivo y reproceso.** Cada evento fallido muestra el motivo del error; "Ver detalle" agrega el identificador y
   el mensaje completo, y "Reprocesar" lo vuelve a procesar.

## Qué cuenta cada número

### RIO-CRM-07 (entregas recibidas en el día)

| Número | Regla |
|---|---|
| Recibidos | Todas las entregas, incluidas las repetidas del broker |
| Procesados | Estado `PROCESADO`: la calificación quedó guardada |
| Duplicados | Estado `DESCARTADO`: `idEvento` ya procesado o compra ya calificada |
| Fallidos | `FALLIDO` por un error transitorio que el broker todavía reintenta |
| Mensajes muertos | `FALLIDO` en mensajes muertos (SCRUM-712): inválido o con los 5 intentos agotados, sin reprocesar |

Una entrega fallida queda **resuelta** cuando llega otra entrega del mismo `idEvento` o el administrador la
reprocesa. Las resueltas dejan de contar como fallidas o muertas y salen de la tabla.

### RIO-CRM-08 (avisos creados en el día)

| Número | Regla |
|---|---|
| Generados | Avisos que el cálculo de riesgo dejó en la bandeja de salida |
| Publicados | Estado `PUBLICADO`: Pub/Sub confirmó el mensaje |
| Pendientes | Estado `PENDIENTE`: aún no se intentó publicar |
| Fallidos | Estado `ERROR`: el publicador lo reintenta con espera creciente |
| Mensajes muertos | Estado `MUERTO`: agotó los 5 intentos (`RIESGO_SALIDA_MAX_INTENTOS`, SCRUM-712) |

## Reproceso

| Flujo | Qué hace | Por qué no duplica |
|---|---|---|
| RIO-CRM-07 | Crea una entrega nueva con el mensaje original, enlazada a la fallida (`reproceso_de`) y con el usuario que lo pidió (`reprocesado_por`), y la procesa en el momento. Responde la entrega nueva con su resultado | La idempotencia de la ingesta: si el `idEvento` ya se procesó o la compra ya tiene calificación, queda `DESCARTADO` |
| RIO-CRM-08 | Devuelve el aviso con error o muerto a la cola, con el próximo intento ahora, y guarda quién lo pidió (`reprocesado_por`, `reprocesado_en`); el publicador lo envía en su siguiente ciclo y anota `resultado_reproceso` | Se publica con el mismo `idEvento`, que el destino usa para descartar repetidos |

Solo se reprocesa una entrega RIO-CRM-07 fallida y sin resolver, o un aviso RIO-CRM-08 con error o muerto; si no,
responde `409`. Si el reproceso vuelve a fallar, queda otra vez en mensajes muertos.

## API

Todas exigen `EVENTOS_REPROCESAR` en el Gateway y en el servicio. `dia` es opcional (`AAAA-MM-DD`).

| Método y ruta | Respuesta |
|---|---|
| `GET /api/interacciones/eventos/calificaciones/resumen?dia=` | `conteos` (recibidos, procesados, descartados, enCurso, fallidos, mensajesMuertos), `ultimoRecibido`, `sinEventosRecientes`, `horasSinEventos` |
| `GET /api/interacciones/eventos/calificaciones/fallidos?dia=&limite=` | Entregas fallidas sin resolver, con `situacion` (`REINTENTANDO` o `MENSAJE_MUERTO`) y `causa` |
| `GET /api/interacciones/eventos/calificaciones/{id}` | La entrega y su `contenido` original |
| `POST /api/interacciones/eventos/calificaciones/{id}/reprocesar` | `200` con la entrega nueva; `404` o `409` |
| `GET /api/comportamiento/eventos/salidas-riesgo/resumen?dia=` | `conteos` (generados, publicados, pendientes, fallidos, mensajesMuertos), `ultimoPublicado`, `maxIntentos` |
| `GET /api/comportamiento/eventos/salidas-riesgo/fallidos?dia=&limite=` | Avisos con error, con `situacion`, `intentos` y `ultimoError` |
| `GET /api/comportamiento/eventos/salidas-riesgo/{secuencia}` | El aviso y su `contenido` |
| `POST /api/comportamiento/eventos/salidas-riesgo/{secuencia}/reprocesar` | `202` con el aviso; `404` o `409` |

Ejemplo de resumen RIO-CRM-07:

```json
{
  "dia": "2026-11-28",
  "conteos": { "recibidos": 5, "procesados": 2, "descartados": 1, "enCurso": 0, "fallidos": 1, "mensajesMuertos": 1 },
  "ultimoRecibido": "2026-11-28T16:00:00Z",
  "sinEventosRecientes": false,
  "horasSinEventos": 24
}
```

## Mensajes muertos (SCRUM-712)

Los mensajes muertos son los de la cola de [reintentos y mensajes muertos](reintentos-mensajes-muertos.md):

- **RIO-CRM-07:** entregas con `muerto_en`, por inválidas o por agotar los 5 intentos. Una entrega fallida deja de
  contar cuando llega otra del mismo `idEvento` (el reintento del broker) o el administrador la reprocesa.
- **RIO-CRM-08:** avisos en estado `MUERTO`.

## Pruebas

- `MonitoreoCalificacionesIntegracionTest` (servicio-interacciones) y `MonitoreoSalidaRiesgoIntegracionTest`
  (servicio-comportamiento), con PostgreSQL real y eventos de prueba: conteos por estado y por día, advertencia de
  24 horas, detalle, reproceso sin duplicar, `409` y permisos.
- `AccesoPorRolTest` (api-gateway): solo el Administrador, con `EVENTOS_REPROCESAR`, entra al monitoreo; el Agente y
  el Gerente reciben `403`.
