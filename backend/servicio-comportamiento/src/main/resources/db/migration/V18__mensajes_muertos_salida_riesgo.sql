-- SCRUM-725 · Mensajes muertos de la salida RIO-CRM-08 (SCRUM-712): el aviso que agota los intentos de publicación
-- queda en estado MUERTO con el motivo en ultimo_error y el publicador deja de intentarlo. El resultado del reproceso
-- que pide el administrador queda junto a quién lo pidió (criterio 4). Detalle en
-- docs/mensajeria/reintentos-mensajes-muertos.md.
ALTER TABLE comportamiento.salida_riesgo_abandono DROP CONSTRAINT salida_riesgo_abandono_estado_check;
ALTER TABLE comportamiento.salida_riesgo_abandono
    ADD CONSTRAINT salida_riesgo_abandono_estado_check
        CHECK (estado IN ('PENDIENTE', 'ERROR', 'MUERTO', 'PUBLICADO')),
    ADD COLUMN muerto_en TIMESTAMPTZ,
    ADD COLUMN resultado_reproceso VARCHAR(10) CHECK (resultado_reproceso IN ('PUBLICADO', 'ERROR', 'MUERTO')),
    ADD CHECK ((estado = 'MUERTO') = (muerto_en IS NOT NULL)),
    ADD CHECK (resultado_reproceso IS NULL OR reprocesado_en IS NOT NULL);

-- Cola de mensajes muertos para el panel de monitoreo.
CREATE INDEX idx_salida_riesgo_muerto ON comportamiento.salida_riesgo_abandono (muerto_en DESC)
    WHERE estado = 'MUERTO';
