-- SCRUM-729 · Monitoreo de la integración RIO-CRM-07 (SCRUM-713): el panel cuenta las entregas del día por estado
-- y el administrador puede reprocesar una entrega fallida. Detalle en docs/mensajeria/monitoreo-integracion.md.

-- El reproceso es una entrega nueva que apunta a la fallida y guarda quién lo pidió; la fallida deja de estar
-- pendiente aunque el reproceso vuelva a fallar, porque entonces la pendiente es la nueva.
ALTER TABLE interacciones.evento_calificacion
    ADD COLUMN reproceso_de    BIGINT       REFERENCES interacciones.evento_calificacion (id),
    ADD COLUMN reprocesado_por VARCHAR(100),
    ADD CHECK ((reproceso_de IS NULL) = (reprocesado_por IS NULL));

-- Conteos por día y última recepción (advertencia de 24 horas sin eventos).
CREATE INDEX idx_evento_calificacion_recibido ON interacciones.evento_calificacion (recibido_en);
CREATE INDEX idx_evento_calificacion_reproceso ON interacciones.evento_calificacion (reproceso_de)
    WHERE reproceso_de IS NOT NULL;
