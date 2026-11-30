# Exportación de los KPIs a Excel y CSV (SCRUM-715)

El Analista Comercial exporta la serie de los KPIs y el detalle de clientes de un KPI a Excel o CSV para analizarlos
fuera del CRM. Diagramas en [exportacion-kpis-diagramas.md](exportacion-kpis-diagramas.md).

## Dónde se exporta

Con `REPORTES_EXPORTAR` aparecen los botones **Excel** y **CSV**:

| Pantalla | Qué exporta | Filtro |
|---|---|---|
| Barra de filtros de los cuatro dashboards (SCRUM-667), junto a «Exportar PDF» | La serie diaria de los 7 KPIs | El periodo y el segmento aplicados |
| Análisis › Indicadores clave (SCRUM-711) | La serie diaria de los 7 KPIs | El periodo consultado |
| Detalle de clientes de un KPI (SCRUM-714) | Todos los clientes del numerador, sin paginar | El periodo y el segmento del detalle |

## Criterios de aceptación

1. **Excel con una hoja por KPI y el filtro.** El `.xlsx` trae una hoja «Filtro» (desde, hasta, segmento, quién y
   cuándo exportó) y una hoja por KPI (`K1 Tasa de retención`, …) con fecha, valor, numerador, denominador y el motivo
   cuando no hay datos. Los números se guardan como números.
2. **CSV con la serie diaria.** Una fila por día y KPI: `codigo, kpi, unidad, fecha, valor, numerador, denominador,
   motivo_sin_datos`. Mismo formato que los demás reportes (SCRUM-479): separador coma, CRLF, BOM UTF-8.
3. **Auditoría.** Cada exportación registra `REPORTE_EXPORTADO` con `entidad_id` `KPIS_SERIE` o `KPI_<código>_CLIENTES`
   y el formato, el archivo, el filtro y la cantidad de filas, como las exportaciones de SCRUM-60 y SCRUM-667.

Las series de los KPIs son de toda la cartera (la fotografía diaria no se calcula por segmento): el segmento del filtro
queda anotado en la hoja «Filtro» y se aplica al detalle de clientes.

## API

Con `REPORTES_CONSULTAR` **y** `REPORTES_EXPORTAR`, en el Gateway y en `PermisoReportes`:

| Ruta | Archivo |
|---|---|
| `GET /api/segmentacion/reportes/kpis/exportar?formato=xlsx\|csv&desde=&hasta=&segmento=` | `kpis_<desde>_<hasta>.xlsx` o `.csv` |
| `GET /api/segmentacion/reportes/kpis/{codigo}/clientes/exportar?formato=xlsx\|csv&desde=&hasta=&segmento=` | `clientes_<código>_<desde>_<hasta>.xlsx` o `.csv` |

`400` con un formato distinto de `xlsx` o `csv` o un periodo inválido; `404` si el KPI no existe; `503` si el servicio
dueño del KPI no responde al exportar sus clientes.

El Excel lo escribe `LibroExcel`, un generador propio de Office Open XML (un `.xlsx` es un ZIP de XML), sin depender
de Apache POI; ajusta los nombres de hoja a lo que admite Excel (31 caracteres, sin `[]:*?/\`). El detalle de clientes
pide los nombres a servicio-perfil por lotes de 100.

## Pruebas

- `LibroExcelTest`: hojas, encabezado en negrita, números como números, texto escapado, nombres de hoja y columnas.
- `ExportacionKpisIntegracionTest`: Excel con la hoja del filtro y las 7 hojas, CSV de la serie, detalle de clientes
  con el segmento en Excel y CSV, `503`, auditoría, `400`, `404` y `403`.
- `AccesoPorRolTest` (Gateway): las dos exportaciones exigen consultar y exportar los reportes.
