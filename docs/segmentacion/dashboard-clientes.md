# Dashboard de clientes (SCRUM-661)

Dashboard del Gerente Comercial para saber si la base de clientes crece o se pierde: clientes activos, clientes
nuevos, tasa de retención (K1) y tasa de riesgo de abandono (K2), cada uno frente al periodo anterior. Pantalla
**Análisis › Dashboard de clientes** (`/analisis/dashboard-clientes`), con `REPORTES_CONSULTAR`. Los KPIs, sus
fórmulas y sus fotografías diarias están en [kpis.md](kpis.md); los diagramas en
[dashboard-clientes-diagramas.md](dashboard-clientes-diagramas.md).

## Criterios de aceptación

1. **Tarjetas con variación.** El periodo son los 30 días (`crm.kpis.ventana-dias`) que cierran en la fecha elegida
   (por defecto, ayer), frente a los 30 días anteriores. Cada tarjeta muestra el valor, una flecha con la diferencia
   y su porcentaje, y el color según si el cambio es bueno o malo para ese indicador.
2. **Tendencia de la retención.** Un gráfico de líneas con la tasa de retención de los últimos 6 meses.
3. **Clientes en riesgo.** Al pulsar la tarjeta de riesgo se abre la lista de clientes en riesgo alto, con enlace a la
   ficha integral de cada uno (si el usuario tiene `FICHA_INTEGRAL_CONSULTAR`).
4. **Permisos.** Sin `REPORTES_CONSULTAR`, el Gateway y servicio-segmentacion responden `403` y la pantalla no se abre.

## De dónde sale cada tarjeta

| Tarjeta | Fuente | Valor del periodo | Mejor si |
|---|---|---|---|
| Clientes activos | servicio-comportamiento (`clientes-dashboard`) | Clientes con alguna compra vigente vinculada en los últimos `umbralDias` días al cierre del periodo, la regla del panel de indicadores y de los clientes inactivos (SCRUM-295) | Sube |
| Clientes nuevos | servicio-comportamiento (`clientes-dashboard`) | Clientes cuya primera compra vigente vinculada cae en el periodo | Sube |
| Tasa de retención | Fotografías de K1 | Último día del periodo con valor | Sube |
| Tasa de riesgo de abandono | Fotografías de K2 | Último día del periodo con valor; `cantidad` son los clientes en riesgo alto (su numerador) | Baja |

- Sin valor en el periodo, la tarjeta muestra `—` con el motivo (`SIN_DATOS`, `NO_DISPONIBLE` si
  servicio-comportamiento no respondió). Sin valor en el periodo anterior, no hay variación.
- La variación porcentual es sobre el valor anterior; si el anterior es 0, solo se muestra la diferencia.
- **Retención mensual:** para cada uno de los últimos 6 meses, el último día del mes con valor (el mes en curso,
  hasta la fecha elegida). Un mes sin fotografías queda vacío y la línea une los meses con valor.

## API

`GET /api/segmentacion/reportes/dashboard-clientes?fecha=AAAA-MM-DD`, con `REPORTES_CONSULTAR`. Cada consulta queda en
la auditoría (`DASHBOARD_CLIENTES_CONSULTADO`).

```json
{
  "fecha": "2026-11-28",
  "periodo": { "desde": "2026-10-30", "hasta": "2026-11-28" },
  "periodoAnterior": { "desde": "2026-09-30", "hasta": "2026-10-29" },
  "tarjetas": [
    { "codigo": "ACTIVOS", "nombre": "Clientes activos", "unidad": "CLIENTES", "sentido": "SUBE", "valor": 120,
      "anterior": 100, "variacion": 20, "variacionPorcentual": 20.00, "tendencia": "MEJORA", "cantidad": 120, "motivo": null },
    { "codigo": "K2", "nombre": "Tasa de riesgo de abandono", "unidad": "PORCENTAJE", "sentido": "BAJA", "valor": 8.00,
      "anterior": 10.00, "variacion": -2.00, "variacionPorcentual": -20.00, "tendencia": "MEJORA", "cantidad": 8, "motivo": null }
  ],
  "retencionMensual": [ { "mes": "2026-06", "valor": 52.00, "fecha": "2026-06-30" } ]
}
```

La lista de clientes en riesgo usa la consulta existente `GET /api/comportamiento/clientes?riesgoAbandono=ALTO`
(SCRUM-35), con `INDICADORES_CONSULTAR`.

`GET /api/comportamiento/reportes/clientes-dashboard?desde=&hasta=` es la consulta interna con los activos y los
nuevos de una ventana; el Gateway la deniega a los usuarios.

## Pruebas

- `DashboardClientesIntegracionTest` (segmentación): tarjetas con su variación y tendencia según el sentido, último
  día con valor, sin periodo anterior, comportamiento no disponible, retención de 6 meses con meses vacíos, `403` y
  auditoría.
- `KpisComportamientoIntegracionTest` (comportamiento): activos al cierre y nuevos de la ventana, sin anuladas ni
  compras sin perfil.
- `AccesoPorRolTest` (Gateway): el dashboard exige `REPORTES_CONSULTAR` y la consulta interna se deniega.
