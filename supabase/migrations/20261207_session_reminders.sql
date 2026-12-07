-- AgendaTenis — Etapa 4, Parte 3: anticipación individual de sesiones.
-- Conserva la base PostgreSQL y la tabla de configuraciones existentes.

ALTER TABLE public.configuraciones
    ADD COLUMN IF NOT EXISTS minutos_anticipacion_sesion INTEGER NOT NULL DEFAULT 60;

ALTER TABLE public.configuraciones
    DROP CONSTRAINT IF EXISTS configuraciones_minutos_anticipacion_sesion_check;

ALTER TABLE public.configuraciones
    ADD CONSTRAINT configuraciones_minutos_anticipacion_sesion_check
        CHECK (minutos_anticipacion_sesion BETWEEN 15 AND 1440);
