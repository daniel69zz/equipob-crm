-- SCRUM-645 · Calificaciones post-compra que llegan de Marketplace y Ventas por RIO-CRM-07 (SCRUM-643).
-- Contrato en docs/contratos-eventos/RIO-CRM-07-calificacion-compra.md y detalle en
-- docs/interacciones/calificaciones-compra.md.

-- Bitácora de ingesta: una fila por cada entrega del evento, con su resultado. Guarda el mensaje original
-- para poder revisarlo o reprocesarlo aunque no sea un JSON válido.
CREATE TABLE interacciones.evento_calificacion (
    id            BIGSERIAL    PRIMARY KEY,
    id_evento     VARCHAR(64),
    id_compra     VARCHAR(64),
    contenido     TEXT         NOT NULL,
    estado        VARCHAR(12)  NOT NULL CHECK (estado IN ('RECIBIDO', 'PROCESADO', 'FALLIDO', 'DESCARTADO')),
    causa         VARCHAR(500),
    recibido_en   TIMESTAMPTZ  NOT NULL DEFAULT now(),
    procesado_en  TIMESTAMPTZ,
    CHECK ((estado IN ('FALLIDO', 'DESCARTADO')) = (causa IS NOT NULL))
);

-- La idempotencia busca si el idEvento ya se procesó.
CREATE INDEX idx_evento_calificacion_id_evento ON interacciones.evento_calificacion (id_evento);

-- Una calificación por compra: la clave única hace imposible duplicarla aunque lleguen dos eventos distintos.
CREATE TABLE interacciones.calificacion_compra (
    id                     BIGSERIAL    PRIMARY KEY,
    id_compra_origen       VARCHAR(64)  NOT NULL UNIQUE,
    id_cliente_origen      VARCHAR(64)  NOT NULL,
    cliente_id             BIGINT       NOT NULL CHECK (cliente_id > 0),
    puntaje                SMALLINT     NOT NULL CHECK (puntaje BETWEEN 1 AND 5),
    comentario             VARCHAR(500),
    calificada_en          TIMESTAMPTZ  NOT NULL,
    id_evento_calificacion BIGINT       NOT NULL REFERENCES interacciones.evento_calificacion (id),
    -- Reclamo creado automáticamente por una calificación de 1 o 2.
    interaccion_id         BIGINT       REFERENCES interacciones.interaccion (id),
    registrada_en          TIMESTAMPTZ  NOT NULL DEFAULT now(),
    CHECK (interaccion_id IS NULL OR puntaje <= 2)
);

-- Ficha del cliente: su última calificación primero. KPI K6: calificaciones de una ventana.
CREATE INDEX idx_calificacion_compra_cliente ON interacciones.calificacion_compra (cliente_id, calificada_en DESC);
CREATE INDEX idx_calificacion_compra_fecha ON interacciones.calificacion_compra (calificada_en);

COMMENT ON TABLE interacciones.evento_calificacion IS 'SCRUM-645. Bitácora de los eventos RIO-CRM-07 recibidos.';
COMMENT ON TABLE interacciones.calificacion_compra IS 'SCRUM-645. Calificación post-compra de 1 a 5 de cada compra.';
