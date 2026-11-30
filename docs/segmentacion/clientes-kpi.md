# Clientes que componen un KPI (SCRUM-714)

El Gerente Comercial pulsa un KPI y ve los clientes que forman su numerador, para actuar sobre los clientes concretos
detrás del número. Pantalla **Análisis › Indicadores clave › Ver clientes** (`/analisis/kpis/{codigo}/clientes`),
con `REPORTES_CONSULTAR`. Las fórmulas de los KPIs están en [kpis.md](kpis.md) y los diagramas en
[clientes-kpi-diagramas.md](clientes-kpi-diagramas.md).

## Criterios de aceptación

1. **Desde cualquier dashboard.** Las tarjetas de KPI de los indicadores clave (los 7), del dashboard de clientes
   (K1, y K2 desde su lista de riesgo), del comercial (K3 y K4), del de fidelización (K5) y del de atención (K6 y K7)
   llevan «Ver clientes», que
   abre el detalle con el periodo del dashboard. La lista va paginada de 20 en 20, del cliente que más aporta al que
   menos, con enlace a su ficha integral (si el usuario tiene `FICHA_INTEGRAL_CONSULTAR`).
2. **Filtros.** El periodo (desde y hasta) y el segmento actual del cliente (`segmentacion.segmento_cliente`) filtran
   la lista. Quedan en la URL, así que el enlace se puede compartir y el botón atrás vuelve al filtro anterior.
3. **Sin clientes.** Si ningún cliente forma el numerador en el periodo, o en ese segmento, la pantalla dice «Sin
   clientes en este periodo».

## Clientes de cada KPI

| KPI | Servicio | Clientes del numerador | Valor que se muestra |
|---|---|---|---|
| K1 Retención | comportamiento | Compraron en el periodo y también en el anterior de igual duración | Monto del periodo |
| K2 Riesgo de abandono | comportamiento | Riesgo alto y no inactivos (último cálculo nocturno) | Puntaje de riesgo |
| K3 Ticket promedio | comportamiento | Compraron en el periodo | Monto del periodo |
| K4 Valor por cliente | comportamiento | Compraron hasta el cierre del periodo | Monto acumulado |
| K5 Redención | fidelización | Redimieron puntos en el periodo | Puntos redimidos |
| K6 CSAT | interacciones | Calificaron una compra con 4 o 5 en el periodo | Calificaciones de 4 y 5 |
| K7 Tiempo de resolución | interacciones | Tienen consultas o reclamos cerrados en el periodo | Horas promedio de resolución |

Se aplican las mismas reglas que en el cálculo del KPI: compras vigentes vinculadas a un perfil (las anuladas no
cuentan), y las mismas ventanas por día en la zona del CRM.

## API

`GET /api/segmentacion/reportes/kpis/{codigo}/clientes?desde=&hasta=&segmento=&pagina=0&tamanio=20`. Sin fechas, los
30 días que cierran ayer. `404` si el KPI no existe; `400` con un periodo invertido o de más de 366 días.

```json
{
  "codigo": "K3", "nombre": "Ticket promedio", "valor": "Monto del periodo (Bs)",
  "desde": "2026-11-01", "hasta": "2026-11-30", "segmento": "VIP",
  "segmentos": ["Frecuente", "Ocasional", "VIP"],
  "disponible": true, "total": 2, "pagina": 0, "tamanio": 20, "nombresDisponibles": true,
  "clientes": [ { "clienteId": 101, "nombre": "Ana Pérez", "segmento": "VIP", "valor": 900.00 } ]
}
```

servicio-segmentacion la arma con la consulta interna del servicio dueño del KPI
(`GET /api/{comportamiento|fidelizacion|interacciones}/reportes/kpis/{codigo}/clientes?desde=&hasta=`, hasta 10 000
clientes, que el Gateway deniega a los usuarios), filtra por segmento, pagina y pide a servicio-perfil solo los nombres
de la página. Si el servicio del KPI no responde, `disponible` es `false`; si perfil no responde, se muestran los
identificadores.

## Pruebas

- `ClientesKpiIntegracionTest` (segmentación): paginación y orden con segmento y nombre, filtro de segmento, el periodo
  como ventana del servicio, sin clientes, servicio no disponible, `404`, `400` y `403`.
- `ClientesKpiComportamientoIntegracionTest` (comportamiento): K1 a K4 con compras de prueba, sin anuladas ni compras
  sin perfil.
- `KpisFidelizacionIntegracionTest` (fidelización): K5 con las redenciones de la ventana.
- `DashboardAtencionIntegracionTest` (interacciones): K6 y K7.
- `AccesoPorRolTest` (Gateway): el detalle exige `REPORTES_CONSULTAR` y las tres consultas internas se deniegan.
