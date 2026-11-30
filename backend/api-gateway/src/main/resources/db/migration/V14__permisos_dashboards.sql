-- SCRUM-742 · Qué roles ven cada dashboard de KPIs (SCRUM-716). Cada dashboard es un permiso que el Administrador
-- de CRM asigna a cada rol en Administración › Roles, como los demás; se exige junto con REPORTES_CONSULTAR.
-- Detalle en docs/seguridad/dashboards-por-rol.md.

INSERT INTO seguridad.permiso (codigo, descripcion) VALUES
    ('DASHBOARD_CLIENTES', 'Ver el dashboard de clientes (activos, nuevos, retención y riesgo de abandono)'),
    ('DASHBOARD_COMERCIAL', 'Ver el dashboard comercial (ticket, valor por cliente, frecuencia y categorías)'),
    ('DASHBOARD_FIDELIZACION', 'Ver el dashboard de fidelización (redención, puntos por mes y niveles)'),
    ('DASHBOARD_ATENCION', 'Ver el dashboard de atención (CSAT, tiempo de resolución y carga por agente)');

-- Al desplegar nadie pierde acceso: cada rol que hoy consulta los reportes recibe los cuatro dashboards, y el
-- administrador los quita después a quien no le correspondan.
INSERT INTO seguridad.rol_permiso (rol_id, permiso_id)
SELECT rp.rol_id, d.id
FROM seguridad.rol_permiso rp
JOIN seguridad.permiso r ON r.id = rp.permiso_id AND r.codigo = 'REPORTES_CONSULTAR'
CROSS JOIN seguridad.permiso d
WHERE d.codigo IN ('DASHBOARD_CLIENTES', 'DASHBOARD_COMERCIAL', 'DASHBOARD_FIDELIZACION', 'DASHBOARD_ATENCION')
ON CONFLICT DO NOTHING;
