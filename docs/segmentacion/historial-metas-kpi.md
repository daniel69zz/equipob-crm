# Historial de cambios de las metas de los KPIs (SCRUM-718)

El Administrador del CRM ve quién cambió la meta o el umbral de alerta de un KPI y cuándo, para saber por qué cambió
el semáforo de un indicador. Diagramas en [historial-metas-kpi-diagramas.md](historial-metas-kpi-diagramas.md). Las
metas y el semáforo están en [kpis.md](kpis.md#metas-y-semáforo-scrum-665).

## Criterios de aceptación

1. **Cada cambio queda registrado.** Guardar o quitar la meta de un KPI (SCRUM-693) escribe, en la misma transacción,
   un evento en la auditoría compartida de solo inserción (`auditoria.evento`): `entidad = KPI_META`,
   `entidad_id = <código>`, `operacion = KPI_META_CONFIGURADA | KPI_META_ELIMINADA`, el usuario, la fecha
   (`ocurrido_en`) y en el detalle la meta y el umbral anteriores y nuevos y la versión resultante. Si la auditoría
   falla, el cambio no queda. Un cambio rechazado (umbral incoherente, versión vieja) no se registra.
2. **Historial de un KPI, del más reciente al más antiguo.** `GET …/metas/{codigo}/historial` devuelve solo los
   cambios de ese KPI ordenados por `ocurrido_en DESC, id DESC`. En la pantalla **Análisis → Metas de los KPIs**, cada
   tarjeta tiene **Ver historial**, que despliega sus cambios: fecha y hora, usuario, valores antes → después.

Se usa la auditoría y no una tabla nueva: ya guardaba los cuatro datos del criterio 1 desde SCRUM-692, es inmutable
(SCRUM-513) y tiene el índice `idx_evento_entidad (entidad, entidad_id, ocurrido_en DESC)`, que sirve directamente
para la consulta por KPI. Así no hay dos registros que puedan contradecirse.

## API

Bajo `/api/segmentacion/reportes`, así que exige `REPORTES_CONSULTAR` en el Gateway y en `PermisoReportes`, igual que
el historial general de las metas:

| Ruta | Respuesta |
|---|---|
| `GET /api/segmentacion/reportes/kpis/metas/{codigo}/historial?limite=100` | Lista de `CambioMetaKpi` del KPI |
| `GET /api/segmentacion/reportes/kpis/metas/historial` | Los últimos 50 cambios de todos los KPIs (SCRUM-693) |

`CambioMetaKpi`: `fecha`, `usuario`, `operacion`, `codigo`, `metaAnterior`, `umbralAnterior`, `metaNueva`,
`umbralNuevo` y `version` (nulos los valores nuevos y la versión cuando se quitó la meta).

`limite` va de 1 a 500 (por defecto 100); fuera de rango, `400`. El código no distingue mayúsculas. `404` si el KPI no
existe; un KPI sin cambios devuelve la lista vacía.

## Pruebas

- `HistorialMetasKpiIntegracionTest` (PostgreSQL real): valor anterior, nuevo, usuario, fecha y versión de un cambio;
  cambio solo del umbral; meta quitada; cambio rechazado que no aparece; orden del más reciente al más antiguo; solo
  los cambios del KPI pedido; historial vacío; límite y código en minúsculas; `404`, `400`, `403` y `401`.
- `MetasKpiIntegracionTest`: sigue en verde con la versión agregada al historial general.
