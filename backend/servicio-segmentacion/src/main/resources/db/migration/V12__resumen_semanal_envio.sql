-- SCRUM-747 · Envíos del resumen semanal de KPIs (SCRUM-717). Detalle en docs/segmentacion/resumen-semanal-kpis.md.
--
-- Una fila por semana y suscriptor: la clave primaria impide un segundo envío del mismo resumen al mismo usuario
-- (criterio de aceptación 3). Antes de enviar, el proceso «reclama» la fila (ENVIANDO) y lo confirma en la base; solo
-- después llama al servidor de correo. Un reintento vuelve a enviar solo las filas en ERROR o las que quedaron en
-- ENVIANDO más de 15 minutos (el proceso se cayó a la mitad); nunca las ENVIADO.
CREATE TABLE segmentacion.resumen_kpi_envio (
    -- Lunes en que se envía el resumen de la semana que acaba de cerrar (lunes a domingo anteriores).
    semana       DATE         NOT NULL CHECK (EXTRACT(ISODOW FROM semana) = 1),
    usuario      VARCHAR(100) NOT NULL,
    correo       VARCHAR(150) NOT NULL,
    estado       VARCHAR(10)  NOT NULL CHECK (estado IN ('ENVIANDO', 'ENVIADO', 'ERROR')),
    intentos     INTEGER      NOT NULL DEFAULT 1 CHECK (intentos > 0),
    reclamado_en TIMESTAMPTZ  NOT NULL DEFAULT now(),
    enviado_en   TIMESTAMPTZ,
    error        VARCHAR(500),
    PRIMARY KEY (semana, usuario),
    CHECK ((estado = 'ENVIADO') = (enviado_en IS NOT NULL))
);

COMMENT ON TABLE segmentacion.resumen_kpi_envio IS
    'SCRUM-747. Un envío del resumen semanal de KPIs por semana y suscriptor, para reintentar sin duplicar.';
