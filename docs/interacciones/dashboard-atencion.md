# Dashboard de atención (SCRUM-664)

Dashboard del Supervisor de Atención para equilibrar la carga y mejorar la atención: satisfacción (CSAT, K6), tiempo
promedio de resolución (K7) e interacciones abiertas por agente y por tipo. Pantalla **Análisis › Dashboard de
atención** (`/analisis/dashboard-atencion`), con `REPORTES_CONSULTAR`. Las fórmulas de K6 y K7 están en
[../segmentacion/kpis.md](../segmentacion/kpis.md) y los diagramas en
[dashboard-atencion-diagramas.md](dashboard-atencion-diagramas.md).

## Criterios de aceptación

1. **CSAT.** Porcentaje de calificaciones de 4 y 5 entre las calificaciones post-compra RIO-CRM-07
   ([calificaciones-compra.md](calificaciones-compra.md)) recibidas en el periodo.
2. **Tiempo promedio de resolución** en horas: de las consultas y reclamos cerrados en el periodo, horas desde el
   registro hasta el cierre, en promedio. Las notas no cuentan.
3. **Carga por agente y por tipo.** Las consultas y reclamos abiertos o en proceso hoy, por agente responsable, en
   barras apiladas (consultas abiertas, reclamos abiertos y en proceso), del agente más cargado al menos y las no
   asignadas al final.
4. **Reclamos por calificación baja.** El reclamo que crea una calificación de 1 o 2 (SCRUM-647) es una interacción
   como las demás: al cerrarse cuenta en el tiempo de resolución. La tarjeta dice cuántos de los cerrados fueron.

El periodo son los 30 días (`crm.kpis.ventana-dias`) que cierran en la fecha elegida (por defecto, ayer), frente a
los 30 anteriores. Sin calificaciones o sin cerradas, la tarjeta muestra «Sin datos». La carga es la de hoy, sin
periodo anterior.

## Indicadores

| Tarjeta | Fórmula | Mejor si |
|---|---|---|
| Satisfacción (CSAT, K6) | Calificaciones de 4 y 5 × 100 ÷ calificaciones del periodo | Sube |
| Tiempo promedio de resolución (K7) | Horas de resolución ÷ consultas y reclamos cerrados del periodo | Baja |
| Interacciones abiertas | Consultas y reclamos abiertos o en proceso hoy | — |

## API

`GET /api/segmentacion/reportes/dashboard-atencion?fecha=AAAA-MM-DD`, con `REPORTES_CONSULTAR`. Cada consulta queda
en la auditoría (`DASHBOARD_ATENCION_CONSULTADO`).

```json
{
  "fecha": "2026-11-28",
  "periodo": { "desde": "2026-10-30", "hasta": "2026-11-28" },
  "periodoAnterior": { "desde": "2026-09-30", "hasta": "2026-10-29" },
  "disponible": true,
  "tarjetas": [
    { "codigo": "K6", "nombre": "Satisfacción (CSAT)", "unidad": "PORCENTAJE", "sentido": "SUBE", "valor": 80.00,
      "anterior": 60.00, "variacion": 20.00, "variacionPorcentual": 33.33, "tendencia": "MEJORA", "cantidad": 10, "motivo": null },
    { "codigo": "K7", "nombre": "Tiempo promedio de resolución", "unidad": "HORAS", "sentido": "BAJA", "valor": 10.00,
      "anterior": 15.00, "variacion": -5.00, "variacionPorcentual": -33.33, "tendencia": "MEJORA", "cantidad": 4, "motivo": null }
  ],
  "carga": [
    { "agente": "agente.ana", "asignado": true, "total": 3,
      "porTipo": [ { "tipo": "CONSULTA", "abiertas": 1, "enProceso": 0 }, { "tipo": "RECLAMO", "abiertas": 1, "enProceso": 1 } ] }
  ],
  "reclamosPorCalificacion": 1
}
```

`GET /api/interacciones/reportes/dashboard-atencion?desde=&hasta=` es la consulta interna de servicio-interacciones;
el Gateway deniega `/api/interacciones/reportes/**` a los usuarios.

## Pruebas

- `DashboardAtencionIntegracionTest` (interacciones): calificaciones recibidas por la ingesta, consultas y reclamos
  cerrados dentro y fuera del periodo, notas fuera, reclamo por calificación baja contado, carga por agente y tipo.
- `DashboardAtencionIntegracionTest` (segmentación): CSAT y resolución con su variación, carga ordenada, «sin datos»,
  interacciones no disponible, `403` y auditoría.
- `AccesoPorRolTest` (Gateway): el dashboard exige `REPORTES_CONSULTAR` (el Agente no lo tiene) y la consulta
  interna se deniega.
