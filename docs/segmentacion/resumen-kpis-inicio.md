# Resumen de KPIs en el inicio (SCRUM-756)

El inicio presenta una tarjeta por cada uno de los siete KPIs para los usuarios con `REPORTES_CONSULTAR`. Reutiliza `GET /api/segmentacion/reportes/kpis` y `TarjetaKpiComponent`: valor más reciente de los últimos 30 días cerrados, unidad, fecha y semáforo calculado con las metas vigentes. El cero se muestra como valor; sin meta o sin datos se conserva el gris y su explicación.

Toda la tarjeta enlaza al detalle de clientes de SCRUM-714, incluidos los indicadores en rojo. El enlace conserva el periodo consultado y admite navegación por teclado. Sin permiso no se crea el componente ni se consulta el API. Los errores tienen reintento y no impiden usar los demás módulos ni el resumen de eventos existente.

## Verificación (SCRUM-759)

Desde `frontend/crm-web`, con el servidor Angular iniciado y `E2E_URL` apuntando a él:

```powershell
npm run build
npx playwright test e2e/scrum756.spec.ts
```

Las pruebas usan respuestas controladas del API y cubren los siete indicadores, los cuatro colores, cero, ausencia de meta/datos, navegación por teclado con periodo, permisos sin consultas, recuperación de un fallo y ancho móvil de 390 px. No requieren datos del entorno compartido.

Los [diagramas de clases y secuencia](resumen-kpis-inicio-diagramas.md) corresponden a SCRUM-760. La revisión, el merge y adjuntar los diagramas en Jira forman parte del cierre del equipo.
