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
| Fallidos | `FALLIDO` por un error transitorio (Perfil, Comportamiento o la base no respondieron) que el broker reintenta, y que todavía no se resolvió |
| Mensajes muertos | `FALLIDO` por un evento inválido, que se rechazó sin reintentos y pasó al respaldo (SCRUM-648), y que todavía no se resolvió |

Una entrega fallida queda **resuelta** cuando otra entrega del mismo `idEvento` se procesó o se descartó, o cuando el
administrador la reprocesó. Las resueltas dejan de contar como fallidas o muertas y salen de la tabla.

### RIO-CRM-08 (avisos creados en el día)

| Número | Regla |
|---|---|
| Generados | Avisos que el cálculo de riesgo dejó en la bandeja de salida |
| Publicados | Estado `PUBLICADO`: Pub/Sub confirmó el mensaje |
| Pendientes | Estado `PENDIENTE`: aún no se intentó publicar |
| Fallidos | Estado `ERROR` con menos de 5 intentos: el publicador lo reintenta con espera creciente |
| Mensajes muertos | Estado `ERROR` con 5 intentos o más (`MONITOREO_MAX_INTENTOS`), el máximo de SCRUM-712 |

## Reproceso

| Flujo | Qué hace | Por qué no duplica |
|---|---|---|
| RIO-CRM-07 | Crea una entrega nueva con el mensaje original, enlazada a la fallida (`reproceso_de`) y con el usuario que lo pidió (`reprocesado_por`), y la procesa en el momento. Responde la entrega nueva con su resultado | La idempotencia de la ingesta: si el `idEvento` ya se procesó o la compra ya tiene calificación, queda `DESCARTADO` |
| RIO-CRM-08 | Adelanta el próximo intento a ahora y guarda quién lo pidió (`reprocesado_por`, `reprocesado_en`); el publicador lo envía en su siguiente ciclo | Se publica con el mismo `idEvento`, que el destino usa para descartar repetidos |

Solo se reprocesa una entrega RIO-CRM-07 fallida y sin resolver, o un aviso RIO-CRM-08 con error; si no, responde
`409`. Si el reproceso de una calificación vuelve a fallar, la entrega nueva pasa a ser la pendiente.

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

## Pendiente de SCRUM-712

SCRUM-712 (reintentos con espera creciente hasta 5 intentos y cola de mensajes muertos para RIO-CRM-07 y RIO-CRM-08)
todavía no está en `main`. Mientras tanto el panel usa lo que ya existe:

- **RIO-CRM-07:** solo cuenta como mensaje muerto el evento inválido rechazado al respaldo. Un error transitorio que
  agota los 3 reintentos de RabbitMQ también pasa al respaldo, pero la bitácora no lo distingue y sigue como fallido.
- **RIO-CRM-08:** el publicador no aparta los avisos que llegan a 5 intentos; los sigue reintentando como máximo
  cada hora. El panel los cuenta como mensajes muertos desde el quinto intento.

Cuando SCRUM-712 registre los mensajes muertos en la bitácora, basta con cambiar la regla de `mensajesMuertos` en
`MonitoreoCalificaciones` y `MonitoreoSalidaRiesgo`; la API y el panel no cambian.

## Pruebas

- `MonitoreoCalificacionesIntegracionTest` (servicio-interacciones) y `MonitoreoSalidaRiesgoIntegracionTest`
  (servicio-comportamiento), con PostgreSQL real y eventos de prueba: conteos por estado y por día, advertencia de
  24 horas, detalle, reproceso sin duplicar, `409` y permisos.
- `AccesoPorRolTest` (api-gateway): solo el Administrador, con `EVENTOS_REPROCESAR`, entra al monitoreo; el Agente y
  el Gerente reciben `403`.
