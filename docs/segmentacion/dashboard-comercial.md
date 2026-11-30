# Dashboard comercial (SCRUM-662)

Dashboard del Analista Comercial para detectar qué impulsa los ingresos: ticket promedio (K3), valor promedio por
cliente (K4), frecuencia de compra, ventas por categoría y los 10 clientes de mayor valor. Pantalla
**Análisis › Dashboard comercial** (`/analisis/dashboard-comercial`), con `REPORTES_CONSULTAR`. Las fórmulas de los
KPIs están en [kpis.md](kpis.md) y los diagramas en [dashboard-comercial-diagramas.md](dashboard-comercial-diagramas.md).

## Criterios de aceptación

1. **Indicadores del periodo.** Ticket promedio, valor promedio por cliente y frecuencia promedio de los 30 días
   (`crm.kpis.ventana-dias`) que cierran en la fecha elegida (por defecto, ayer), cada uno con su variación frente a
   los 30 días anteriores (SCRUM-677).
2. **Ventas por categoría** de mayor a menor, en barras, junto a los 10 clientes de mayor valor del periodo.
3. **Compras anuladas fuera.** Se aplica la regla de compra vigente de los KPIs: monto total menos lo revertido mayor
   que cero y solo compras vinculadas a un perfil. En las categorías se descuenta además lo devuelto (el ranking de
   SCRUM-18 y SCRUM-58). La pantalla dice cuántas compras anuladas quedaron fuera.
4. **Sin compras, «Sin datos».** Si el periodo no tiene compras, las tarjetas muestran «Sin datos» (valor `null` con
   motivo `SIN_DATOS`) y no ceros; las categorías y los clientes, un aviso.

## Indicadores

| Tarjeta | Fórmula | Mejor si |
|---|---|---|
| Ticket promedio (K3) | Monto vigente del periodo ÷ compras vigentes del periodo | Sube |
| Valor promedio por cliente (K4) | Monto vigente acumulado hasta el cierre ÷ clientes con compras hasta el cierre | Sube |
| Frecuencia promedio | Compras vigentes del periodo ÷ clientes que compraron en el periodo | Sube |

Con denominador 0 la tarjeta queda sin valor. Si servicio-comportamiento no responde, `disponible` es `false` y las
tarjetas llevan `NO_DISPONIBLE`.

## API

`GET /api/segmentacion/reportes/dashboard-comercial?fecha=AAAA-MM-DD`, con `REPORTES_CONSULTAR`. Cada consulta queda
en la auditoría (`DASHBOARD_COMERCIAL_CONSULTADO`).

```json
{
  "fecha": "2026-11-28",
  "periodo": { "desde": "2026-10-30", "hasta": "2026-11-28" },
  "periodoAnterior": { "desde": "2026-09-30", "hasta": "2026-10-29" },
  "disponible": true,
  "tarjetas": [
    { "codigo": "K3", "nombre": "Ticket promedio", "unidad": "BOLIVIANOS", "sentido": "SUBE", "valor": 250.00,
      "anterior": 200.00, "variacion": 50.00, "variacionPorcentual": 25.00, "tendencia": "MEJORA", "cantidad": 4, "motivo": null }
  ],
  "categorias": [ { "categoria": "Electrónica", "compras": 1, "monto": 600.00, "sinCategoria": false } ],
  "clientesTop": [ { "clienteId": 101, "compras": 3, "monto": 700.00 } ],
  "comprasAnuladas": 1
}
```

`GET /api/comportamiento/reportes/dashboard-comercial?desde=&hasta=` es la consulta interna con los datos de compras
de una ventana; el Gateway la deniega a los usuarios.

## Pruebas

- `DashboardComercialIntegracionTest` (comportamiento): compras de prueba recibidas como eventos; ventana, acumulado,
  categorías de mayor a menor, clientes de mayor valor, anuladas y compras sin perfil fuera.
- `DashboardComercialIntegracionTest` (segmentación): tarjetas con su variación, categorías y clientes en orden,
  «sin datos» sin compras, comportamiento no disponible, `403` y auditoría.
- `AccesoPorRolTest` (Gateway): el dashboard exige `REPORTES_CONSULTAR` y la consulta interna se deniega.
