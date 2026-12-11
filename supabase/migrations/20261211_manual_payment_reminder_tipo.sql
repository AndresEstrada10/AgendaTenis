-- ========================================================================
-- Soporte para envío manual de recordatorios de pago vencidos (VENCIDO)
-- en public.recordatorios_envios sin alterar el flujo automático (PROXIMO / HOY).
-- AgendaTenis — 2026-12-11
-- ========================================================================

DO $$
DECLARE
    v_constraint_name TEXT;
BEGIN
    SELECT con.conname INTO v_constraint_name
    FROM pg_constraint con
    JOIN pg_class rel ON rel.oid = con.conrelid
    JOIN pg_namespace nsp ON nsp.oid = rel.relnamespace
    WHERE nsp.nspname = 'public'
      AND rel.relname = 'recordatorios_envios'
      AND con.contype = 'c'
      AND pg_get_constraintdef(con.oid) ILIKE '%tipo_recordatorio%';

    IF v_constraint_name IS NOT NULL THEN
        EXECUTE format('ALTER TABLE public.recordatorios_envios DROP CONSTRAINT %I', v_constraint_name);
    END IF;
END;
$$;

ALTER TABLE public.recordatorios_envios
    ADD CONSTRAINT chk_recordatorios_tipo
    CHECK (tipo_recordatorio IN ('PROXIMO', 'HOY', 'VENCIDO'));
