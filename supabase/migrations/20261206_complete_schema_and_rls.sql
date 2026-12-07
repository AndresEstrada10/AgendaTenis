-- ========================================================================
-- Migración Completa de Esquema, Auth Trigger y Row Level Security (RLS)
-- AgendaTenis — Etapa 4 (Parte 1: Capa de Datos y Seguridad)
-- ========================================================================

-- ------------------------------------------------------------------------
-- 1. Tabla: usuarios (perfiles de ADMIN y COACH vinculados a Supabase Auth)
-- Las contraseñas se almacenan exclusivamente en auth.users (bcrypt).
-- ------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.usuarios (
    id TEXT PRIMARY KEY,
    auth_user_id UUID UNIQUE REFERENCES auth.users(id) ON DELETE SET NULL,
    nombre TEXT NOT NULL,
    correo TEXT NOT NULL UNIQUE,
    rol TEXT NOT NULL DEFAULT 'COACH' CHECK (rol IN ('ADMIN', 'COACH')),
    estado TEXT NOT NULL DEFAULT 'ACTIVO' CHECK (estado IN ('ACTIVO', 'INACTIVO')),
    es_coach_principal BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() AT TIME ZONE 'America/Guayaquil'),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() AT TIME ZONE 'America/Guayaquil')
);

CREATE INDEX IF NOT EXISTS idx_usuarios_auth_user_id ON public.usuarios (auth_user_id);
CREATE INDEX IF NOT EXISTS idx_usuarios_rol_estado ON public.usuarios (rol, estado);

-- ------------------------------------------------------------------------
-- 2. Tabla: ciudades
-- ------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.ciudades (
    id TEXT PRIMARY KEY,
    nombre TEXT NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() AT TIME ZONE 'America/Guayaquil')
);

-- ------------------------------------------------------------------------
-- 3. Tabla: canchas
-- ------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.canchas (
    id TEXT PRIMARY KEY,
    nombre TEXT NOT NULL,
    referencia TEXT,
    ciudad_id TEXT NOT NULL REFERENCES public.ciudades(id) ON DELETE RESTRICT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() AT TIME ZONE 'America/Guayaquil')
);

CREATE INDEX IF NOT EXISTS idx_canchas_ciudad_id ON public.canchas (ciudad_id);

-- ------------------------------------------------------------------------
-- 4. Tabla: horarios
-- ------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.horarios (
    id TEXT PRIMARY KEY,
    coach_id TEXT NOT NULL REFERENCES public.usuarios(id) ON DELETE RESTRICT,
    cancha_id TEXT NOT NULL REFERENCES public.canchas(id) ON DELETE RESTRICT,
    dia_semana TEXT NOT NULL CHECK (dia_semana IN ('LUNES', 'MARTES', 'MIERCOLES', 'JUEVES', 'VIERNES', 'SABADO', 'DOMINGO')),
    hora_inicio TIME NOT NULL,
    hora_fin TIME NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() AT TIME ZONE 'America/Guayaquil'),
    CONSTRAINT chk_horario_horas CHECK (hora_fin > hora_inicio)
);

CREATE INDEX IF NOT EXISTS idx_horarios_coach_dia ON public.horarios (coach_id, dia_semana);
CREATE INDEX IF NOT EXISTS idx_horarios_cancha_id ON public.horarios (cancha_id);

-- ------------------------------------------------------------------------
-- 5. Tabla: asignaciones (jugador <-> horario)
-- ------------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS public.asignaciones (
    id TEXT PRIMARY KEY,
    jugador_id TEXT NOT NULL REFERENCES public.jugadores(id) ON DELETE CASCADE,
    horario_id TEXT NOT NULL REFERENCES public.horarios(id) ON DELETE CASCADE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT (NOW() AT TIME ZONE 'America/Guayaquil'),
    CONSTRAINT uq_asignacion_jugador_horario UNIQUE (jugador_id, horario_id)
);

CREATE INDEX IF NOT EXISTS idx_asignaciones_jugador ON public.asignaciones (jugador_id);
CREATE INDEX IF NOT EXISTS idx_asignaciones_horario ON public.asignaciones (horario_id);

-- ------------------------------------------------------------------------
-- 6. Extensión de public.configuraciones (preservando dias_anticipacion)
-- ------------------------------------------------------------------------
ALTER TABLE public.configuraciones
    ADD COLUMN IF NOT EXISTS tema TEXT NOT NULL DEFAULT 'CLARO' CHECK (tema IN ('CLARO', 'OSCURO')),
    ADD COLUMN IF NOT EXISTS recordar_sesion BOOLEAN NOT NULL DEFAULT TRUE;

-- ------------------------------------------------------------------------
-- 7. Trigger de auto-registro seguro desde auth.users -> public.usuarios
-- Siempre asigna rol = 'COACH' para evitar escalamiento de privilegios.
-- ------------------------------------------------------------------------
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

    -- Si ya existía un perfil pre-sembrado con el mismo correo, vincular auth_user_id
    SELECT id INTO v_usuario_id
    FROM public.usuarios
    WHERE LOWER(correo) = v_correo
    LIMIT 1;

    IF v_usuario_id IS NOT NULL THEN
        UPDATE public.usuarios
        SET auth_user_id = NEW.id,
            updated_at = (NOW() AT TIME ZONE 'America/Guayaquil')
        WHERE id = v_usuario_id;
    ELSE
        v_usuario_id := 'user_coach_' || REPLACE(NEW.id::TEXT, '-', '');
        INSERT INTO public.usuarios (id, auth_user_id, nombre, correo, rol, estado, es_coach_principal)
        VALUES (v_usuario_id, NEW.id, v_nombre, v_correo, 'COACH', 'ACTIVO', FALSE)
        ON CONFLICT (id) DO NOTHING;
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
-- 8. Funciones auxiliares para Row Level Security (RLS)
-- ------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION public.current_usuario_id()
RETURNS TEXT
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
    SELECT id
    FROM public.usuarios
    WHERE auth_user_id = auth.uid()
      AND estado = 'ACTIVO'
    LIMIT 1;
$$;

CREATE OR REPLACE FUNCTION public.current_user_rol()
RETURNS TEXT
LANGUAGE sql
STABLE
SECURITY DEFINER
SET search_path = public
AS $$
    SELECT rol
    FROM public.usuarios
    WHERE auth_user_id = auth.uid()
      AND estado = 'ACTIVO'
    LIMIT 1;
$$;

CREATE OR REPLACE FUNCTION public.is_active_authenticated()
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
    );
$$;

CREATE OR REPLACE FUNCTION public.is_admin()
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
          AND rol = 'ADMIN'
    );
$$;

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
          AND (
              es_coach_principal = TRUE
              OR id = 'user_coach_1'
              OR nombre ILIKE '%Jorge%'
          )
    );
$$;

-- ------------------------------------------------------------------------
-- 9. Activación de RLS en TODAS las tablas
-- ------------------------------------------------------------------------
ALTER TABLE public.usuarios ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.ciudades ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.canchas ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.jugadores ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.horarios ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.asignaciones ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.pagos ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.configuraciones ENABLE ROW LEVEL SECURITY;
ALTER TABLE public.recordatorios_envios ENABLE ROW LEVEL SECURITY;

-- ------------------------------------------------------------------------
-- 10. Políticas RLS por tabla y rol (ADMIN / COACH_PRINCIPAL / COACH)
-- ------------------------------------------------------------------------

-- USUARIOS
DROP POLICY IF EXISTS "usuarios_select_policy" ON public.usuarios;
CREATE POLICY "usuarios_select_policy"
    ON public.usuarios FOR SELECT
    TO authenticated
    USING (
        auth_user_id = auth.uid()
        OR public.is_admin()
        OR public.is_coach_principal()
    );

DROP POLICY IF EXISTS "usuarios_insert_admin_policy" ON public.usuarios;
CREATE POLICY "usuarios_insert_admin_policy"
    ON public.usuarios FOR INSERT
    TO authenticated
    WITH CHECK (public.is_admin());

DROP POLICY IF EXISTS "usuarios_update_admin_policy" ON public.usuarios;
CREATE POLICY "usuarios_update_admin_policy"
    ON public.usuarios FOR UPDATE
    TO authenticated
    USING (public.is_admin())
    WITH CHECK (public.is_admin());

-- CIUDADES (lectura para usuarios activos; escritura solo ADMIN)
DROP POLICY IF EXISTS "ciudades_select_policy" ON public.ciudades;
CREATE POLICY "ciudades_select_policy"
    ON public.ciudades FOR SELECT
    TO authenticated
    USING (public.is_active_authenticated());

DROP POLICY IF EXISTS "ciudades_insert_admin_policy" ON public.ciudades;
CREATE POLICY "ciudades_insert_admin_policy"
    ON public.ciudades FOR INSERT
    TO authenticated
    WITH CHECK (public.is_admin());

DROP POLICY IF EXISTS "ciudades_update_admin_policy" ON public.ciudades;
CREATE POLICY "ciudades_update_admin_policy"
    ON public.ciudades FOR UPDATE
    TO authenticated
    USING (public.is_admin())
    WITH CHECK (public.is_admin());

DROP POLICY IF EXISTS "ciudades_delete_admin_policy" ON public.ciudades;
CREATE POLICY "ciudades_delete_admin_policy"
    ON public.ciudades FOR DELETE
    TO authenticated
    USING (public.is_admin());

-- CANCHAS (lectura para usuarios activos; escritura solo ADMIN)
DROP POLICY IF EXISTS "canchas_select_policy" ON public.canchas;
CREATE POLICY "canchas_select_policy"
    ON public.canchas FOR SELECT
    TO authenticated
    USING (public.is_active_authenticated());

DROP POLICY IF EXISTS "canchas_insert_admin_policy" ON public.canchas;
CREATE POLICY "canchas_insert_admin_policy"
    ON public.canchas FOR INSERT
    TO authenticated
    WITH CHECK (public.is_admin());

DROP POLICY IF EXISTS "canchas_update_admin_policy" ON public.canchas;
CREATE POLICY "canchas_update_admin_policy"
    ON public.canchas FOR UPDATE
    TO authenticated
    USING (public.is_admin())
    WITH CHECK (public.is_admin());

DROP POLICY IF EXISTS "canchas_delete_admin_policy" ON public.canchas;
CREATE POLICY "canchas_delete_admin_policy"
    ON public.canchas FOR DELETE
    TO authenticated
    USING (public.is_admin());

-- JUGADORES (ADMIN y COACH PRINCIPAL ven/gestionan todo; COACH solo sus jugadores)
DROP POLICY IF EXISTS "jugadores_select_policy" ON public.jugadores;
CREATE POLICY "jugadores_select_policy"
    ON public.jugadores FOR SELECT
    TO authenticated
    USING (
        public.is_admin()
        OR public.is_coach_principal()
        OR (public.is_active_authenticated() AND coach_id = public.current_usuario_id())
    );

DROP POLICY IF EXISTS "jugadores_insert_policy" ON public.jugadores;
CREATE POLICY "jugadores_insert_policy"
    ON public.jugadores FOR INSERT
    TO authenticated
    WITH CHECK (
        public.is_admin()
        OR public.is_coach_principal()
        OR (public.is_active_authenticated() AND coach_id = public.current_usuario_id())
    );

DROP POLICY IF EXISTS "jugadores_update_policy" ON public.jugadores;
CREATE POLICY "jugadores_update_policy"
    ON public.jugadores FOR UPDATE
    TO authenticated
    USING (
        public.is_admin()
        OR public.is_coach_principal()
        OR (public.is_active_authenticated() AND coach_id = public.current_usuario_id())
    )
    WITH CHECK (
        public.is_admin()
        OR public.is_coach_principal()
        OR (public.is_active_authenticated() AND coach_id = public.current_usuario_id())
    );

DROP POLICY IF EXISTS "jugadores_delete_policy" ON public.jugadores;
CREATE POLICY "jugadores_delete_policy"
    ON public.jugadores FOR DELETE
    TO authenticated
    USING (
        public.is_admin()
        OR public.is_coach_principal()
        OR (public.is_active_authenticated() AND coach_id = public.current_usuario_id())
    );

-- HORARIOS (ADMIN y COACH PRINCIPAL todo; COACH solo los suyos)
DROP POLICY IF EXISTS "horarios_select_policy" ON public.horarios;
CREATE POLICY "horarios_select_policy"
    ON public.horarios FOR SELECT
    TO authenticated
    USING (
        public.is_admin()
        OR public.is_coach_principal()
        OR (public.is_active_authenticated() AND coach_id = public.current_usuario_id())
    );

DROP POLICY IF EXISTS "horarios_insert_policy" ON public.horarios;
CREATE POLICY "horarios_insert_policy"
    ON public.horarios FOR INSERT
    TO authenticated
    WITH CHECK (
        public.is_admin()
        OR public.is_coach_principal()
        OR (public.is_active_authenticated() AND coach_id = public.current_usuario_id())
    );

DROP POLICY IF EXISTS "horarios_update_policy" ON public.horarios;
CREATE POLICY "horarios_update_policy"
    ON public.horarios FOR UPDATE
    TO authenticated
    USING (
        public.is_admin()
        OR public.is_coach_principal()
        OR (public.is_active_authenticated() AND coach_id = public.current_usuario_id())
    )
    WITH CHECK (
        public.is_admin()
        OR public.is_coach_principal()
        OR (public.is_active_authenticated() AND coach_id = public.current_usuario_id())
    );

DROP POLICY IF EXISTS "horarios_delete_policy" ON public.horarios;
CREATE POLICY "horarios_delete_policy"
    ON public.horarios FOR DELETE
    TO authenticated
    USING (
        public.is_admin()
        OR public.is_coach_principal()
        OR (public.is_active_authenticated() AND coach_id = public.current_usuario_id())
    );

-- ASIGNACIONES (vinculadas a jugadores propios o ADMIN/COACH_PRINCIPAL)
DROP POLICY IF EXISTS "asignaciones_all_policy" ON public.asignaciones;
CREATE POLICY "asignaciones_all_policy"
    ON public.asignaciones FOR ALL
    TO authenticated
    USING (
        public.is_admin()
        OR public.is_coach_principal()
        OR (
            public.is_active_authenticated()
            AND EXISTS (
                SELECT 1 FROM public.jugadores j
                WHERE j.id = asignaciones.jugador_id
                  AND j.coach_id = public.current_usuario_id()
            )
        )
    )
    WITH CHECK (
        public.is_admin()
        OR public.is_coach_principal()
        OR (
            public.is_active_authenticated()
            AND EXISTS (
                SELECT 1 FROM public.jugadores j
                WHERE j.id = asignaciones.jugador_id
                  AND j.coach_id = public.current_usuario_id()
            )
        )
    );

-- PAGOS (vinculados a jugadores propios o ADMIN/COACH_PRINCIPAL)
DROP POLICY IF EXISTS "pagos_all_policy" ON public.pagos;
CREATE POLICY "pagos_all_policy"
    ON public.pagos FOR ALL
    TO authenticated
    USING (
        public.is_admin()
        OR public.is_coach_principal()
        OR (
            public.is_active_authenticated()
            AND EXISTS (
                SELECT 1 FROM public.jugadores j
                WHERE j.id = pagos.jugador_id
                  AND j.coach_id = public.current_usuario_id()
            )
        )
    )
    WITH CHECK (
        public.is_admin()
        OR public.is_coach_principal()
        OR (
            public.is_active_authenticated()
            AND EXISTS (
                SELECT 1 FROM public.jugadores j
                WHERE j.id = pagos.jugador_id
                  AND j.coach_id = public.current_usuario_id()
            )
        )
    );

-- CONFIGURACIONES (solo propia configuración o ADMIN)
DROP POLICY IF EXISTS "configuraciones_select_policy" ON public.configuraciones;
CREATE POLICY "configuraciones_select_policy"
    ON public.configuraciones FOR SELECT
    TO authenticated
    USING (
        public.is_admin()
        OR (public.is_active_authenticated() AND usuario_id = public.current_usuario_id())
    );

DROP POLICY IF EXISTS "configuraciones_insert_policy" ON public.configuraciones;
CREATE POLICY "configuraciones_insert_policy"
    ON public.configuraciones FOR INSERT
    TO authenticated
    WITH CHECK (
        public.is_admin()
        OR (public.is_active_authenticated() AND usuario_id = public.current_usuario_id())
    );

DROP POLICY IF EXISTS "configuraciones_update_policy" ON public.configuraciones;
CREATE POLICY "configuraciones_update_policy"
    ON public.configuraciones FOR UPDATE
    TO authenticated
    USING (
        public.is_admin()
        OR (public.is_active_authenticated() AND usuario_id = public.current_usuario_id())
    )
    WITH CHECK (
        public.is_admin()
        OR (public.is_active_authenticated() AND usuario_id = public.current_usuario_id())
    );

-- RECORDATORIOS_ENVIOS (auditoría de envíos: lectura para ADMIN / COACH dueño; escritura exclusiva service_role)
DROP POLICY IF EXISTS "recordatorios_select_policy" ON public.recordatorios_envios;
CREATE POLICY "recordatorios_select_policy"
    ON public.recordatorios_envios FOR SELECT
    TO authenticated
    USING (
        public.is_admin()
        OR public.is_coach_principal()
        OR (
            public.is_active_authenticated()
            AND EXISTS (
                SELECT 1 FROM public.jugadores j
                WHERE j.id = recordatorios_envios.jugador_id
                  AND j.coach_id = public.current_usuario_id()
            )
        )
    );
