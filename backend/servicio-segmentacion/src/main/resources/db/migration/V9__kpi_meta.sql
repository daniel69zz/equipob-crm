-- SCRUM-692 · Meta y umbral de alerta de cada KPI (SCRUM-665). Detalle en docs/segmentacion/kpis.md.
--
-- Una fila por KPI con meta. Un KPI sin fila no tiene meta y el dashboard lo muestra en gris, sin semáforo
-- (criterio de aceptación 4). Cada cambio queda además en la auditoría compartida (auditoria.evento) con el
-- usuario, la fecha y los valores anterior y nuevo (criterio de aceptación 1).
CREATE TABLE segmentacion.kpi_meta (
    codigo          VARCHAR(4)    PRIMARY KEY REFERENCES segmentacion.kpi_definicion (codigo),
    meta            NUMERIC(14,2) NOT NULL CHECK (meta >= 0),
    umbral_alerta   NUMERIC(14,2) NOT NULL CHECK (umbral_alerta >= 0),
    version         INTEGER       NOT NULL DEFAULT 1 CHECK (version > 0),
    actualizado_por VARCHAR(120)  NOT NULL,
    actualizado_en  TIMESTAMPTZ   NOT NULL DEFAULT now(),
    CHECK (meta <> umbral_alerta)
);

-- Coherencia del umbral con el sentido del KPI (criterio de aceptación 2), también en la base: en un KPI que
-- mejora al subir la alerta va por debajo de la meta, y en uno que mejora al bajar, por encima. Los porcentajes
-- no pasan de 100. El servicio lo valida antes con un mensaje claro; esto protege de escrituras directas.
CREATE FUNCTION segmentacion.validar_kpi_meta() RETURNS trigger AS $$
DECLARE
    definicion segmentacion.kpi_definicion%ROWTYPE;
BEGIN
    SELECT * INTO definicion FROM segmentacion.kpi_definicion WHERE codigo = NEW.codigo;
    IF definicion.sentido = 'SUBE' AND NEW.umbral_alerta >= NEW.meta THEN
        RAISE EXCEPTION 'El umbral de alerta de % debe ser menor que la meta', NEW.codigo USING ERRCODE = 'check_violation';
    END IF;
    IF definicion.sentido = 'BAJA' AND NEW.umbral_alerta <= NEW.meta THEN
        RAISE EXCEPTION 'El umbral de alerta de % debe ser mayor que la meta', NEW.codigo USING ERRCODE = 'check_violation';
    END IF;
    IF definicion.unidad = 'PORCENTAJE' AND (NEW.meta > 100 OR NEW.umbral_alerta > 100) THEN
        RAISE EXCEPTION 'La meta y el umbral de % no pueden pasar de 100 %%', NEW.codigo USING ERRCODE = 'check_violation';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_kpi_meta_coherente
    BEFORE INSERT OR UPDATE ON segmentacion.kpi_meta
    FOR EACH ROW EXECUTE FUNCTION segmentacion.validar_kpi_meta();

-- Metas y umbrales iniciales del Sprint 4 (Sprint4_KPIs_Dashboards_CRM.pptx, docs/segmentacion/kpis.md).
INSERT INTO segmentacion.kpi_meta (codigo, meta, umbral_alerta, actualizado_por) VALUES
    ('K1',   60.00,   50.00, 'sistema'),
    ('K2',   15.00,   20.00, 'sistema'),
    ('K3',  350.00,  300.00, 'sistema'),
    ('K4', 2500.00, 2000.00, 'sistema'),
    ('K5',   25.00,   15.00, 'sistema'),
    ('K6',   80.00,   70.00, 'sistema'),
    ('K7',   48.00,   72.00, 'sistema');

COMMENT ON TABLE segmentacion.kpi_meta IS
    'SCRUM-692. Meta y umbral de alerta de cada KPI para el semáforo de los dashboards (SCRUM-665).';
COMMENT ON COLUMN segmentacion.kpi_meta.umbral_alerta IS
    'Por debajo (SUBE) o por encima (BAJA) de este valor el KPI está en rojo; entre el umbral y la meta, en amarillo.';
