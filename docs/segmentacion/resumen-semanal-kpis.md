# Resumen semanal de KPIs por correo (SCRUM-717)

El Gerente Comercial recibe cada lunes un correo con el estado de los KPIs de la semana para enterarse de la situación
sin abrir el CRM. Diagramas en [resumen-semanal-kpis-diagramas.md](resumen-semanal-kpis-diagramas.md). Los KPIs, sus
metas y su comparación con el periodo anterior están en [kpis.md](kpis.md).

## Criterios de aceptación

1. **El lunes a las 08:00 se envía el resumen a los suscriptores.** `ResumenSemanalKpis` corre los lunes a las 08:00 de
   `crm.kpis.zona` (America/La_Paz) y envía a cada suscriptor un correo con los 7 KPIs de la semana que acaba de cerrar
   (lunes a domingo): su valor al cierre, su semáforo (verde, amarillo, rojo o gris, SCRUM-694) y la variación frente a
   la semana anterior en la unidad del KPI y en %, con flecha y si mejora o empeora según su sentido (SCRUM-720). Los
   datos salen de la misma consulta que la API de KPIs (`ConsultaKpis`), así que el correo dice lo mismo que el CRM.
2. **La baja desde el enlace del correo.** Cada correo trae el enlace
   `<CRM_URL>/api/segmentacion/resumen-semanal/baja?token=<token>`, que muestra una página con el botón «Darme de baja».
   Al confirmarlo, la suscripción queda inactiva y el siguiente lunes ya no se le envía. El correo lleva además las
   cabeceras `List-Unsubscribe` y `List-Unsubscribe-Post` para el botón de baja de los clientes de correo.
3. **Reintentar sin duplicar.** Cada envío queda en `segmentacion.resumen_kpi_envio` con clave (lunes, usuario). Antes de
   llamar al servidor de correo, el proceso «reclama» la fila (`ENVIANDO`) y lo confirma en la base; al terminar la
   marca `ENVIADO` o `ERROR` con el motivo. El mismo lunes el proceso vuelve a correr cada hora hasta las 12:00 y solo
   envía las filas que faltan o que fallaron; las `ENVIADO` nunca se repiten. Un envío que quedó en `ENVIANDO` más de
   15 minutos (el proceso se cayó a la mitad) se retoma.

Un correo que falla no detiene a los demás. El único caso en que podría llegar dos veces es que el servidor de correo
acepte el mensaje y el proceso se caiga en el instante antes de marcarlo `ENVIADO`; se prefirió eso a perder el
resumen.

## Quién lo recibe

- Se suscribe cada usuario desde **Análisis › Indicadores clave**, con la casilla «Recibir cada lunes el resumen por
  correo», o con `PUT /api/segmentacion/reportes/resumen-semanal/suscripcion`.
- El correo es el del usuario en `seguridad.usuario` (lo carga el administrador, SCRUM-701); se lee al enviar, así que
  si cambia, el resumen llega a la dirección nueva. Sin correo no se puede suscribir (`409`).
- Al enviar se filtra a los usuarios activos cuyo rol todavía tiene `REPORTES_CONSULTAR`: quien pierde el permiso o es
  desactivado deja de recibirlo sin tener que darse de baja.

## API

| Ruta | Permiso | Qué hace |
|---|---|---|
| `GET /api/segmentacion/reportes/resumen-semanal/suscripcion` | `REPORTES_CONSULTAR` | `{suscrito, correo, suscritaEn}` del usuario actual |
| `PUT /api/segmentacion/reportes/resumen-semanal/suscripcion` | `REPORTES_CONSULTAR` | Lo suscribe (o reactiva conservando su enlace de baja); `409` sin correo |
| `DELETE /api/segmentacion/reportes/resumen-semanal/suscripcion` | `REPORTES_CONSULTAR` | Lo da de baja |
| `GET /api/segmentacion/resumen-semanal/baja?token=` | Pública | Página de confirmación; `404` si el enlace no existe |
| `POST /api/segmentacion/resumen-semanal/baja?token=` | Pública | Da de baja (repetirlo no es error); `404` si el enlace no existe |

La baja es pública en el Gateway porque quien abre el correo puede no tener sesión; el token (UUID aleatorio) identifica
la suscripción sin exponer el nombre de usuario. El `GET` no da de baja: los antivirus y las vistas previas abren los
enlaces del correo.

## Configuración

| Propiedad | Variable | Por defecto |
|---|---|---|
| `crm.kpis.resumen-semanal.cron` | `KPI_RESUMEN_SEMANAL_CRON` | `0 0 8-12 * * MON` (08:00 y reintentos cada hora hasta las 12:00) |
| `crm.kpis.zona` | `KPI_ZONA` | `America/La_Paz` |
| `crm.alertas.url-crm` | `CRM_URL` | `http://localhost:4200` (base de los enlaces del correo) |
| `crm.alertas.correo.remitente` | `ALERTAS_CORREO_REMITENTE` | `crm@maxiconecta.bo` |

El servidor SMTP es el de las alertas (`SMTP_HOST`, `SMTP_PUERTO`, …; Mailpit en desarrollo).

## Base de datos

- `V11__resumen_semanal_suscripcion.sql`: `segmentacion.resumen_kpi_suscripcion` (usuario, token, activa, suscrita_en,
  baja_en). La baja no borra la fila.
- `V12__resumen_semanal_envio.sql`: `segmentacion.resumen_kpi_envio` (semana = lunes, usuario, correo, estado,
  intentos, reclamado_en, enviado_en, error).

## Pruebas

- `PlantillaResumenSemanalTest`: asunto, valor en su unidad, semáforo, variación con flecha, pp, % y tendencia, «sin
  datos», HTML con el color del semáforo y textos escapados, enlace de baja.
- `ResumenSemanalKpisIntegracionTest` (PostgreSQL real): un correo por suscriptor con los KPIs, su semáforo y su
  variación; solo suscriptores activos con correo y permiso; suscribirse y darse de baja desde el CRM; `409` sin correo;
  la baja desde el enlace (confirmación, un clic, repetida, enlace inválido) y que después no se envía; reejecutar el
  mismo lunes sin duplicar; reintento tras un fallo que solo envía lo que falta; envío en curso de otra instancia y
  envío abandonado.
- `AccesoPorRolTest` (Gateway): la suscripción exige `REPORTES_CONSULTAR` y la baja es pública solo en su ruta.
