-- SCRUM-699 · Alertas de KPIs en rojo (SCRUM-666). Detalle en docs/segmentacion/alertas-kpi.md.

-- Una alerta por cada vez que un KPI entra en rojo en el cálculo diario. Queda abierta mientras siga en rojo y se
-- cierra cuando vuelve a verde o amarillo; la clave única parcial impide una segunda alerta abierta del mismo KPI.
CREATE TABLE segmentacion.alerta_kpi (
    id                   BIGSERIAL     PRIMARY KEY,
    codigo               VARCHAR(4)    NOT NULL REFERENCES segmentacion.kpi_definicion (codigo),
    fecha                DATE          NOT NULL,
    valor                NUMERIC(14,2) NOT NULL,
    meta                 NUMERIC(14,2) NOT NULL,
    umbral_alerta        NUMERIC(14,2) NOT NULL,
    creada_en            TIMESTAMPTZ   NOT NULL DEFAULT now(),
    resuelta_en          TIMESTAMPTZ,
    resuelta_fecha       DATE,
    -- SCRUM-701: resultado del correo a los gerentes.
    correo_enviado_en    TIMESTAMPTZ,
    correo_destinatarios INTEGER       NOT NULL DEFAULT 0 CHECK (correo_destinatarios >= 0),
    correo_error         VARCHAR(500),
    CHECK ((resuelta_en IS NULL) = (resuelta_fecha IS NULL))
);
CREATE UNIQUE INDEX uq_alerta_kpi_abierta ON segmentacion.alerta_kpi (codigo) WHERE resuelta_en IS NULL;
CREATE INDEX idx_alerta_kpi_creada ON segmentacion.alerta_kpi (creada_en DESC);

-- SCRUM-702: quién marcó como leída cada alerta en la campana.
CREATE TABLE segmentacion.alerta_kpi_lectura (
    alerta_id BIGINT       NOT NULL REFERENCES segmentacion.alerta_kpi (id) ON DELETE CASCADE,
    usuario   VARCHAR(100) NOT NULL,
    leida_en  TIMESTAMPTZ  NOT NULL DEFAULT now(),
    PRIMARY KEY (alerta_id, usuario)
);

COMMENT ON TABLE segmentacion.alerta_kpi IS 'SCRUM-699. Alertas de KPIs en rojo tras el cálculo diario.';
