# RIO-CRM-08 · Cliente en riesgo de abandono alto

SCRUM-652 / SCRUM-653. Emisor: `servicio-comportamiento` del CRM. Receptor:
Marketplace y Ventas, para ofrecer promociones de retención. Google Cloud Pub/Sub,
tópico `ucb-sis323-sub-b`, atributo `ruta=cliente.riesgo.alto`. El CRM no crea ni
consume la suscripción del docente `ucb-sis323-sub-b-sub` y nunca confirma sus mensajes.

## Mensaje JSON UTF-8

```json
{
  "idEvento": "13a566e9-393a-41ca-958d-572fcb52198e",
  "tipoEvento": "CLIENTE_RIESGO_ABANDONO_ALTO",
  "fechaEmision": "2026-11-29T08:30:00Z",
  "idCliente": "CLI-5521",
  "nivelRiesgo": "ALTO",
  "puntaje": 100.00,
  "inactivo": true,
  "diasSinComprar": 120,
  "ultimaCompra": "2026-08-01T12:00:00Z",
  "compras": 2,
  "valorAcumulado": 300.00,
  "clasificacionFrecuencia": "OCASIONAL",
  "nivelConsumo": "BAJO",
  "cambioDetectado": false,
  "factores": [
    {"factor": "RECENCIA", "puntos": 50.00},
    {"factor": "FRECUENCIA", "puntos": 25.00},
    {"factor": "VALOR", "puntos": 25.00},
    {"factor": "CAMBIO_COMPORTAMIENTO", "puntos": 0.00}
  ],
  "segmento": "Ocasional",
  "nivelFidelizacion": "BRONCE",
  "contextualizadoEn": "2026-11-29T08:30:05Z",
  "secuencia": 123
}
```

- `idEvento`: UUID único, estable en todos los reintentos; también atributo del mensaje.
- `tipoEvento` y `nivelRiesgo`: siempre `CLIENTE_RIESGO_ABANDONO_ALTO` y `ALTO`.
- `fechaEmision`: instante del cálculo que detectó la entrada a ALTO. Los indicadores,
  el puntaje y los cuatro factores son una instantánea de ese cálculo; no se recalculan al enviar.
- `idCliente`: identificador único de Marketplace y Ventas resuelto mediante Perfil.
  Nunca se sustituye por el número interno del CRM ni se elige uno entre varios vínculos.
- `segmento`, `nivelFidelizacion`: contexto consultado en Segmentación y Fidelización
  al preparar el primer envío, en `contextualizadoEn`. Pueden ser nulos si los servicios
  confirman que el cliente no tiene segmento o nivel. Una caída del servicio deja el
  evento en ERROR para reintentar; no se interpreta como ausencia de datos.
- Una vez resuelto, el contexto se guarda y se conserva aunque Pub/Sub falle.
- `secuencia`: entero creciente de la bandeja, con posibles huecos. Comparar por cliente.
  Los consumidores deben tolerar campos nuevos.

Atributos: `ruta=cliente.riesgo.alto`, `idEvento=<UUID>`, `contentType=application/json`.
El `messageId` de Pub/Sub identifica el envío y no sustituye al UUID para deduplicar.

## Transición, entrega y reintentos

Cada entrada a ALTO (incluida la primera evaluación con ese nivel) registra una salida
en la misma transacción que el riesgo. Se aplica al cálculo nocturno y al recálculo por
compras y anulaciones. Seguir en ALTO no registra otra salida; bajar de nivel o quedar
sin compras y volver a ALTO crea un UUID nuevo. Los riesgos ya existentes al migrar no
se notifican retroactivamente. Un rollback revierte también la salida.

La tabla `comportamiento.salida_riesgo_abandono` conserva los estados PENDIENTE,
ERROR, MUERTO y PUBLICADO. El publicador trabaja después del commit, con bloqueos de fila
`FOR UPDATE SKIP LOCKED`, una transacción por mensaje y tiempo de espera acotado.
Un error incrementa los intentos y programa una espera creciente (5, 10, 20 y 40 segundos).
Al quinto intento fallido el aviso pasa a MUERTO (mensajes muertos, SCRUM-712) con el
motivo en `ultimo_error` y el publicador ya no lo intenta; el administrador puede
reprocesarlo desde el panel de monitoreo de la integración (SCRUM-713), con el mismo
`idEvento`. Una salida pendiente o con ERROR anterior del mismo cliente bloquea las
siguientes, sin bloquear las de otros clientes; una en MUERTO ya no las bloquea.
Ver [reintentos y mensajes muertos](../mensajeria/reintentos-mensajes-muertos.md).

Entrega **al menos una vez**: una caída después de publicar y antes de guardar la
confirmación puede repetir el mismo UUID. Marketplace y Ventas deduplica por
`idEvento` y utiliza `secuencia` para reconocer avisos antiguos. El CRM publica avisos
de entrada a ALTO, no avisos de recuperación; un aviso retrasado describe su fecha
de cálculo y no garantiza que el cliente siga en ALTO al recibirlo.

Configuración, consulta de estados y verificación:
[publicación de riesgo](../compra/publicacion-riesgo-abandono.md).
