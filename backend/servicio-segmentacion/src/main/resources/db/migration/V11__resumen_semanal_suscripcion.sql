-- SCRUM-749 · Suscripción al resumen semanal de KPIs por correo (SCRUM-717). Detalle en docs/segmentacion/resumen-semanal-kpis.md.
--
-- Una fila por usuario interno que se suscribió desde el CRM. Darse de baja (desde el CRM o desde el enlace del correo)
-- no borra la fila: la deja inactiva con la fecha de baja, y volver a suscribirse la reactiva con el mismo enlace.
-- El correo no se copia aquí: se lee de seguridad.usuario al enviar, así siempre va al correo vigente del usuario.
CREATE TABLE segmentacion.resumen_kpi_suscripcion (
    usuario     VARCHAR(100) PRIMARY KEY,
    -- Identifica al suscriptor en el enlace de baja del correo, sin exponer su nombre de usuario ni pedir sesión.
    token       UUID         NOT NULL UNIQUE,
    activa      BOOLEAN      NOT NULL DEFAULT TRUE,
    suscrita_en TIMESTAMPTZ  NOT NULL DEFAULT now(),
    baja_en     TIMESTAMPTZ,
    CHECK (activa = (baja_en IS NULL))
);

COMMENT ON TABLE segmentacion.resumen_kpi_suscripcion IS
    'SCRUM-749. Usuarios suscritos al correo de los lunes con el estado de los KPIs (SCRUM-717).';
