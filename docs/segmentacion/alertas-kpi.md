# Alertas de KPIs en rojo (SCRUM-666)

El Gerente Comercial recibe una alerta cuando un KPI queda en rojo, para actuar antes del siguiente cierre. Usa las
metas, los umbrales y el semáforo de SCRUM-665 ([kpis.md](kpis.md)). Diagramas en
[alertas-kpi-diagramas.md](alertas-kpi-diagramas.md).

## Criterios de aceptación

1. **Alerta al pasar a rojo.** Al terminar el cálculo diario (01:00, `ProcesoDiarioKpis`) se evalúa el semáforo de
   cada KPI con su meta y su umbral. Un KPI en rojo sin alerta abierta crea una en `segmentacion.alerta_kpi` con el
   KPI, el día, el valor, la meta y el umbral.
2. **Sin duplicados.** Mientras el KPI siga en rojo no se crea otra, aunque el cálculo del día se repita: el índice
   único parcial `uq_alerta_kpi_abierta` admite una sola alerta abierta por KPI. Cuando el KPI vuelve a verde o
   amarillo, la alerta se cierra (`resuelta_en`, `resuelta_fecha`); si después vuelve a rojo, hay una nueva. Un KPI en
   gris (sin meta o sin datos) no abre ni cierra alertas.
3. **Campana.** Quien tiene `REPORTES_CONSULTAR` ve en la cabecera del CRM la campana de alertas con cuántas le faltan
   leer. Al abrirla ve las últimas alertas (KPI, valor, meta, día y si sigue en rojo) y marca cada una como leída. La
   lectura es de cada usuario (`segmentacion.alerta_kpi_lectura`).
4. **Correo a los gerentes.** Cada alerta nueva se envía por correo, en copia oculta, a los usuarios activos con rol
   `GERENTE_COMERCIAL` que tienen correo. El correo de cada usuario lo carga el administrador en **Administración ›
   Usuarios** (`PUT /api/admin/usuarios/{id}/correo`, SCRUM-701). El resultado queda en la alerta
   (`correo_enviado_en`, `correo_destinatarios`, `correo_error`): si el servidor de correo falla o no hay gerentes con
   correo, la alerta se crea igual y se ve en la campana.

## API

Bajo `/api/segmentacion/reportes/**`, con `REPORTES_CONSULTAR`:

| Método y ruta | Respuesta |
|---|---|
| `GET /api/segmentacion/reportes/alertas-kpi?limite=20&soloNoLeidas=false` | Últimas alertas con `abierta` (sigue en rojo) y `leidaEn` del usuario |
| `GET /api/segmentacion/reportes/alertas-kpi/no-leidas` | `{ "cantidad": 1 }` |
| `POST /api/segmentacion/reportes/alertas-kpi/{id}/leida` | `204`; repetirlo no cambia la primera lectura. `404` si no existe |

En el Gateway, el `POST` de leída es la única escritura permitida bajo los reportes además de las metas.

## Correo (SCRUM-701)

| Variable | Por defecto | Uso |
|---|---|---|
| `SMTP_HOST` / `SMTP_PUERTO` | `localhost` / `1025` | Servidor SMTP. Con Docker, el `mailpit` del `docker-compose.yml`, cuya bandeja se ve en http://localhost:8025 |
| `SMTP_USUARIO` / `SMTP_PASSWORD` | vacíos | Credenciales del servidor real |
| `ALERTAS_CORREO_REMITENTE` | `crm@maxiconecta.bo` | Remitente |
| `CRM_URL` | `http://localhost:4200` | Enlace a los indicadores en el cuerpo del correo |

El chequeo de salud del correo de Actuator está apagado: un SMTP caído no deja al servicio fuera de servicio.

## Pruebas

- `AlertasKpiIntegracionTest` (segmentación), con PostgreSQL real, las metas iniciales y el cálculo diario: alerta con
  valor y meta (criterio 1), sin otra al recalcular ni al día siguiente en rojo, cierre en amarillo y nueva alerta
  (criterio 2), campana y lectura por usuario (criterio 3), correo solo a los gerentes activos con correo, fallo del
  SMTP y sin gerentes con correo (criterio 4).
- `AccesoPorRolTest` (Gateway): la campana y marcar como leída exigen `REPORTES_CONSULTAR`; otras escrituras bajo los
  reportes siguen denegadas; el correo de un usuario lo cambia solo el administrador y debe ser válido.
