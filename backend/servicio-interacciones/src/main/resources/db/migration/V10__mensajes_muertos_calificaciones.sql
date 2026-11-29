-- SCRUM-725 · Cola de mensajes muertos de RIO-CRM-07 (SCRUM-712): la entrega que el CRM ya no reintenta (evento
-- inválido o con los intentos agotados) queda marcada con la hora en que pasó al respaldo; su motivo es la causa.
-- Detalle en docs/mensajeria/reintentos-mensajes-muertos.md.
ALTER TABLE interacciones.evento_calificacion
    ADD COLUMN muerto_en TIMESTAMPTZ,
    ADD CHECK (muerto_en IS NULL OR estado = 'FALLIDO');

-- Las entregas rechazadas por inválidas antes de esta migración ya habían pasado al respaldo.
UPDATE interacciones.evento_calificacion SET muerto_en = coalesce(procesado_en, recibido_en)
WHERE estado = 'FALLIDO' AND causa NOT LIKE 'Error transitorio%';

-- Intentos de cada evento: las entregas del mismo idEvento.
CREATE INDEX idx_evento_calificacion_intentos ON interacciones.evento_calificacion (id_evento, id);
