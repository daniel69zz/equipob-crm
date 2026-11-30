# Dashboards por rol (SCRUM-716)

El Administrador de CRM define qué roles ven cada dashboard de KPIs, para que cada área vea solo los indicadores que le
corresponden. Diagramas en [dashboards-por-rol-diagramas.md](dashboards-por-rol-diagramas.md); permisos y rutas en la
[matriz de permisos](matriz-permisos.md).

## Diseño

Cada dashboard es un **permiso** del sistema de roles de siempre (`seguridad.permiso`, SCRUM-742), así que se asigna en
**Administración › Roles** marcando sus casillas, como cualquier otro permiso:

| Permiso | Dashboard | Ruta |
|---|---|---|
| `DASHBOARD_CLIENTES` | Clientes: activos, nuevos, retención y riesgo (SCRUM-661) | `/analisis/dashboard-clientes` |
| `DASHBOARD_COMERCIAL` | Comercial: ticket, valor por cliente, frecuencia y categorías (SCRUM-662) | `/analisis/dashboard-comercial` |
| `DASHBOARD_FIDELIZACION` | Fidelización: redención, puntos por mes y niveles (SCRUM-663) | `/analisis/dashboard-fidelizacion` |
| `DASHBOARD_ATENCION` | Atención: CSAT, tiempo de resolución y carga por agente (SCRUM-664) | `/analisis/dashboard-atencion` |

Un dashboard exige su permiso **y** `REPORTES_CONSULTAR`; exportarlo a PDF (SCRUM-667) exige además
`REPORTES_EXPORTAR`. La migración `V14__permisos_dashboards.sql` da los cuatro a cada rol que ya tenía
`REPORTES_CONSULTAR` (Administrador de CRM y Gerente Comercial), así que al desplegar nadie pierde acceso; después el
administrador quita a cada rol los que no le correspondan.

## Criterios de aceptación

1. **403 y fuera del menú.** Sin el permiso del dashboard:
   - el API Gateway responde `403` a `GET /api/segmentacion/reportes/dashboard-…` y a su exportación (SCRUM-743), y
     servicio-segmentacion lo vuelve a comprobar (`PermisoReportes`);
   - el menú no muestra el dashboard y la ruta lleva a «Acceso denegado» (SCRUM-744: el guard y el menú admiten varios
     permisos requeridos).
2. **Cambio al volver a iniciar sesión.** Los permisos viajan en el token que se emite al iniciar sesión: cuando el
   administrador cambia los de un rol, sus usuarios ven los dashboards actualizados en su próxima sesión.
3. **Auditoría.** Guardar el rol registra `ROL_ACTUALIZADO` con el usuario, la fecha y los permisos antes y después.

## Pruebas

- `AccesoPorRolTest` (Gateway): un gerente con solo `DASHBOARD_COMERCIAL` abre ese dashboard y recibe `403` en los
  otros tres y en la exportación de otro; el permiso de dashboard sin el de reportes no alcanza; una ruta de dashboard
  desconocida se deniega.
- `FiltrosDashboardsIntegracionTest` (segmentación): la misma regla en el servicio, también al exportar.
