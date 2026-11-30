# Filtros y exportación de dashboards (SCRUM-667)

Aplica a Clientes (SCRUM-661), Comercial (SCRUM-662), Fidelización (SCRUM-663) y
Atención (SCRUM-664). El periodo y el segmento viajan en la URL, y el PDF se
genera con las mismas consultas del dashboard, reutilizando SCRUM-60.

## Uso y URL (SCRUM-706, SCRUM-707)

El componente compartido permite elegir Desde, Hasta y Segmento y pulsar
**Aplicar filtros**. Por defecto usa los últimos días cerrados de
`crm.kpis.ventana-dias` (30), en `crm.kpis.zona` (America/La_Paz), y todos los
segmentos. Los valores iniciales y el catálogo de segmentos vienen del servidor.

Ejemplo de enlace compartido:

```
/analisis/dashboard-comercial?desde=2026-11-01&hasta=2026-11-30&segmento=VIP
```

Cada usuario debe iniciar sesión y tener el permiso de consulta. El enlace no
otorga acceso ni transporta credenciales. Recargar o navegar atrás/adelante
restaura el filtro. Los enlaces al detalle de un KPI conservan periodo y segmento.
Los enlaces antiguos con `fecha` siguen funcionando y se normalizan al rango.

El formulario es un borrador hasta aplicar los cambios; la leyenda «Filtro
aplicado» indica el alcance de los datos y de la descarga. Un inicio posterior
al fin, fechas incompletas o un rango superior a 366 días muestran un error y
no consultan el dashboard. La API valida los mismos límites antes de llamar a
las fuentes. Una nueva consulta cancela la anterior para evitar datos atrasados.

## API y alcance (SCRUM-705)

Las cuatro rutas aceptan `desde` y `hasta` como fechas inclusivas, más `segmento`
opcional. Internamente se consultan instantes desde las 00:00 del primer día
hasta las 00:00 del día siguiente al último, en la zona del CRM:

- `GET /api/segmentacion/reportes/dashboard-clientes`
- `GET /api/segmentacion/reportes/dashboard-comercial`
- `GET /api/segmentacion/reportes/dashboard-fidelizacion`
- `GET /api/segmentacion/reportes/dashboard-atencion`

`GET /api/segmentacion/reportes/dashboard-filtros` devuelve `desde`, `hasta` y
`segmentos` para inicializar el formulario. Las consultas antiguas sin el nuevo
rango conservan el comportamiento de `fecha` de cada historia.

Segmentación resuelve los miembros actuales una sola vez por dashboard. Envía
el mismo conjunto de números internos del CRM a las consultas de los otros
dominios mediante POST en las rutas internas existentes. El cuerpo
`{"clientes":null}` significa toda la cartera; `{"clientes":[]}` significa que
no hay clientes. Un segmento sin miembros nunca se convierte en toda la cartera.
El cuerpo evita el límite de longitud de una URL; las consultas parametrizadas
usan un único JSON de identificadores en lugar de un parámetro por cliente.
Ningún dominio lee las tablas de otro para resolver el filtro.

Todas las tarjetas se recalculan, incluida su comparación con el periodo
inmediatamente anterior de igual duración. Los gráficos mensuales se limitan
al periodo seleccionado, incluidos sus meses parciales:

- **Clientes:** activos al cierre (con la regla de inactividad vigente), nuevos
  por primera compra, retención K1 calculada para el grupo y el rango, y riesgo
  K2 del último estado disponible entre quienes compraron en el periodo. La
  tendencia de retención se recalcula por mes; no se filtran fotografías globales
  como si fueran fotografías del segmento.
- **Comercial:** compras y frecuencia del periodo, categorías netas de devoluciones,
  clientes de mayor valor y compras anuladas excluidas. K4 conserva su definición
  de valor acumulado hasta el cierre; no pasa a ser un indicador distinto por
  cambiar la fecha inicial.
- **Fidelización:** movimientos y tasa del periodo, sus meses, ajustes separados
  de emisión/redención y niveles actuales de los clientes con movimientos en el
  periodo. Un cliente sin nivel sigue identificado aparte.
- **Atención:** CSAT según fecha de calificación, resolución según fecha de cierre
  y carga de las interacciones registradas en el periodo que siguen abiertas o
  en proceso, por agente y tipo.

El segmento, el riesgo y el nivel son estados actuales, no una reconstrucción
histórica. Esto se indica en la pantalla y el PDF. Desde la tarjeta de riesgo,
el detalle incluye `soloClientesDelPeriodo=true`, para que su numerador use la
misma población; el detalle anterior de SCRUM-714 conserva su comportamiento
cuando no se pide ese alcance.

Una fuente no disponible conserva la indicación de falta de datos. No se mezcla
su resultado global con un resultado filtrado. Cada consulta filtrada registra
periodo y segmento en la auditoría del dashboard correspondiente.

## PDF y auditoría (SCRUM-708)

Las cuatro rutas tienen `GET /dashboard-{tipo}/exportar`, bajo
`/api/segmentacion/reportes`, con los mismos parámetros. Devuelven un adjunto
`application/pdf`, nombre con el tipo y el periodo, y `Cache-Control: no-store`.

Segmentación ejecuta `ConsultaDashboards`, convierte el resultado en un modelo
interno de indicadores, gráficos y tablas, y pide el PDF a Comportamiento por
`POST /api/comportamiento/reportes/dashboard-pdf`. Ese generador reutiliza
`DocumentoPdf` de SCRUM-60: A4, encabezado con filtros, tablas, usuario, fecha y
página. Los gráficos son vectoriales: línea de retención, barras de categorías,
puntos apilados por mes, distribución por nivel y carga apilada por agente/tipo.
Las tablas de valores acompañan a los gráficos; las listas largas se paginan.

No se acepta un gráfico, HTML o cifras enviados por el navegador. El PDF se
recalcula al descargarlo y lleva la fecha de generación; si llegan eventos entre
la consulta y la descarga, puede reflejar esa actualización del mismo alcance.

Antes de entregar el archivo se inserta `REPORTE_EXPORTADO` en `auditoria.evento`,
con entidad `REPORTE`, ID `DASHBOARD_{TIPO}`, usuario, formato PDF, nombre, bytes,
periodo y segmento. Si falla el generador o la auditoría no se entrega el archivo;
una generación fallida no se registra como una exportación realizada.

Consulta exige `REPORTES_CONSULTAR`. Exportación exige además `REPORTES_EXPORTAR`,
tanto en Gateway como en Segmentación. El generador y las consultas internas
siguen denegados por el Gateway, incluidos sus métodos POST. El botón solo se
muestra con permiso y se habilita al terminar una consulta válida.

## Despliegue y verificación (SCRUM-709)

No hay migraciones ni variables nuevas. Publicar juntos Gateway, Segmentación,
Comportamiento, Fidelización, Interacciones y frontend, mediante el workflow
existente, para que las consultas internas admitan el nuevo alcance.

Pruebas automatizadas:

- PostgreSQL: las cuatro consultas, periodo anterior, miembros del segmento,
  grupo vacío, límites de fecha, acumulados, categorías, movimientos, niveles,
  satisfacción, resolución y carga.
- Exportación: modelo de los cuatro dashboards, filtro auditado, permisos,
  generación fallida sin auditoría de éxito, PDF real con gráficos y paginación.
- Navegador: filtros compartidos, recarga, atrás/adelante, enlaces al detalle,
  periodos inválidos sin peticiones, descarga en los cuatro dashboards y ausencia
  del botón sin permiso de exportación.

```sh
mvn -f backend/servicio-segmentacion/pom.xml test
mvn -f backend/servicio-comportamiento/pom.xml test
mvn -f backend/servicio-fidelizacion/pom.xml test
mvn -f backend/servicio-interacciones/pom.xml test
mvn -f backend/api-gateway/pom.xml test
cd frontend/crm-web
npm run build
E2E_URL=http://127.0.0.1:14367 npx playwright test e2e/scrum667.spec.ts
```

El frontend de la prueba de navegador se levanta con `npm start -- --port 14367`;
esa suite controla la API y no consume datos de producción. Las pruebas del PDF
guardan muestras bajo `backend/servicio-comportamiento/target/evidencias/` para
inspección visual; no se versionan esos resultados de pruebas.

Los [diagramas de clases y secuencia](dashboards-filtros-exportacion-diagramas.md)
acompañan al código. Adjuntarlos a Jira, la revisión por un par y el merge son
pasos de cierre separados de la creación del PR.
