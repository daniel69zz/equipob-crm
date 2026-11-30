# Reintentos y cola de mensajes muertos de RIO-CRM-07 y RIO-CRM-08 (SCRUM-712)

Un evento de la integración con Marketplace y Ventas que falla se reintenta con espera creciente hasta 5 intentos;
si sigue fallando pasa a la cola de mensajes muertos con el motivo del error, para no perder calificaciones ni avisos
de riesgo. El administrador lo ve en el [panel de monitoreo](monitoreo-integracion.md) (SCRUM-713) y lo reprocesa sin
duplicar datos. Diagramas en [reintentos-mensajes-muertos-diagramas.md](reintentos-mensajes-muertos-diagramas.md).

## Criterios de aceptación

| # | Criterio | RIO-CRM-07 (CRM recibe) | RIO-CRM-08 (CRM publica) |
|---|---|---|---|
| 1 | Espera creciente, máximo 5 intentos | RabbitMQ: 2, 4, 8 y 16 s entre intentos. Pub/Sub: política de la suscripción de 2 a 60 s | Publicador: 5, 10, 20 y 40 s entre intentos |
| 2 | Agotados, a mensajes muertos con el motivo | La quinta entrega fallida queda con `muerto_en` y la causa `Agotó los 5 intentos; último error: …`, y el mensaje pasa al respaldo con el motivo | El quinto fallo deja el aviso en estado `MUERTO` con el motivo en `ultimo_error`; el publicador ya no lo intenta |
| 3 | Reprocesar sin duplicar | Entrega nueva del mensaje original; la idempotencia de la ingesta descarta lo ya procesado | Vuelve a la cola con el mismo `idEvento`, que el destino usa para descartar repetidos |
| 4 | Quién lo reprocesó y el resultado | La entrega nueva guarda `reprocesado_por` y su estado y causa son el resultado | `reprocesado_por`, `reprocesado_en` y `resultado_reproceso` (`PUBLICADO`, `ERROR` o `MUERTO`) |

Un evento inválido de RIO-CRM-07 (JSON ilegible, regla del contrato, cliente o compra inexistente) no se reintenta:
pasa a mensajes muertos en el primer intento, porque reintentarlo daría el mismo error.

## RIO-CRM-07: cómo se cuentan los intentos

Cada entrega del broker es una fila de `interacciones.evento_calificacion`. La ingesta cuenta como intentos las
entregas fallidas del mismo `idEvento` desde el último reproceso o paso a mensajes muertos; así la regla es la misma
en RabbitMQ y en Pub/Sub y no depende del contador de cada broker.

| Intento | Qué pasa |
|---|---|
| 1 a 4 con error transitorio (Perfil, Comportamiento o la base no responden) | `FALLIDO`, se propaga el error y el broker reintenta tras la espera |
| 5 con error transitorio | `FALLIDO` con `muerto_en`, y `AmqpRejectAndDontRequeueException`: el broker ya no lo reintenta |
| Cualquiera con evento inválido | `FALLIDO` con `muerto_en` de inmediato |
| Reproceso del administrador | No tiene reintentos del broker: si falla, va directo a mensajes muertos con `Reproceso sin éxito; último error: …` |

### Cola de mensajes muertos por broker (SCRUM-724)

| Broker | Reintentos | Cola de mensajes muertos | Motivo |
|---|---|---|---|
| RabbitMQ | `spring.rabbitmq.listener.simple.retry`: 5 intentos, 2 s, multiplicador 2, máximo 30 s. `ConfiguracionRabbit.politicaReintentos` no reintenta un `AmqpRejectAndDontRequeueException` | Cola `crm.interacciones.calificaciones.respaldo` (exchange `crm.interacciones.respaldo`) | Cabecera `x-exception-message` (`RepublishMessageRecoverer`) |
| Pub/Sub | Política de la suscripción `crm.interacciones.calificaciones`: espera de 2 a 60 s; tópico de mensajes muertos con 5 entregas como máximo | Tópico y suscripción `crm.interacciones.calificaciones.respaldo` | Atributo `causa` |

En Pub/Sub la ingesta pasa el mensaje al respaldo en la quinta entrega; la política de mensajes muertos de la
suscripción lo cubre si el servicio se cae antes de hacerlo. El máximo se cambia con `MENSAJERIA_MAX_INTENTOS`.

## RIO-CRM-08: bandeja de salida

`comportamiento.salida_riesgo_abandono` es la bandeja de salida transaccional (SCRUM-654). Su estado `MUERTO` es la
cola de mensajes muertos del publicador: el aviso guarda el motivo en `ultimo_error` y la hora en `muerto_en`, el
publicador no lo vuelve a intentar y deja de retener los avisos siguientes del mismo cliente (el consumidor los
ordena por `secuencia`). El máximo se cambia con `RIESGO_SALIDA_MAX_INTENTOS`.

## Reproceso (SCRUM-726)

Desde el panel de monitoreo, con `EVENTOS_REPROCESAR`:

- `POST /api/interacciones/eventos/calificaciones/{id}/reprocesar`: responde la entrega nueva con su resultado.
- `POST /api/comportamiento/eventos/salidas-riesgo/{secuencia}/reprocesar`: `202`; el publicador lo envía en su
  siguiente ciclo y anota `resultado_reproceso`. Si vuelve a fallar, regresa a `MUERTO`.

## Probar con el simulador de eventos (SCRUM-727)

Con el CRM levantado y servicio-perfil detenido, cada calificación agota sus 5 intentos:

```bash
python3 herramientas/simulador-eventos/publicar.py herramientas/simulador-eventos/eventos/calificacion-ana-satisfecha.json
```

Se ven las 5 entregas en el panel (la última como mensaje muerto) y el mensaje en la cola de respaldo. Con Perfil de
nuevo arriba, "Reprocesar" la guarda una sola vez. `calificacion-puntaje-invalido.json` pasa a mensajes muertos sin
reintentos.

Pruebas automatizadas:

- `ReintentosCalificacionesIntegracionTest`: cuatro fallos reintentables y el quinto a mensajes muertos, recuperación
  antes del quinto, intentos por evento, inválido sin reintentos, reproceso que procesa una vez, que falla y que
  reinicia los intentos.
- `PubSubCalificacionesIntegracionTest`: con el emulador de Pub/Sub, 5 entregas y el mensaje en el tópico de respaldo
  con el motivo.
- `ConfiguracionRabbitTest`: 5 intentos para un error transitorio y uno para un rechazo.
- `SalidaRiesgoIntegracionTest`: esperas de 5, 10, 20 y 40 s, aviso muerto que ya no se intenta ni retiene al
  siguiente del cliente, reproceso publicado con el mismo `idEvento` y reproceso fallido de vuelta a `MUERTO`.
