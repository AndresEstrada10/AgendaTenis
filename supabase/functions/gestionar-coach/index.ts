// ========================================================================
// Supabase Edge Function: gestionar-coach
// Runtime: Deno (TypeScript)
// Propósito: Permite exclusivamente a un ADMIN activo crear y actualizar
// cuentas de COACH y COACH PRINCIPAL con usuario confirmado en Supabase Auth
// y perfil sincronizado en public.usuarios.
// ========================================================================

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";
import {
  createGestionarCoachHandler,
  type SupabaseAdminGateway,
  type UsuarioPerfil,
} from "./handler.ts";

function mapAuthAdminError(message: string): { status: number; error: string } {
  const lower = message.toLowerCase();
  if (lower.includes("already") || lower.includes("registered") || lower.includes("exists")) {
    return { status: 409, error: "El correo ya está registrado en el sistema." };
  }
  if (lower.includes("password")) {
    return { status: 400, error: "La contraseña debe tener al menos 6 caracteres." };
  }
  return { status: 400, error: message || "Error al gestionar usuario en Supabase Auth." };
}

const handler = createGestionarCoachHandler({
  getEnv: () => ({
    supabaseUrl: Deno.env.get("SUPABASE_URL"),
    supabaseServiceRoleKey: Deno.env.get("SUPABASE_SERVICE_ROLE_KEY"),
  }),
  createGateway: (url: string, serviceRoleKey: string): SupabaseAdminGateway => {
    const adminClient = createClient(url, serviceRoleKey, {
      auth: {
        persistSession: false,
        autoRefreshToken: false,
      },
    });

    return {
      async getUserByJwt(jwt: string) {
        const { data, error } = await adminClient.auth.getUser(jwt);
        if (error || !data?.user?.id) return null;
        return { id: data.user.id };
      },

      async getProfileByAuthId(authUserId: string) {
        const { data, error } = await adminClient
          .from("usuarios")
          .select("id, auth_user_id, nombre, correo, rol, estado, es_coach_principal")
          .eq("auth_user_id", authUserId)
          .maybeSingle();
        if (error || !data) return null;
        return data as UsuarioPerfil;
      },

      async getProfileById(usuarioId: string) {
        const { data, error } = await adminClient
          .from("usuarios")
          .select("id, auth_user_id, nombre, correo, rol, estado, es_coach_principal")
          .eq("id", usuarioId)
          .maybeSingle();
        if (error || !data) return null;
        return data as UsuarioPerfil;
      },

      async getProfileByEmail(correo: string) {
        const { data, error } = await adminClient
          .from("usuarios")
          .select("id, auth_user_id, nombre, correo, rol, estado, es_coach_principal")
          .ilike("correo", correo)
          .maybeSingle();
        if (error || !data) return null;
        return data as UsuarioPerfil;
      },

      async createAuthUser({ email, password, nombre }) {
        const { data, error } = await adminClient.auth.admin.createUser({
          email,
          password,
          email_confirm: true,
          user_metadata: { nombre },
        });
        if (error || !data?.user?.id) {
          const mapped = mapAuthAdminError(error?.message ?? "No se pudo crear la cuenta Auth");
          return { ok: false, ...mapped };
        }
        return { ok: true, authUserId: data.user.id };
      },

      async updateAuthUser(authUserId, params) {
        const updatePayload: Record<string, unknown> = {};
        if (params.email) {
          updatePayload.email = params.email;
          updatePayload.email_confirm = true;
        }
        if (params.password) {
          updatePayload.password = params.password;
        }
        if (params.nombre) {
          updatePayload.user_metadata = { nombre: params.nombre };
        }
        const { error } = await adminClient.auth.admin.updateUserById(
          authUserId,
          updatePayload,
        );
        if (error) {
          const mapped = mapAuthAdminError(error.message);
          return { ok: false, ...mapped };
        }
        return { ok: true };
      },

      async deleteAuthUser(authUserId: string) {
        await adminClient.auth.admin.deleteUser(authUserId);
      },

      async upsertCoachProfile({ authUserId, nombre, correo, estado, esCoachPrincipal }) {
        // El trigger on_auth_user_created puede haber insertado ya el perfil;
        // actualizamos por auth_user_id o insertamos si aún no existe.
        const existing = await this.getProfileByAuthId(authUserId);
        const usuarioId =
          existing?.id ?? `user_coach_${authUserId.replaceAll("-", "")}`;

        const { data, error } = await adminClient
          .from("usuarios")
          .upsert(
            {
              id: usuarioId,
              auth_user_id: authUserId,
              nombre,
              correo,
              rol: "COACH",
              estado,
              es_coach_principal: esCoachPrincipal,
              updated_at: new Date().toISOString(),
            },
            { onConflict: "id" },
          )
          .select("id, auth_user_id, nombre, correo, rol, estado, es_coach_principal")
          .single();

        if (error || !data) {
          return {
            ok: false,
            error: error?.message ?? "No se pudo guardar el perfil del coach",
          };
        }

        await adminClient
          .from("configuraciones")
          .upsert(
            {
              usuario_id: usuarioId,
              tema: "CLARO",
              recordar_sesion: true,
              dias_anticipacion: 3,
            },
            { onConflict: "usuario_id", ignoreDuplicates: true },
          );

        return { ok: true, usuario: data as UsuarioPerfil };
      },

      async updateCoachProfile(usuarioId, { nombre, correo, estado, esCoachPrincipal }) {
        const { data, error } = await adminClient
          .from("usuarios")
          .update({
            nombre,
            correo,
            estado,
            es_coach_principal: esCoachPrincipal,
            updated_at: new Date().toISOString(),
          })
          .eq("id", usuarioId)
          .eq("rol", "COACH")
          .select("id, auth_user_id, nombre, correo, rol, estado, es_coach_principal")
          .single();

        if (error || !data) {
          return {
            ok: false,
            error: error?.message ?? "No se pudo actualizar el perfil del coach",
          };
        }

        return { ok: true, usuario: data as UsuarioPerfil };
      },
    };
  },
});

Deno.serve(handler);
