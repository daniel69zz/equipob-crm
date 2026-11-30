-- SCRUM-693 · Permiso para configurar la meta y el umbral de alerta de cada KPI (SCRUM-665). Lo tienen el
-- Gerente Comercial, que es quien fija los objetivos comerciales, y el Administrador de CRM. Se exige junto con
-- REPORTES_CONSULTAR, porque las metas viven bajo /api/segmentacion/reportes/kpis/metas.

INSERT INTO seguridad.permiso (codigo, descripcion) VALUES
    ('KPI_METAS_CONFIGURAR', 'Configurar la meta y el umbral de alerta de los KPIs');

INSERT INTO seguridad.rol_permiso (rol_id, permiso_id)
SELECT r.id, p.id
FROM seguridad.rol r CROSS JOIN seguridad.permiso p
WHERE r.codigo IN ('ADMINISTRADOR_CRM', 'GERENTE_COMERCIAL')
  AND p.codigo = 'KPI_METAS_CONFIGURAR';
