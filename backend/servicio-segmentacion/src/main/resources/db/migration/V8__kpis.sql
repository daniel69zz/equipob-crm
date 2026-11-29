-- SCRUM-635 · Catálogo de KPIs y fotografía diaria de su valor (SCRUM-634).
-- Detalle en docs/segmentacion/kpis.md.

-- Los 7 KPIs del Sprint 4. sentido dice si el KPI mejora cuando SUBE o cuando BAJA, para que los dashboards
-- pinten la variación con el color correcto. La meta y los umbrales los configura SCRUM-665.
CREATE TABLE segmentacion.kpi_definicion (
    codigo   VARCHAR(4)   PRIMARY KEY CHECK (codigo ~ '^K[0-9]+$'),
    nombre   VARCHAR(80)  NOT NULL,
    formula  VARCHAR(250) NOT NULL,
    fuente   VARCHAR(40)  NOT NULL,
    unidad   VARCHAR(12)  NOT NULL CHECK (unidad IN ('PORCENTAJE', 'BOLIVIANOS', 'HORAS')),
    sentido  VARCHAR(5)   NOT NULL CHECK (sentido IN ('SUBE', 'BAJA')),
    orden    SMALLINT     NOT NULL UNIQUE CHECK (orden > 0)
);

INSERT INTO segmentacion.kpi_definicion (codigo, nombre, formula, fuente, unidad, sentido, orden) VALUES
    ('K1', 'Tasa de retención',
     'Clientes que compran en la ventana y en la anterior / clientes que compraron en la ventana anterior',
     'servicio-comportamiento', 'PORCENTAJE', 'SUBE', 1),
    ('K2', 'Riesgo de abandono',
     'Clientes activos en riesgo ALTO / clientes activos', 'servicio-comportamiento', 'PORCENTAJE', 'BAJA', 2),
    ('K3', 'Ticket promedio',
     'Monto de las compras vigentes de la ventana / cantidad de esas compras', 'servicio-comportamiento',
     'BOLIVIANOS', 'SUBE', 3),
    ('K4', 'Valor por cliente',
     'Valor acumulado vigente de la cartera / clientes con compras', 'servicio-comportamiento', 'BOLIVIANOS',
     'SUBE', 4),
    ('K5', 'Tasa de redención',
     'Puntos redimidos en la ventana / puntos emitidos en la ventana', 'servicio-fidelizacion', 'PORCENTAJE',
     'SUBE', 5),
    ('K6', 'Satisfacción (CSAT)',
     'Calificaciones de 4 y 5 en la ventana / total de calificaciones de la ventana', 'servicio-interacciones',
     'PORCENTAJE', 'SUBE', 6),
    ('K7', 'Tiempo de resolución',
     'Horas promedio entre el registro y el cierre de las consultas y reclamos cerrados en la ventana',
     'servicio-interacciones', 'HORAS', 'BAJA', 7);

-- Una fila por KPI y día cerrado. La clave (fecha, codigo) hace idempotente el proceso diario: si corre dos
-- veces el mismo día, la segunda reemplaza a la primera (criterio de aceptación 2).
-- Un KPI sin datos (denominador 0 o servicio caído) se guarda con valor NULL y su motivo, nunca como 0
-- (criterio de aceptación 3).
CREATE TABLE segmentacion.kpi_fotografia (
    fecha         DATE          NOT NULL,
    codigo        VARCHAR(4)    NOT NULL REFERENCES segmentacion.kpi_definicion (codigo),
    valor         NUMERIC(14,2),
    numerador     NUMERIC(16,2),
    denominador   NUMERIC(16,2),
    sin_datos     BOOLEAN       NOT NULL,
    motivo        VARCHAR(20)   CHECK (motivo IN ('SIN_DATOS', 'NO_DISPONIBLE', 'FUENTE_PENDIENTE')),
    ventana_desde TIMESTAMPTZ   NOT NULL,
    ventana_hasta TIMESTAMPTZ   NOT NULL CHECK (ventana_hasta > ventana_desde),
    calculado_en  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    PRIMARY KEY (fecha, codigo),
    CHECK (sin_datos = (valor IS NULL)),
    CHECK (sin_datos = (motivo IS NOT NULL))
);

-- La API devuelve la serie de cada KPI por rango de fechas.
CREATE INDEX idx_kpi_fotografia_codigo_fecha ON segmentacion.kpi_fotografia (codigo, fecha);

COMMENT ON TABLE segmentacion.kpi_definicion IS 'SCRUM-635. Catálogo de los KPIs del CRM (SCRUM-634).';
COMMENT ON TABLE segmentacion.kpi_fotografia IS
    'SCRUM-635. Valor diario de cada KPI; la escribe el proceso de las 01:00 (SCRUM-637).';
