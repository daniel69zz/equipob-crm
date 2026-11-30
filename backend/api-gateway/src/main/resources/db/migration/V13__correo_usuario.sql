-- SCRUM-701 · Correo de cada usuario interno para enviar las alertas de KPIs en rojo a los gerentes (SCRUM-666).
-- Es opcional: un usuario sin correo sigue viendo las alertas en la campana del CRM.
ALTER TABLE seguridad.usuario
    ADD COLUMN correo VARCHAR(150) CHECK (correo IS NULL OR correo ~ '^[^@\s]+@[^@\s]+\.[^@\s]+$');
