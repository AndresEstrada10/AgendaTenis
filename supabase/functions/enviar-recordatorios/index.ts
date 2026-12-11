// ========================================================================
// Supabase Edge Function: enviar-recordatorios
// Runtime: Deno (TypeScript)
// Propósito: Envío automático (pg_cron) y manual autorizado (app Android)
// de correos de recordatorio de pago mediante Resend.
// Zona horaria de cálculo: America/Guayaquil (UTC-5)
// ========================================================================

import { createClient } from "https://esm.sh/@supabase/supabase-js@2.45.4";
import {
  createReminderHandler,
  type JugadorDetalleDb,
  type SupabaseRpcClient,
  type UsuarioAuthPerfil,
} from "./handler.ts";

const handler = createReminderHandler({
  getEnv: () => ({
    supabaseUrl: Deno.env.get("SUPABASE_URL"),
    supabaseServiceRoleKey: Deno.env.get("SUPABASE_SERVICE_ROLE_KEY"),
    resendApiKey: Deno.env.get("RESEND_API_KEY"),
    resendFromEmail: Deno.env.get("RESEND_FROM_EMAIL"),
    cronSecret: Deno.env.get("CRON_SECRET"),
  }),
  createSupabaseClient: (url: string, serviceRoleKey: string): SupabaseRpcClient => {
    const client = createClient(url, serviceRoleKey, {
      auth: {
        persistSession: false,
        autoRefreshToken: false,
      },
    });
    return {
      rpc: async <T = unknown>(fn: string, params?: Record<string, unknown>) => {
        const { data, error } = await client.rpc(fn, params);
        return {
          data: (data as T) ?? null,
          error: error ? { message: error.message } : null,
        };
      },
      getUserByJwt: async (jwt: string) => {
        const { data, error } = await client.auth.getUser(jwt);
        if (error || !data?.user?.id) return null;
        return { id: data.user.id };
      },
      getUsuarioByAuthId: async (authUserId: string) => {
        const { data, error } = await client
          .from("usuarios")
          .select("id, rol, estado, es_coach_principal")
          .eq("auth_user_id", authUserId)
          .maybeSingle();
        if (error || !data) return null;
        return data as UsuarioAuthPerfil;
      },
      getJugadorById: async (jugadorId: string) => {
        const { data, error } = await client
          .from("jugadores")
          .select("id, nombre, correo, valor_mensual, coach_id, estado")
          .eq("id", jugadorId)
          .maybeSingle();
        if (error || !data) return null;
        return data as JugadorDetalleDb;
      },
      getDiasAnticipacion: async (coachId: string) => {
        const { data, error } = await client
          .from("configuraciones")
          .select("dias_anticipacion")
          .eq("usuario_id", coachId)
          .maybeSingle();
        if (error || !data?.dias_anticipacion) return 3;
        const val = Number(data.dias_anticipacion);
        return Number.isFinite(val) ? Math.min(Math.max(val, 1), 7) : 3;
      },
    };
  },
});

Deno.serve(handler);
