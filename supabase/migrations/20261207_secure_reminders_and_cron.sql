-- ========================================================================
-- Endurecimiento de Recordatorios de Pago por Correo, RLS y Cron (Vault)
-- AgendaTenis — Etapa 4 (Parte 2: Recordatorios de Pago por Correo)
-- ========================================================================

CREATE EXTENSION IF NOT EXISTS pg_cron;
CREATE EXTENSION IF NOT EXISTS pg_net;

-- ------------------------------------------------------------------------
-- 1. Asegurar RLS estricto en recordatorios_envios
--    Solo lectura para ADMIN / COACH_PRINCIPAL / COACH dueño (definida en 20261206).
--    Cero políticas de escritura para anon/authenticated: solo service_role escribe.
-- ------------------------------------------------------------------------
ALTER TABLE public.recordatorios_envios ENABLE ROW LEVEL SECURITY;

-- ------------------------------------------------------------------------
-- 2. Cálculo de próxima fecha de pago con search_path fijo
-- ------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.calcular_proxima_fecha_pago(p_jugador_id TEXT)
RETURNS TABLE (
    fecha_ancla DATE,
    nro_pagos INT,
    proxima_fecha DATE
)
LANGUAGE plpgsql
STABLE
SET search_path = public
AS $$
DECLARE
    v_fecha_inicio DATE;
    v_primer_pago DATE;
    v_cant_pagos INT;
    v_ancla DATE;
    v_proxima DATE;
BEGIN
    SELECT j.fecha_inicio INTO v_fecha_inicio
    FROM public.jugadores j
    WHERE j.id = p_jugador_id;

    IF v_fecha_inicio IS NULL THEN
        RETURN;
    END IF;

    SELECT MIN(p.fecha), COUNT(*)::INT
    INTO v_primer_pago, v_cant_pagos
    FROM public.pagos p
    WHERE p.jugador_id = p_jugador_id;

    v_ancla := COALESCE(v_primer_pago, v_fecha_inicio);
    v_proxima := (v_ancla + (COALESCE(v_cant_pagos, 0) || ' months')::INTERVAL)::DATE;

    RETURN QUERY SELECT v_ancla, COALESCE(v_cant_pagos, 0), v_proxima;
END;
$$;

-- ------------------------------------------------------------------------
-- 3. Obtener jugadores elegibles para recordatorio (America/Guayaquil)
--    Respeta dias_anticipacion (1-7, default 3) del coach y estado ACTIVO.
--    Excluye envíos ya confirmados ('ENVIADO'), en curso (<5 min) o con >=5 intentos.
-- ------------------------------------------------------------------------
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
                WHEN d.j_dias_restantes = 0 THEN 'Tu cuota mensual de tenis vence hoy - AgendaTenis'
                WHEN d.j_dias_restantes > 0 AND d.j_dias_restantes <= d.j_dias_anticipacion THEN 'Próximo vencimiento de tu cuota de tenis - AgendaTenis'
                ELSE NULL
            END AS asunto_rec,
            CASE
                WHEN d.j_dias_restantes = 0 THEN 'Hoy es tu fecha mensual de pago.'
                WHEN d.j_dias_restantes > 0 AND d.j_dias_restantes <= d.j_dias_anticipacion THEN 'Se aproxima tu fecha mensual de pago (en ' || d.j_dias_restantes || ' día(s)).'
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

-- ------------------------------------------------------------------------
-- 4. Registro atómico e idempotente de intento de envío
--    NUNCA sobrescribe un estado 'ENVIADO'.
--    Devuelve NULL si ya fue enviado, está en curso o alcanzó 5 intentos.
-- ------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.registrar_intento_envio(
    p_jugador_id TEXT,
    p_tipo TEXT,
    p_ciclo DATE,
    p_correo TEXT,
    p_valor NUMERIC,
    p_asunto TEXT,
    p_mensaje TEXT
)
RETURNS UUID
LANGUAGE plpgsql
SET search_path = public
AS $$
DECLARE
    v_id UUID;
BEGIN
    INSERT INTO public.recordatorios_envios (
        jugador_id,
        tipo_recordatorio,
        ciclo_fecha_pago,
        correo_destinatario,
        valor_mensual,
        asunto,
        mensaje,
        estado,
        intentos,
        creado_en
    ) VALUES (
        p_jugador_id,
        p_tipo,
        p_ciclo,
        p_correo,
        p_valor,
        p_asunto,
        p_mensaje,
        'PENDIENTE',
        1,
        NOW()
    )
    ON CONFLICT (jugador_id, ciclo_fecha_pago, tipo_recordatorio)
    DO UPDATE SET
        correo_destinatario = EXCLUDED.correo_destinatario,
        valor_mensual = EXCLUDED.valor_mensual,
        asunto = EXCLUDED.asunto,
        mensaje = EXCLUDED.mensaje,
        intentos = public.recordatorios_envios.intentos + 1,
        creado_en = NOW(),
        estado = 'PENDIENTE',
        error_mensaje = NULL
    WHERE public.recordatorios_envios.estado <> 'ENVIADO'
      AND public.recordatorios_envios.intentos < 5
      AND (
          public.recordatorios_envios.estado = 'FALLIDO'
          OR public.recordatorios_envios.creado_en <= NOW() - INTERVAL '5 minutes'
      )
    RETURNING id INTO v_id;

    RETURN v_id;
END;
$$;

CREATE OR REPLACE FUNCTION public.confirmar_envio_exitoso(
    p_envio_id UUID,
    p_proveedor_id TEXT
)
RETURNS VOID
LANGUAGE plpgsql
SET search_path = public
AS $$
BEGIN
    UPDATE public.recordatorios_envios
    SET estado = 'ENVIADO',
        proveedor_id = p_proveedor_id,
        enviado_en = NOW(),
        error_mensaje = NULL
    WHERE id = p_envio_id;
END;
$$;

CREATE OR REPLACE FUNCTION public.marcar_envio_fallido(
    p_envio_id UUID,
    p_error TEXT
)
RETURNS VOID
LANGUAGE plpgsql
SET search_path = public
AS $$
BEGIN
    UPDATE public.recordatorios_envios
    SET estado = 'FALLIDO',
        error_mensaje = LEFT(COALESCE(p_error, 'Error desconocido'), 500)
    WHERE id = p_envio_id;
END;
$$;

-- ------------------------------------------------------------------------
-- 5. Restringir ejecución de RPCs de correo exclusivamente a service_role
-- ------------------------------------------------------------------------
REVOKE ALL ON FUNCTION public.obtener_jugadores_para_recordatorio() FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.obtener_jugadores_para_recordatorio() TO service_role;

REVOKE ALL ON FUNCTION public.registrar_intento_envio(TEXT, TEXT, DATE, TEXT, NUMERIC, TEXT, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.registrar_intento_envio(TEXT, TEXT, DATE, TEXT, NUMERIC, TEXT, TEXT) TO service_role;

REVOKE ALL ON FUNCTION public.confirmar_envio_exitoso(UUID, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.confirmar_envio_exitoso(UUID, TEXT) TO service_role;

REVOKE ALL ON FUNCTION public.marcar_envio_fallido(UUID, TEXT) FROM PUBLIC, anon, authenticated;
GRANT EXECUTE ON FUNCTION public.marcar_envio_fallido(UUID, TEXT) TO service_role;

-- ------------------------------------------------------------------------
-- 6. Programación segura con pg_cron + Supabase Vault
--    Ejecución diaria: 13:00 UTC = 08:00 AM America/Guayaquil (UTC-5)
--    Lee 'agendatenis_supabase_url' y 'agendatenis_cron_secret' desde vault.decrypted_secrets
-- ------------------------------------------------------------------------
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
        url := (SELECT decrypted_secret FROM vault.decrypted_secrets WHERE name = 'agendatenis_supabase_url' LIMIT 1) || '/functions/v1/enviar-recordatorios',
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
