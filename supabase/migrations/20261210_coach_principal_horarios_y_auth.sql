-- ========================================================================
-- Migración Integral: Coach Principal persistente, Horarios por Jugador,
-- Historial de Sesiones, Trigger Auth endurecido y Recordatorios de Pago.
-- AgendaTenis — 2026-12-10
-- Zona horaria de referencia: America/Guayaquil (UTC-5)
-- ========================================================================

-- ------------------------------------------------------------------------
-- 1. USUARIOS: Persistencia estricta de COACH PRINCIPAL (sin escalar a ADMIN)
-- ------------------------------------------------------------------------
ALTER TABLE public.usuarios
    ADD COLUMN IF NOT EXISTS es_coach_principal BOOLEAN NOT NULL DEFAULT FALSE;

-- Normalizar datos existentes sin perder registros
UPDATE public.usuarios
SET es_coach_principal = FALSE
WHERE rol = 'ADMIN' AND es_coach_principal = TRUE;

UPDATE public.usuarios
SET es_coach_principal = TRUE
WHERE id = 'user_coach_1' AND rol = 'COACH';

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_coach_principal_solo_coach'
    ) THEN
        ALTER TABLE public.usuarios
            ADD CONSTRAINT chk_coach_principal_solo_coach
            CHECK (NOT es_coach_principal OR rol = 'COACH');
    END IF;
END;
$$;

-- Función auxiliar RLS: ahora depende únicamente de la columna persistida
-- es_coach_principal (sin depender de nombres ni IDs hardcodeados).
CREATE OR REPLACE FUNCTION public.is_coach_principal()
RETURNS BOOLEAN
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
    SELECT EXISTS (
        SELECT 1
        FROM public.usuarios
        WHERE auth_user_id = auth.uid()
          AND estado = 'ACTIVO'
          AND rol = 'COACH'
          AND es_coach_principal = TRUE
    );
$$;

-- Trigger seguro de sincronización auth.users -> public.usuarios
-- Auto-registro público siempre crea rol = 'COACH' y es_coach_principal = FALSE.
-- La Edge Function gestionar-coach (ejecutada solo por ADMIN) actualiza
-- estado y es_coach_principal de forma atómica tras crear el usuario confirmado.
CREATE OR REPLACE FUNCTION public.handle_new_auth_user()
RETURNS TRIGGER
LANGUAGE plpgsql
SECURITY DEFINER
SET search_path = public
AS $$
DECLARE
    v_nombre TEXT;
    v_correo TEXT;
    v_usuario_id TEXT;
BEGIN
    v_correo := LOWER(TRIM(COALESCE(NEW.email, '')));
    v_nombre := NULLIF(TRIM(COALESCE(NEW.raw_user_meta_data ->> 'nombre', '')), '');
    IF v_nombre IS NULL THEN
        v_nombre := SPLIT_PART(v_correo, '@', 1);
    END IF;

    -- Vincular si ya existía un perfil previo con el mismo correo
    SELECT id INTO v_usuario_id
    FROM public.usuarios
    WHERE LOWER(TRIM(correo)) = v_correo
    LIMIT 1;

    IF v_usuario_id IS NOT NULL THEN
        UPDATE public.usuarios
        SET auth_user_id = NEW.id,
            correo = v_correo,
            updated_at = NOW()
        WHERE id = v_usuario_id;
    ELSE
        v_usuario_id := 'user_coach_' || REPLACE(NEW.id::TEXT, '-', '');
        INSERT INTO public.usuarios (id, auth_user_id, nombre, correo, rol, estado, es_coach_principal)
        VALUES (v_usuario_id, NEW.id, v_nombre, v_correo, 'COACH', 'ACTIVO', FALSE)
        ON CONFLICT (id) DO UPDATE
        SET auth_user_id = EXCLUDED.auth_user_id,
            correo = EXCLUDED.correo,
            updated_at = NOW();
    END IF;

    INSERT INTO public.configuraciones (usuario_id, tema, recordar_sesion, dias_anticipacion)
    VALUES (v_usuario_id, 'CLARO', TRUE, 3)
    ON CONFLICT (usuario_id) DO NOTHING;

    RETURN NEW;
END;
$$;

DROP TRIGGER IF EXISTS on_auth_user_created ON auth.users;
CREATE TRIGGER on_auth_user_created
    AFTER INSERT ON auth.users
    FOR EACH ROW
    EXECUTE FUNCTION public.handle_new_auth_user();

-- ------------------------------------------------------------------------
-- 2. HORARIOS POR JUGADOR (Sesiones del jugador con su coach)
--    Conserva compatibilidad con datos existentes sin eliminar registros.
-- ------------------------------------------------------------------------
ALTER TABLE public.horarios
    ADD COLUMN IF NOT EXISTS jugador_id TEXT REFERENCES public.jugadores(id) ON DELETE CASCADE,
    ADD COLUMN IF NOT EXISTS estado TEXT NOT NULL DEFAULT 'ACTIVA',
    ADD COLUMN IF NOT EXISTS notas TEXT,
    ADD COLUMN IF NOT EXISTS updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW();

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'chk_horarios_estado'
    ) THEN
        ALTER TABLE public.horarios
            ADD CONSTRAINT chk_horarios_estado
            CHECK (estado IN ('ACTIVA', 'CANCELADA'));
    END IF;
END;
$$;

-- Backfill seguro de jugador_id para horarios existentes que tenían asignaciones
UPDATE public.horarios h
SET jugador_id = sub.jugador_id
FROM (
    SELECT DISTINCT ON (a.horario_id) a.horario_id, a.jugador_id
    FROM public.asignaciones a
    ORDER BY a.horario_id, a.created_at ASC
) sub
WHERE h.id = sub.horario_id
  AND h.jugador_id IS NULL;

CREATE INDEX IF NOT EXISTS idx_horarios_jugador_estado
    ON public.horarios (jugador_id, estado);

CREATE INDEX IF NOT EXISTS idx_horarios_coach_estado_dia
    ON public.horarios (coach_id, estado, dia_semana);

-- ------------------------------------------------------------------------
-- 3. HISTORIAL DE SESIONES (Preserva historial al reasignar o cancelar)
-- ------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.historial_sesiones (
    id TEXT PRIMARY KEY,
    horario_id TEXT,
    jugador_id TEXT NOT NULL REFERENCES public.jugadores(id) ON DELETE CASCADE,
    coach_id TEXT NOT NULL REFERENCES public.usuarios(id) ON DELETE RESTRICT,
    cancha_id TEXT REFERENCES public.canchas(id) ON DELETE SET NULL,
    dia_semana TEXT NOT NULL CHECK (dia_semana IN ('LUNES', 'MARTES', 'MIERCOLES', 'JUEVES', 'VIERNES', 'SABADO', 'DOMINGO')),
    hora_inicio TIME NOT NULL,
    hora_fin TIME NOT NULL,
    motivo TEXT NOT NULL CHECK (motivo IN ('REASIGNACION_COACH', 'CANCELADA', 'MODIFICADA', 'COMPLETADA')),
    detalle TEXT,
    registrado_en TIMESTAMPTZ NOT NULL DEFAULT NOW()
);

CREATE INDEX IF NOT EXISTS idx_historial_sesiones_jugador
    ON public.historial_sesiones (jugador_id, registrado_en DESC);

CREATE INDEX IF NOT EXISTS idx_historial_sesiones_coach
    ON public.historial_sesiones (coach_id, registrado_en DESC);

ALTER TABLE public.historial_sesiones ENABLE ROW LEVEL SECURITY;

DROP POLICY IF EXISTS "historial_sesiones_select_policy" ON public.historial_sesiones;
CREATE POLICY "historial_sesiones_select_policy"
    ON public.historial_sesiones FOR SELECT
    TO authenticated
    USING (
        public.is_admin()
        OR public.is_coach_principal()
        OR (
            public.is_active_authenticated()
            AND (
                coach_id = public.current_usuario_id()
                OR EXISTS (
                    SELECT 1 FROM public.jugadores j
                    WHERE j.id = historial_sesiones.jugador_id
                      AND j.coach_id = public.current_usuario_id()
                )
            )
        )
    );

DROP POLICY IF EXISTS "historial_sesiones_insert_policy" ON public.historial_sesiones;
CREATE POLICY "historial_sesiones_insert_policy"
    ON public.historial_sesiones FOR INSERT
    TO authenticated
    WITH CHECK (
        public.is_admin()
        OR public.is_coach_principal()
        OR (
            public.is_active_authenticated()
            AND (
                coach_id = public.current_usuario_id()
                OR EXISTS (
                    SELECT 1 FROM public.jugadores j
                    WHERE j.id = historial_sesiones.jugador_id
                      AND j.coach_id = public.current_usuario_id()
                )
            )
        )
    );

-- ------------------------------------------------------------------------
-- 4. RECORDATORIOS DE PAGO: Ajuste de TIMESTAMPTZ, textos claros y Cron seguro
-- ------------------------------------------------------------------------
ALTER TABLE public.recordatorios_envios
    ALTER COLUMN creado_en SET DEFAULT NOW();

CREATE OR REPLACE FUNCTION public.obtener_jugadores_para_recordatorio()
RETURNS TABLE (
    jugador_id TEXT,
    nombre TEXT,
    correo TEXT,
    valor_mensual NUMERIC(10, 2),
    coach_id TEXT,
    fecha_ancla DATE,
    proxima_fecha DATE,
    dias_restantes INT,
    tipo_recordatorio TEXT,
    asunto TEXT,
    motivo TEXT
)
LANGUAGE plpgsql
STABLE
SET search_path = public
AS $$
DECLARE
    v_hoy DATE;
BEGIN
    v_hoy := (NOW() AT TIME ZONE 'America/Guayaquil')::DATE;

    RETURN QUERY
    WITH datos_calculados AS (
        SELECT
            j.id AS j_id,
            j.nombre AS j_nombre,
            j.correo AS j_correo,
            j.valor_mensual AS j_valor,
            j.coach_id AS j_coach,
            c.fecha_ancla AS j_ancla,
            c.proxima_fecha AS j_proxima,
            (c.proxima_fecha - v_hoy)::INT AS j_dias_restantes,
            COALESCE(cfg.dias_anticipacion, 3) AS j_dias_anticipacion
        FROM public.jugadores j
        CROSS JOIN LATERAL public.calcular_proxima_fecha_pago(j.id) c
        LEFT JOIN public.configuraciones cfg ON cfg.usuario_id = j.coach_id
        WHERE j.estado = 'ACTIVO'
          AND j.valor_mensual > 0
    ),
    candidatos AS (
        SELECT
            d.j_id,
            d.j_nombre,
            d.j_correo,
            d.j_valor,
            d.j_coach,
            d.j_ancla,
            d.j_proxima,
            d.j_dias_restantes,
            CASE
                WHEN d.j_dias_restantes = 0 THEN 'HOY'
                WHEN d.j_dias_restantes > 0 AND d.j_dias_restantes <= d.j_dias_anticipacion THEN 'PROXIMO'
                ELSE NULL
            END AS tipo_rec,
            CASE
                WHEN d.j_dias_restantes = 0 THEN 'Recordatorio de pago: hoy inicia tu siguiente periodo mensual - AgendaTenis'
                WHEN d.j_dias_restantes > 0 AND d.j_dias_restantes <= d.j_dias_anticipacion THEN 'Se aproxima el final de tu periodo mensual - AgendaTenis'
                ELSE NULL
            END AS asunto_rec,
            CASE
                WHEN d.j_dias_restantes = 0 THEN 'Tu periodo mensual finaliza hoy. Por favor realiza el pago correspondiente al siguiente mes.'
                WHEN d.j_dias_restantes > 0 AND d.j_dias_restantes <= d.j_dias_anticipacion THEN 'Tu periodo mensual está próximo a finalizar (en ' || d.j_dias_restantes || ' día(s)). Por favor prepárate para pagar el siguiente mes.'
                ELSE NULL
            END AS motivo_rec
        FROM datos_calculados d
    )
    SELECT
        c.j_id,
        c.j_nombre,
        c.j_correo,
        c.j_valor,
        c.j_coach,
        c.j_ancla,
        c.j_proxima,
        c.j_dias_restantes,
        c.tipo_rec,
        c.asunto_rec,
        c.motivo_rec
    FROM candidatos c
    WHERE c.tipo_rec IS NOT NULL
      AND NOT EXISTS (
          SELECT 1
          FROM public.recordatorios_envios re
          WHERE re.jugador_id = c.j_id
            AND re.ciclo_fecha_pago = c.j_proxima
            AND re.tipo_recordatorio = c.tipo_rec
            AND (
                re.estado = 'ENVIADO'
                OR (re.estado = 'PENDIENTE' AND re.creado_en > NOW() - INTERVAL '5 minutes')
                OR (re.estado = 'FALLIDO' AND re.intentos >= 5)
            )
      );
END;
$$;

REVOKE ALL ON FUNCTION public.obtener_jugadores_para_recordatorio() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.obtener_jugadores_para_recordatorio() TO service_role;

-- Reprogramar cron diario corrigiendo posible barra final en agendatenis_supabase_url
DO $$
BEGIN
    PERFORM cron.unschedule('revisar-y-enviar-recordatorios-diarios');
EXCEPTION WHEN OTHERS THEN
    NULL;
END;
$$;

SELECT cron.schedule(
    'revisar-y-enviar-recordatorios-diarios',
    '0 13 * * *',
    $$
    SELECT net.http_post(
        url := RTRIM((SELECT decrypted_secret FROM vault.decrypted_secrets WHERE name = 'agendatenis_supabase_url' LIMIT 1), '/') || '/functions/v1/enviar-recordatorios',
        headers := jsonb_build_object(
            'Content-Type', 'application/json',
            'x-cron-secret', (SELECT decrypted_secret FROM vault.decrypted_secrets WHERE name = 'agendatenis_cron_secret' LIMIT 1)
        ),
        body := '{"origen": "cron_diario"}'::jsonb
    )
    WHERE EXISTS (SELECT 1 FROM vault.decrypted_secrets WHERE name = 'agendatenis_supabase_url')
      AND EXISTS (SELECT 1 FROM vault.decrypted_secrets WHERE name = 'agendatenis_cron_secret');
    $$
);
