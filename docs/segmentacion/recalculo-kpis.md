# Recálculo de un día de KPIs (SCRUM-757)

El Administrador de CRM puede recalcular un día desde **Análisis → Metas de los KPIs → Recalcular KPIs de un día**. La fecha sugerida es ayer según `crm.kpis.zona` (por defecto `America/La_Paz`), incluso si el navegador está en otro huso horario. Puede elegir desde hace 366 días hasta hoy, ambos inclusive.

## Contrato (SCRUM-761 y SCRUM-762)

- `GET /api/segmentacion/reportes/kpis/recalculo`: devuelve `desde`, `hasta` y `sugerida` en formato `YYYY-MM-DD` para el calendario.
- `POST /api/segmentacion/reportes/kpis/recalculo`, cuerpo `{"fecha":"2026-11-28"}`: devuelve la fecha, `kpisCalculados` (7), `kpisCambiados` y `codigosCambiados`.
- Ambos requieren identidad del Gateway, rol `ADMINISTRADOR_CRM`, `REPORTES_CONSULTAR` y `KPI_METAS_CONFIGURAR`. El Gateway y segmentación comprueban el acceso; el formulario también se oculta para otros perfiles. Se reutilizan los permisos existentes, sin modificar el acceso del gerente a las metas.
- Fecha ausente, inválida, futura o anterior a hace 366 días: `400`, sin consultar las fuentes ni calcular. Sin identidad: `401`; sin rol o permisos: `403`.

El recálculo reutiliza `ProcesoDiarioKpis.calcularDia`: consulta las mismas fuentes, fórmulas y ventana que el proceso nocturno. Reemplaza por `(fecha, codigo)` las siete fotografías mediante el UPSERT existente, sin tocar otros días. Si una fuente sigue sin responder, se conserva el comportamiento de SCRUM-634: sus indicadores quedan `NO_DISPONIBLE`; el resumen de respuesta indica cálculo completado y no implica disponibilidad de todas las fuentes.

Se comparan valor, numerador, denominador, motivo y ventana con la fotografía anterior. Crear un indicador cuenta como cambio. Las escalas decimales, las representaciones de zona horaria y `calculado_en` no crean cambios ficticios: repetir con las mismas fuentes produce `kpisCambiados: 0`.

## Consistencia, alertas y auditoría

El proceso nocturno y el manual toman el mismo bloqueo transaccional de PostgreSQL para la fecha antes de calcular. Las solicitudes concurrentes del mismo día se ejecutan en orden; la segunda compara contra el resultado confirmado de la primera.

Las fotografías, la evaluación de alertas de SCRUM-666 y el evento `KPIS_RECALCULADOS` se confirman en una sola transacción. El evento registra `usuario`, entidad `KPI_FOTOGRAFIA`, `entidad_id` igual al día, y detalle con `fecha`, `kpisCalculados`, `kpisCambiados` y `codigosCambiados`. La fecha de ejecución queda en `ocurrido_en`. Si falla la auditoría se revierten las fotografías y las alertas. Los correos de nuevas alertas se envían después de confirmar, y su estado se guarda en una transacción propia; un rollback no envía avisos.

Se mantiene la regla existente de alertas: rojo abre una alerta si no hay otra abierta del KPI, verde/amarillo cierra la abierta y gris no la cambia. Recalcular una fecha histórica reevalúa las alertas con esa fotografía y las metas vigentes. No reconstruye las metas ni el historial completo de alertas de los días intermedios.

Al completar, el formulario muestra el número y códigos de los indicadores cambiados y actualiza las tarjetas de semáforo de las metas. Durante la solicitud bloquea los controles para evitar envíos repetidos; un fallo permite reintentar. Las tarjetas mantienen su periodo habitual de los últimos 30 días cerrados, por lo que una corrección más antigua se consulta en la pantalla de indicadores usando su fecha.

## Verificación (SCRUM-763)

Con Docker iniciado:

```powershell
mvn -f backend/servicio-segmentacion/pom.xml -Dspring.test.context.cache.maxSize=1 test
mvn -f backend/api-gateway/pom.xml test
```

Desde `frontend/crm-web`, con Angular iniciado y `E2E_URL` apuntando al servidor:

```powershell
npm run build
npx playwright test e2e/scrum757.spec.ts
```

`RecalculoKpisIntegracionTest` usa PostgreSQL real y fuentes, correo y reloj controlados: recuperación de una fuente caída, fotografías sin duplicados, días ajenos intactos, repetición con cero cambios, límites inclusivos y zona del negocio, fechas inválidas sin cálculo, permisos, reevaluación/cierre de alertas, rollback sin correos, concurrencia y proceso nocturno. Las pruebas del Gateway cubren el rol, ambos permisos y los métodos permitidos. Las diez pruebas de navegador cubren el formulario, sus resultados, permisos, errores, reintentos, bloqueo durante el cálculo y móvil.

Los [diagramas de clases y secuencia](recalculo-kpis-diagramas.md) corresponden a SCRUM-764. La revisión, el merge y adjuntar los diagramas en Jira quedan para el cierre del equipo.
