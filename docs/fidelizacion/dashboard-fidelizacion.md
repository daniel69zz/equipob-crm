# Dashboard de fidelización (SCRUM-663)

Dashboard del Gerente de Fidelización para evaluar si el programa de puntos funciona: la tasa de redención (K5), los
puntos emitidos, redimidos y caducados del periodo, los puntos de cada mes por tipo y los clientes de cada nivel.
Pantalla **Análisis › Dashboard de fidelización** (`/analisis/dashboard-fidelizacion`), con `REPORTES_CONSULTAR`. La
fórmula de K5 está en [kpis.md](../segmentacion/kpis.md) y los diagramas en
[dashboard-fidelizacion-diagramas.md](dashboard-fidelizacion-diagramas.md).

## Criterios de aceptación

1. **Tasa de redención del periodo.** Puntos redimidos ÷ puntos emitidos de los 30 días (`crm.kpis.ventana-dias`) que
   cierran en la fecha elegida (por defecto, ayer), con su variación frente a los 30 días anteriores. Al lado, las
   tarjetas de puntos emitidos, redimidos y caducados del periodo.
2. **Evolución por mes.** Un gráfico de barras apiladas con los puntos emitidos, redimidos, revertidos y caducados de
   cada uno de los últimos 6 meses (el de la fecha elegida y los 5 anteriores), con la tabla de los mismos valores. Un
   mes sin movimientos aparece en cero.
3. **Clientes por nivel.** Cuántos clientes con puntos hay hoy en BRONCE, PLATA y ORO, siempre los tres aunque alguno
   esté vacío, y los que todavía no alcanzan un nivel.
4. **Ajustes aparte.** Los ajustes manuales del Administrador de CRM (SCRUM-51) no son emisión ni redención: no
   entran en la tasa ni en las tarjetas. La pantalla dice cuántos hubo en el periodo y cuántos puntos sumaron y
   restaron, y la tabla por mes los muestra en su propia columna (ajustes netos).

## Indicadores

| Tarjeta | Fórmula | Mejor si |
|---|---|---|
| Tasa de redención (K5) | Puntos de las redenciones × 100 ÷ puntos de las acumulaciones del periodo | Sube |
| Puntos emitidos | Puntos de las acumulaciones del periodo | Sube |
| Puntos redimidos | Puntos de las redenciones del periodo | Sube |
| Puntos caducados | Puntos de las caducidades del periodo | Baja |

Los movimientos cuentan por su fecha de transacción y, en los meses, por el mes en la zona del CRM
(`crm.kpis.zona`, `America/La_Paz`). Sin puntos emitidos la tasa queda sin valor (`SIN_DATOS`), no en 0. Si
servicio-fidelizacion no responde, `disponible` es `false`, las tarjetas llevan `NO_DISPONIBLE` y no hay meses ni
niveles.

## API

`GET /api/segmentacion/reportes/dashboard-fidelizacion?fecha=AAAA-MM-DD`, con `REPORTES_CONSULTAR`. Cada consulta
queda en la auditoría (`DASHBOARD_FIDELIZACION_CONSULTADO`).

```json
{
  "fecha": "2026-11-28",
  "periodo": { "desde": "2026-10-30", "hasta": "2026-11-28" },
  "periodoAnterior": { "desde": "2026-09-30", "hasta": "2026-10-29" },
  "disponible": true,
  "tarjetas": [
    { "codigo": "K5", "nombre": "Tasa de redención", "unidad": "PORCENTAJE", "sentido": "SUBE", "valor": 25.00,
      "anterior": 20.00, "variacion": 5.00, "variacionPorcentual": 25.00, "tendencia": "MEJORA", "cantidad": 1000, "motivo": null }
  ],
  "meses": [
    { "mes": "2026-11", "emitidos": 1000, "redimidos": 250, "revertidos": 40, "caducados": 60, "ajustesNetos": 400 }
  ],
  "niveles": [ { "nivel": "BRONCE", "clientes": 10 }, { "nivel": "PLATA", "clientes": 0 },
               { "nivel": "ORO", "clientes": 3 }, { "nivel": null, "clientes": 2 } ],
  "clientesConPuntos": 15,
  "ajustes": { "cantidad": 2, "sumados": 500, "restados": 100 }
}
```

En K5, `cantidad` son los puntos emitidos sobre los que se calcula la tasa.

`GET /api/fidelizacion/reportes/dashboard-fidelizacion?desde=&hasta=&zona=` es la consulta interna de
servicio-fidelizacion (SCRUM-680): los totales de la ventana por tipo, los mismos totales por mes y los clientes por
nivel. El Gateway la deniega a los usuarios, como todo `/api/fidelizacion/reportes/**`.

## Pruebas

- `DashboardFidelizacionIntegracionTest` (fidelización, PostgreSQL real): cada tipo de movimiento en la ventana y por
  mes en la zona del CRM, los ajustes aparte, los clientes por nivel, ceros sin movimientos y `400` con una ventana
  invertida o una zona inválida.
- `DashboardFidelizacionIntegracionTest` (segmentación): la tasa con su variación, los 6 meses con los vacíos en cero,
  BRONCE, PLATA y ORO siempre, los ajustes que no alteran la tasa, «sin datos» sin emitidos, fidelización no
  disponible, `403` y auditoría.
- `AccesoPorRolTest` (Gateway): el dashboard exige `REPORTES_CONSULTAR` y la consulta interna se deniega.
