// ========================================================================
// Supabase Edge Function: enviar-recordatorios
// Runtime: Deno (TypeScript)
// Propósito: Envío automático de correos por aproximación y llegada de fecha de pago
// Proveedor de correo: Resend
// Zona horaria de cálculo: America/Guayaquil (UTC-5)
// ========================================================================

import { serve } from "https://deno.land/std@0.168.0/http/server.ts";
import { createClient } from "https://esm.sh/@supabase/supabase-js@2.39.8";
import { createReminderHandler, type SupabaseRpcClient } from "./handler.ts";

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
    };
  },
});

serve(handler);
