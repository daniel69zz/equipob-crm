-- SCRUM-729 · Monitoreo de la integración RIO-CRM-08 (SCRUM-713): quién pidió el último reproceso de un aviso con
-- error y cuándo. Detalle en docs/mensajeria/monitoreo-integracion.md.
ALTER TABLE comportamiento.salida_riesgo_abandono
    ADD COLUMN reprocesado_por VARCHAR(100),
    ADD COLUMN reprocesado_en  TIMESTAMPTZ,
    ADD CHECK ((reprocesado_por IS NULL) = (reprocesado_en IS NULL));

-- Conteos por día de creación del aviso.
CREATE INDEX idx_salida_riesgo_creado ON comportamiento.salida_riesgo_abandono (creado_en);
