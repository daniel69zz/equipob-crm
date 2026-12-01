# Calificaciones post-compra RIO-CRM-07 (SCRUM-643)

El Agente de Atención al Cliente necesita que el CRM reciba por Pub/Sub la calificación que el cliente deja en
Marketplace y Ventas después de su compra, para medir la satisfacción y atender a tiempo a los clientes
insatisfechos. Es la **integración asíncrona** adicional del Sprint 4 (EPIC-09).

Subtareas: contrato (SCRUM-644), base de datos (SCRUM-645), suscriptor (SCRUM-646), reclamo automático
(SCRUM-647), fallidos (SCRUM-648), ficha del cliente (SCRUM-649), pruebas (SCRUM-650) y diagramas
([calificaciones-compra-diagramas.md](calificaciones-compra-diagramas.md), SCRUM-651).

## Contrato (SCRUM-644)

[RIO-CRM-07](../contratos-eventos/RIO-CRM-07-calificacion-compra.md): Marketplace y Ventas publica en el tópico
`ventas.eventos` con la ruta `compra.calificada`; el CRM lo recibe en la suscripción
`crm.interacciones.calificaciones`. Cada evento trae la compra, el cliente, el puntaje de 1 a 5, un comentario
opcional y la fecha.

servicio-interacciones recibe el evento por **Google Cloud Pub/Sub** con el perfil `pubsub`
o por **RabbitMQ** sin él, con las mismas piezas de mensajería que los demás servicios
([docs/mensajeria/pubsub.md](../mensajeria/pubsub.md)).

Docker Compose activa además `pubsub-curso`: recibe desde el proyecto real, tópico `ucb-sis323-sub-b` por defecto,
ruta `cliente.calificacion.registrada` de SCRUM-643 y la suscripción propia indicada en
`CALIFICACIONES_PUBSUB_SUSCRIPCION`. El respaldo se publica en `CALIFICACIONES_PUBSUB_RESPALDO`.
No se crea ni consume la suscripción del docente. El perfil `pubsub` solo, usado por las pruebas locales,
conserva `ventas.eventos` y `compra.calificada`; los destinos del curso son configurables para acordarlos con
Ventas. Ver [configuración y validación real](../mensajeria/validacion-sprint4-pubsub-real.md).

## Qué hace el CRM (criterios de aceptación)

| Criterio | Comportamiento |
|---|---|
| 1. Evento válido | Guarda la calificación vinculada al cliente del CRM y a la compra; la bitácora queda `PROCESADO` |
| 2. Reentrega | Si el `idEvento` ya se procesó, o la compra ya tiene calificación, no se duplica: la entrega queda `DESCARTADO` con la causa |
| 3. Calificación de 1 o 2 | Además crea una interacción `RECLAMO` `ABIERTA` del cliente, con la compra de referencia, registrada por `sistema.calificaciones` y auditada como cualquier interacción. Queda pendiente para que un agente la atienda |
| 4. Evento inválido, cliente o compra inexistente | Queda `FALLIDO` con la causa y el mensaje pasa al respaldo `crm.interacciones.calificaciones.respaldo` |
| 5. Ficha del cliente | **Interacciones** del cliente muestra arriba su última calificación: estrellas, comentario, compra, fecha y el reclamo que generó |

Decisiones:

- **Una calificación por compra.** La clave única de `id_compra_origen` lo garantiza aunque lleguen dos eventos
  distintos al mismo tiempo; el segundo queda `DESCARTADO`.
- **El cliente se resuelve por su id en Marketplace y Ventas** con la misma búsqueda que usa
  servicio-comportamiento al vincular una compra (`GET /api/perfil/clientes?idClienteOrigen=`), y la compra se
  comprueba en servicio-comportamiento entre las del cliente.
- **El reclamo se crea en la misma transacción que la calificación**: o quedan los dos o ninguno.

## Fallidos y reintentos (SCRUM-648)

| Situación | Bitácora | Broker |
|---|---|---|
| Evento inválido, cliente o compra inexistente | `FALLIDO` con la regla incumplida | Se rechaza (`AmqpRejectAndDontRequeueException`): pasa al respaldo **sin reintentos**, porque repetirlo no lo arregla |
| Perfil, Comportamiento o la base no responden | `FALLIDO` en esa entrega, con «Error transitorio; se reintentará» | RabbitMQ lo reintenta 3 veces (2 s, 4 s); Pub/Sub, hasta `PUBSUB_MAX_INTENTOS` entregas (2 s a 60 s). Agotados los reintentos, pasa al respaldo |

Cada entrega deja su propia fila en la bitácora con el mensaje original, así que se puede seguir lo que pasó con
un evento aunque haya fallado varias veces. El reproceso de los mensajes del respaldo es SCRUM-712.

## Modelo (SCRUM-645)

Migración `V8__calificaciones_compra.sql` de servicio-interacciones.

| Tabla | Contenido |
|---|---|
| `interacciones.evento_calificacion` | Bitácora: mensaje original, `idEvento`, compra, estado (`RECIBIDO`, `PROCESADO`, `FALLIDO`, `DESCARTADO`), causa y fechas |
| `interacciones.calificacion_compra` | Una fila por compra calificada: cliente, puntaje de 1 a 5, comentario, fecha, la entrega de la bitácora que la creó y el reclamo automático si hubo |

## API (SCRUM-649)

```
GET /api/interacciones/clientes/{clienteId}/calificaciones?limite=5
```

Devuelve las calificaciones del cliente, de la más reciente a la más antigua (`limite` de 1 a 50). Exige
`INTERACCIONES_CONSULTAR`, como el historial de interacciones: el Gateway lo pide con la regla de
`GET /api/interacciones/**` y el servicio lo vuelve a comprobar.

```json
[
  { "idCompra": "MP-88120", "puntaje": 2, "comentario": "Llegó tarde y con la caja dañada",
    "calificadaEn": "2026-11-30T22:04:12Z", "reclamoId": 31 }
]
```

## KPI de satisfacción (K6)

El cálculo diario de KPIs (SCRUM-634, [docs/segmentacion/kpis.md](../segmentacion/kpis.md)) ya usa estas
calificaciones: K6 = calificaciones de 4 y 5 de la ventana / total de calificaciones de la ventana. La consulta
interna `GET /api/interacciones/reportes/kpis` devuelve `satisfechas` y `calificaciones`.

## Probarlo con el simulador

```bash
python3 herramientas/simulador-eventos/publicar.py \
  herramientas/simulador-eventos/eventos/calificacion-carlos-insatisfecho.json --pubsub
```

| Evento de ejemplo | Resultado |
|---|---|
| `calificacion-ana-satisfecha.json` | 5 estrellas: `PROCESADO`, sin reclamo |
| `calificacion-carlos-insatisfecho.json` | 2 estrellas: `PROCESADO` y reclamo abierto |
| `calificacion-puntaje-invalido.json` | `FALLIDO`: «El puntaje debe estar entre 1 y 5 (llegó 7)» |
| `calificacion-compra-inexistente.json` | `FALLIDO`: la compra no es del cliente |

## Pruebas (SCRUM-650)

| Prueba | Qué cubre |
|---|---|
| `CalificacionesCompraIntegracionTest` | Con PostgreSQL real, los 5 criterios: calificación guardada, reentrega y segunda calificación descartadas, reclamo automático auditado (y sin reclamo con 3), puntaje inválido, JSON ilegible, cliente y compra inexistentes, Perfil caído (reintento), ficha ordenada con límite y 403 sin permiso |
| `PubSubCalificacionesIntegracionTest` | Con el emulador oficial de Pub/Sub: la suscripción filtrada solo recibe `compra.calificada`, y un evento inválido termina en el tópico de respaldo |
| `KpisInteraccionesIntegracionTest` | Conteo de calificaciones satisfechas de la ventana para el K6 |
| `CalculoKpisTest`, `KpisIntegracionTest` (segmentación) | K6 como porcentaje de calificaciones de 4 y 5, y sin datos cuando no hay calificaciones |
