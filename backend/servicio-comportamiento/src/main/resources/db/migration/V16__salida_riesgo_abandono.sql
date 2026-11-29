-- SCRUM-654: salida transaccional de RIO-CRM-08, independiente de la disponibilidad de Pub/Sub.
CREATE TABLE comportamiento.salida_riesgo_abandono (
    secuencia BIGSERIAL PRIMARY KEY,
    id_evento UUID NOT NULL UNIQUE,
    cliente_id BIGINT NOT NULL,
    contenido JSONB NOT NULL,
    estado VARCHAR(10) NOT NULL DEFAULT 'PENDIENTE'
        CHECK (estado IN ('PENDIENTE', 'ERROR', 'PUBLICADO')),
    intentos INTEGER NOT NULL DEFAULT 0 CHECK (intentos >= 0),
    proximo_intento TIMESTAMPTZ NOT NULL DEFAULT now(),
    contextualizado_en TIMESTAMPTZ,
    publicado_en TIMESTAMPTZ,
    id_mensaje VARCHAR(200),
    ultimo_error VARCHAR(1000),
    creado_en TIMESTAMPTZ NOT NULL DEFAULT now(),
    CHECK ((estado = 'PUBLICADO') = (publicado_en IS NOT NULL)),
    CHECK (estado <> 'PUBLICADO' OR id_mensaje IS NOT NULL)
);
CREATE INDEX idx_salida_riesgo_pendiente
    ON comportamiento.salida_riesgo_abandono (proximo_intento, secuencia)
    WHERE publicado_en IS NULL;
CREATE INDEX idx_salida_riesgo_cliente
    ON comportamiento.salida_riesgo_abandono (cliente_id, secuencia);
CREATE INDEX idx_salida_riesgo_estado
    ON comportamiento.salida_riesgo_abandono (estado, secuencia DESC);
