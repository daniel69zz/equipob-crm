# RIO-CRM-07 · Calificación post-compra

Evento que el módulo **Marketplace y Ventas** del ERP publica cuando el cliente **califica una compra** después
de recibirla (de 1 a 5 estrellas, con un comentario opcional). El CRM lo usa para medir la satisfacción (KPI K6,
CSAT) y para atender a tiempo a los clientes insatisfechos: una calificación de 1 o 2 crea un reclamo pendiente
de seguimiento (SCRUM-643).

| | |
|---|---|
| **Emisor** | Módulo Marketplace y Ventas del ERP |
| **Receptor** | `servicio-interacciones` |
| **Transporte** | Google Cloud Pub/Sub (o RabbitMQ), mensaje JSON en UTF-8 |
| **Tópico / exchange** | `ventas.eventos` (tipo `topic`, durable), el mismo de RIO-CRM-02 y RIO-CRM-05 |
| **Ruta** | `compra.calificada` (atributo `ruta` en Pub/Sub, routing key en RabbitMQ) |
| **Suscripción / cola del CRM** | `crm.interacciones.calificaciones` (durable) |
| **Respaldo** | `crm.interacciones.calificaciones.respaldo` |

La tabla anterior describe los valores locales y RabbitMQ. En Docker, el perfil `pubsub-curso` recibe por Google
Cloud real: tópico `CALIFICACIONES_PUBSUB_TOPICO` (`ucb-sis323-sub-b`), ruta `CALIFICACIONES_PUBSUB_RUTA`
(`cliente.calificacion.registrada`, según SCRUM-643), suscripción propia `CALIFICACIONES_PUBSUB_SUSCRIPCION`
y tópico de respaldo `CALIFICACIONES_PUBSUB_RESPALDO`. Ventas debe publicar con esa misma ruta; la etiqueta
de transporte no cambia el JSON. El consumidor nunca usa la suscripción del docente. Ver
[validación del Sprint 4](../mensajeria/validacion-sprint4-pubsub-real.md).

## Campos

| Campo | Tipo | Obligatorio | Descripción |
|---|---|:---:|---|
| `idEvento` | texto (UUID, máx. 64) | ✅ | Identificador único del mensaje, asignado por el emisor |
| `tipoEvento` | texto | ✅ | Siempre `COMPRA_CALIFICADA` |
| `fechaEmision` | fecha y hora ISO-8601 con zona | ✅ | Momento en que se publicó el evento |
| `calificacion.idCompra` | texto (máx. 64) | ✅ | Compra calificada (el `compra.idCompra` de RIO-CRM-02). Una compra se califica **una sola vez** |
| `calificacion.idCliente` | texto (máx. 64) | ✅ | Identificador del cliente en Marketplace y Ventas. Debe ser el de la compra |
| `calificacion.puntaje` | entero de 1 a 5 | ✅ | Estrellas que dio el cliente |
| `calificacion.comentario` | texto (máx. 500) | | Comentario del cliente; puede faltar o venir vacío |
| `calificacion.fecha` | fecha y hora ISO-8601 con zona | ✅ | Momento en que el cliente calificó |

Los campos desconocidos se ignoran: el emisor puede agregar campos sin romper al CRM.

## Reglas de validación

Un evento que no las cumple queda `FALLIDO` con la causa y pasa al respaldo, sin reintentos, porque repetirlo
no lo arregla:

| Regla | Ejemplo de causa |
|---|---|
| JSON legible con todos los campos obligatorios | `Falta calificacion.idCompra` |
| `idEvento` con formato UUID; textos dentro de su largo máximo | `idEvento debe ser un UUID` |
| `tipoEvento` es `COMPRA_CALIFICADA` | `tipoEvento debe ser COMPRA_CALIFICADA` |
| `puntaje` entre 1 y 5 | `El puntaje debe estar entre 1 y 5 (llegó 7)` |
| El cliente está registrado en el CRM | `El cliente CLI-9999 no está registrado en el CRM` |
| La compra es de ese cliente | `La compra V-100234 no está registrada para el cliente CLI-5521` |

## Ejemplo

```json
{
  "idEvento": "6b1f2c3d-4e5f-4a6b-8c7d-9e0f1a2b3c4d",
  "tipoEvento": "COMPRA_CALIFICADA",
  "fechaEmision": "2026-11-30T18:05:00-04:00",
  "calificacion": {
    "idCompra": "V-100234",
    "idCliente": "CLI-5521",
    "puntaje": 2,
    "comentario": "Llegó tarde y con la caja dañada",
    "fecha": "2026-11-30T18:04:12-04:00"
  }
}
```

Más ejemplos en `herramientas/simulador-eventos/eventos/` (archivos `calificacion-*.json`).

## Qué hace el CRM al recibirlo

| Situación | Resultado en la bitácora (`interacciones.evento_calificacion`) |
|---|---|
| Evento correcto | `PROCESADO`: la calificación queda vinculada al cliente y a la compra. Si el puntaje es 1 o 2, además se crea una interacción `RECLAMO` `ABIERTA` del cliente con la compra de referencia |
| El `idEvento` ya fue procesado, o la compra ya tiene calificación | `DESCARTADO`: no tiene efectos; queda la causa |
| JSON ilegible, regla incumplida, cliente o compra inexistente | `FALLIDO`: queda la causa y el mensaje original; el mensaje pasa al respaldo |
| Error transitorio (la base, Perfil o Comportamiento no responden) | Se reintenta: RabbitMQ 3 veces y Pub/Sub hasta `PUBSUB_MAX_INTENTOS` entregas. Agotados los reintentos, el mensaje pasa al respaldo |

El reproceso de los mensajes del respaldo es SCRUM-712.
