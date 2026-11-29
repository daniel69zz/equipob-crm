# Cálculo diario de los KPIs (SCRUM-634)

El Gerente Comercial necesita que el CRM calcule cada día los indicadores clave (KPIs) y guarde su histórico,
para seguir su evolución en los dashboards sin recalcular todo el historial (EPIC-10). Las subtareas son:
catálogo y tabla (SCRUM-635), cálculo (SCRUM-636), proceso diario (SCRUM-637), API (SCRUM-638), seguridad
(SCRUM-639), pruebas (SCRUM-640), esta documentación (SCRUM-641) y los diagramas
([kpis-diagramas.md](kpis-diagramas.md), SCRUM-642).

## Los 7 KPIs (SCRUM-641)

Cada fotografía resume una **ventana de 30 días** que termina al cerrar el día en La Paz. Por ejemplo, la
fotografía del 30/11 cubre del 01/11 00:00 al 01/12 00:00 (hora de La Paz).

| KPI | Fórmula | Fuente | Unidad | Mejora si | Meta | Alerta |
|---|---|---|---|---|---|---|
| **K1** Tasa de retención | Clientes que compran en la ventana **y** en la ventana anterior de 30 días / clientes que compraron en la ventana anterior | servicio-comportamiento (`compra`) | % | Sube | ≥ 60 % | < 50 % |
| **K2** Riesgo de abandono | Clientes activos en riesgo ALTO / clientes activos | servicio-comportamiento (`riesgo_abandono_cliente`, SCRUM-35) | % | Baja | ≤ 15 % | > 20 % |
| **K3** Ticket promedio | Monto vigente de las compras de la ventana / cantidad de esas compras | servicio-comportamiento (`compra`) | Bs | Sube | ≥ Bs 350 | < Bs 300 |
| **K4** Valor por cliente | Valor vigente acumulado de la cartera hasta el cierre / clientes con compras | servicio-comportamiento (`compra`) | Bs | Sube | ≥ Bs 2.500 | < Bs 2.000 |
| **K5** Tasa de redención | Puntos redimidos en la ventana / puntos emitidos (acumulados) en la ventana | servicio-fidelizacion (`movimiento_puntos`) | % | Sube | ≥ 25 % | < 15 % |
| **K6** Satisfacción (CSAT) | Calificaciones de 4 y 5 en la ventana / total de calificaciones de la ventana | servicio-interacciones (`calificacion_compra`, RIO-CRM-07, SCRUM-643) | % | Sube | ≥ 80 % | < 70 % |
| **K7** Tiempo de resolución | Horas entre el registro y el cierre de las consultas y reclamos cerrados en la ventana / cantidad de cerrados | servicio-interacciones (`interaccion`) | h | Baja | ≤ 48 h | > 72 h |

La meta y la alerta son las propuestas del Sprint 4. Se configuran y se aplican al semáforo en SCRUM-665;
esta historia solo calcula y guarda los valores.

Decisiones:

- **Compra vigente** es la misma regla de todos los indicadores: monto total menos lo revertido mayor que
  cero, y solo las compras **vinculadas** a un perfil. Una compra anulada no cuenta; una con devolución
  parcial cuenta por lo que le queda.
- **K2 usa solo clientes activos** en el numerador y en el denominador. Un cliente inactivo en riesgo ALTO
  no infla el porcentaje. El riesgo es el del último cálculo nocturno (04:30, SCRUM-322): la fotografía de
  la 01:00 usa el riesgo del día anterior.
- **K6 usa las calificaciones post-compra** que llegan por RIO-CRM-07 (SCRUM-643,
  [docs/interacciones/calificaciones-compra.md](../interacciones/calificaciones-compra.md)): satisfechas son las de
  4 y 5 estrellas. Sin calificaciones en la ventana queda `SIN_DATOS`.
- **K7 no cuenta las notas**, porque no se resuelven, ni las interacciones abiertas o en proceso.

## Sin datos (criterio de aceptación 3)

Un KPI **nunca se guarda como 0 cuando no hay datos**. Queda con `valor` nulo, `sin_datos = true` y uno de
estos motivos:

| Motivo | Cuándo |
|---|---|
| `SIN_DATOS` | El denominador es 0: no hubo compras, puntos emitidos o interacciones cerradas en la ventana |
| `NO_DISPONIBLE` | El servicio que da sus datos no respondió. Los demás KPIs se calculan igual |
| `FUENTE_PENDIENTE` | El dato de origen todavía no existe. Lo usó K6 hasta que llegaron las calificaciones (SCRUM-643) |

## Proceso diario (SCRUM-637)

`ProcesoDiarioKpis` corre a la **01:00 de La Paz** y calcula el día que acaba de cerrar (ayer). Las 7
fotografías se guardan en una sola transacción: o quedan todas o ninguna.

Es **idempotente** (criterio de aceptación 2). La clave de `kpi_fotografia` es `(fecha, codigo)` y guardar
hace `INSERT … ON CONFLICT DO UPDATE`. Si el proceso corre dos veces el mismo día, la segunda fotografía
reemplaza a la primera. Así, un KPI que quedó `NO_DISPONIBLE` porque un servicio estaba caído se corrige
volviendo a ejecutar el proceso.

## Comparación con el periodo anterior (SCRUM-711)

Cada KPI de la API trae su comparación con el **periodo anterior de igual duración**, que termina el día antes del
inicio. Por ejemplo, del 01/11 al 30/11 se compara con el 02/10 al 31/10. Diagramas en
[kpis-comparacion-diagramas.md](kpis-comparacion-diagramas.md) (SCRUM-723).

| Campo | Qué es |
|---|---|
| `actual`, `anterior` | Valor de cada periodo: su **fotografía más reciente con valor**, con su fecha |
| `variacion` | Actual menos anterior, en la unidad del KPI: puntos porcentuales, Bs u horas |
| `variacionPorcentual` | La variación sobre el valor anterior, en %. Nula si el anterior es 0 |
| `tendencia` | `MEJORA`, `EMPEORA` o `IGUAL`, según el sentido del KPI: subir la retención es mejorar, subir el riesgo es empeorar (criterio 2) |
| `comparable`, `motivo` | Si el periodo anterior no tiene fotografías con valor: `comparable = false`, «Sin datos para comparar», y la variación no se calcula (criterio 3) |

El valor de un periodo es su **última fotografía con valor**, no la suma ni el promedio de las del periodo: cada
fotografía ya resume los 30 días hasta su fecha, así que sumarlas contaría varias veces los mismos días. Si el
último día quedó sin datos, se usa el anterior con valor.

**Análisis → Indicadores clave** (`/analisis/kpis`, con `REPORTES_CONSULTAR`) muestra los 7 KPIs del periodo
elegido con su valor, el del periodo anterior y la variación: flecha ▲ o ▼, en verde si mejora y en rojo si empeora.
El componente de la variación (`app-variacion-kpi`) lo reutilizan los dashboards.

## Modelo (SCRUM-635)

Migración `V8__kpis.sql` de servicio-segmentacion.

| Tabla | Contenido |
|---|---|
| `segmentacion.kpi_definicion` | Catálogo: código, nombre, fórmula, fuente, unidad (`PORCENTAJE`, `BOLIVIANOS`, `HORAS`), sentido (`SUBE` si mejora al subir, `BAJA` si mejora al bajar) y orden |
| `segmentacion.kpi_fotografia` | Una fila por día y KPI: valor, numerador, denominador, `sin_datos`, motivo, la ventana usada y cuándo se calculó |

Se guardan el numerador y el denominador, además del valor, para poder auditar cada número y agregarlo
después (por ejemplo, en la comparación entre periodos de SCRUM-711).

## API (SCRUM-638)

```
GET /api/segmentacion/reportes/kpis?desde=2026-11-01&hasta=2026-11-30
```

Las fechas son opcionales: sin ellas devuelve los últimos 30 días cerrados. El rango no puede estar invertido
ni pasar de 366 días; si no, responde **400**. Siempre devuelve los 7 KPIs del catálogo, aunque no tengan
fotografías en el rango (con la serie vacía).

```json
{
  "desde": "2026-11-27",
  "hasta": "2026-11-28",
  "kpis": [
    {
      "codigo": "K1", "nombre": "Tasa de retención", "unidad": "PORCENTAJE", "sentido": "SUBE",
      "formula": "Clientes que compran en la ventana y en la anterior / …", "fuente": "servicio-comportamiento",
      "serie": [
        { "fecha": "2026-11-27", "valor": 61.20, "numerador": 153, "denominador": 250, "sinDatos": false, "motivo": null },
        { "fecha": "2026-11-28", "valor": 62.00, "numerador": 155, "denominador": 250, "sinDatos": false, "motivo": null }
      ],
      "comparacion": {
        "anteriorDesde": "2026-11-25", "anteriorHasta": "2026-11-26",
        "actual": { "fecha": "2026-11-28", "valor": 62.00 }, "anterior": { "fecha": "2026-11-26", "valor": 60.00 },
        "variacion": 2.00, "variacionPorcentual": 3.33, "tendencia": "MEJORA", "comparable": true, "motivo": null
      }
    },
    {
      "codigo": "K6", "nombre": "Satisfacción (CSAT)", "unidad": "PORCENTAJE", "sentido": "SUBE", "…": "…",
      "serie": [ { "fecha": "2026-11-28", "valor": 85.00, "numerador": 17, "denominador": 20, "sinDatos": false, "motivo": null } ]
    }
  ]
}
```

Cada consulta queda en la auditoría compartida con la operación `KPIS_CONSULTADOS`, entidad `REPORTE` e id
`KPIS`. El detalle tiene solo el rango de fechas, sin datos personales.

### Consultas internas

servicio-segmentacion pide numerador y denominador a cada servicio para la misma ventana `[desde, hasta)`:

| Consulta interna | Servicio | Devuelve |
|---|---|---|
| `GET /api/comportamiento/reportes/kpis` | servicio-comportamiento | `retencion`, `riesgoAbandono`, `ticketPromedio` y `valorPorCliente`, cada uno con `numerador` y `denominador` |
| `GET /api/fidelizacion/reportes/kpis` | servicio-fidelizacion | `puntosEmitidos`, `puntosRedimidos` |
| `GET /api/interacciones/reportes/kpis` | servicio-interacciones | `cerradas`, `horasResolucion`, `satisfechas`, `calificaciones` |

## Permisos (SCRUM-639)

- La serie de KPIs tiene el permiso de los reportes, `REPORTES_CONSULTAR` (Administrador de CRM y Gerente
  Comercial). El Gateway lo exige con la regla de `GET /api/segmentacion/reportes/**`, y el servicio lo
  vuelve a comprobar con `reporte.PermisoReportes`: sin identidad **401**, sin el permiso **403**.
- Las tres consultas internas las **deniega** el Gateway a todos los usuarios, incluso al Administrador.
  `/api/interacciones/reportes/**` lleva su propia regla antes de la genérica de interacciones, porque el
  Agente tiene `INTERACCIONES_CONSULTAR`.

## Configuración

| Variable | Para qué | Por defecto |
|---|---|---|
| `KPI_CRON` | Horario del proceso diario | `0 0 1 * * *` (01:00) |
| `KPI_ZONA` | Zona del negocio para el cierre del día y el horario | `America/La_Paz` |
| `KPI_VENTANA_DIAS` | Duración de la ventana de cada fotografía | `30` |
| `SERVICIO_INTERACCIONES_URL` / `INTERACCIONES_TIEMPO_ESPERA` | servicio-interacciones, para K7 | `http://localhost:8085` / `2s` |
| `SERVICIO_COMPORTAMIENTO_URL`, `SERVICIO_FIDELIZACION_URL` | Ya existían para el panel (SCRUM-59) | |

## Pruebas (SCRUM-640)

| Prueba | Qué cubre |
|---|---|
| `CalculoKpisTest` (segmentación) | Valor de los 7 KPIs según su unidad, denominador 0 como sin datos, servicio caído, K6 con las calificaciones, ventana de 30 días en La Paz |
| `KpisIntegracionTest` (segmentación) | Con PostgreSQL real: criterio 1 (una fotografía por KPI), criterio 2 (correr dos veces no duplica), criterio 3 (sin datos no es 0), criterio 4 (serie por rango), rango inválido, 403 y 401, auditoría |
| `KpisComportamientoIntegracionTest` | Retención contra la ventana anterior, riesgo de los activos, ticket y valor por cliente; compras anuladas y sin vincular fuera |
| `KpisFidelizacionIntegracionTest` | Puntos emitidos y redimidos solo dentro de la ventana |
| `KpisInteraccionesIntegracionTest` | Horas de resolución de consultas y reclamos cerrados en la ventana; notas, abiertas y fuera de la ventana no cuentan |
| `ComparacionKpiTest` (segmentación) | Periodo anterior de igual duración, última fotografía con valor, variación en unidades y en %, tendencia según el sentido, sin datos para comparar, anterior en 0 (SCRUM-722) |
| `AccesoPorRolTest` (Gateway) | La serie exige `REPORTES_CONSULTAR`; las tres consultas internas, denegadas incluso al Administrador |
