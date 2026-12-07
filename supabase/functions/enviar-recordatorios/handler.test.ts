import test from "node:test";
import assert from "node:assert/strict";
import {
  createReminderHandler,
  escapeHtml,
  isValidEmail,
  timingSafeEqual,
  type JugadorRecordatorio,
  type SupabaseRpcClient,
} from "./handler.ts";

function makeBaseEnv() {
  return {
    supabaseUrl: "https://ejemplo.supabase.co",
    supabaseServiceRoleKey: "service_role_demo_key_12345",
    resendApiKey: "re_test_dummy_not_real_12345",
    resendFromEmail: "AgendaTenis <recordatorios@ejemplo.com>",
    cronSecret: "cron_secret_demo_98765",
  };
}

function makeCandidate(
  overrides: Partial<JugadorRecordatorio> = {},
): JugadorRecordatorio {
  return {
    jugador_id: "jug_1",
    nombre: "Carlos Perez",
    correo: "carlos@ejemplo.com",
    valor_mensual: 85,
    coach_id: "user_coach_1",
    fecha_ancla: "2026-11-10",
    proxima_fecha: "2026-12-10",
    dias_restantes: 3,
    tipo_recordatorio: "PROXIMO",
    asunto: "Próximo vencimiento de tu cuota de tenis - AgendaTenis",
    motivo: "Se aproxima tu fecha mensual de pago (en 3 día(s)).",
    ...overrides,
  };
}

test("rechaza llamadas sin autorizacion o con token anon", async () => {
  let rpcCalled = false;
  const handler = createReminderHandler({
    getEnv: makeBaseEnv,
    createSupabaseClient: (): SupabaseRpcClient => ({
      rpc: async () => {
        rpcCalled = true;
        return { data: [], error: null };
      },
    }),
    sleepFn: async () => {},
  });

  const resSinAuth = await handler(
    new Request("https://fn.test/enviar-recordatorios", {
      method: "POST",
      body: JSON.stringify({ origen: "manual" }),
    }),
  );
  assert.equal(resSinAuth.status, 401);

  const resAnon = await handler(
    new Request("https://fn.test/enviar-recordatorios", {
      method: "POST",
      headers: { Authorization: "Bearer anon_public_key" },
      body: JSON.stringify({ origen: "manual" }),
    }),
  );
  assert.equal(resAnon.status, 401);
  assert.equal(rpcCalled, false);
});

test("rechaza metodos distintos de POST y rechaza destinatarios desde el cliente", async () => {
  const handler = createReminderHandler({
    getEnv: makeBaseEnv,
    createSupabaseClient: (): SupabaseRpcClient => ({
      rpc: async () => ({ data: [], error: null }),
    }),
    sleepFn: async () => {},
  });

  const resGet = await handler(
    new Request("https://fn.test/enviar-recordatorios", { method: "GET" }),
  );
  assert.equal(resGet.status, 405);

  const resClientTo = await handler(
    new Request("https://fn.test/enviar-recordatorios", {
      method: "POST",
      headers: {
        "x-cron-secret": "cron_secret_demo_98765",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ to: "victima@spam.com", html: "<b>hola</b>" }),
    }),
  );
  assert.equal(resClientTo.status, 400);
  const body = await resClientTo.json();
  assert.match(body.error, /no acepta destinatarios/i);
});

test("envia correo con HTML escapado e informacion completa de pago", async () => {
  const sentPayloads: Array<Record<string, unknown>> = [];
  const confirmedCalls: Array<Record<string, unknown>> = [];

  const handler = createReminderHandler({
    getEnv: makeBaseEnv,
    createSupabaseClient: (): SupabaseRpcClient => ({
      rpc: async <T>(fn: string, params?: Record<string, unknown>) => {
        if (fn === "obtener_jugadores_para_recordatorio") {
          return {
            data: [
              makeCandidate({
                nombre: 'Ana <script>alert("xss")</script> & Co',
                tipo_recordatorio: "HOY",
                dias_restantes: 0,
                valor_mensual: 90.5,
                proxima_fecha: "2026-12-07",
                motivo: "Hoy es tu fecha mensual de pago.",
              }),
            ] as unknown as T,
            error: null,
          };
        }
        if (fn === "registrar_intento_envio") {
          return { data: "uuid-envio-1" as unknown as T, error: null };
        }
        if (fn === "confirmar_envio_exitoso") {
          confirmedCalls.push(params ?? {});
          return { data: null, error: null };
        }
        return { data: null, error: null };
      },
    }),
    fetchFn: async (_url, init) => {
      sentPayloads.push(JSON.parse(String(init?.body)));
      return new Response(JSON.stringify({ id: "resend_msg_001" }), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    },
    sleepFn: async () => {},
  });

  const res = await handler(
    new Request("https://fn.test/enviar-recordatorios", {
      method: "POST",
      headers: {
        "x-cron-secret": "cron_secret_demo_98765",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ origen: "cron_diario" }),
    }),
  );

  assert.equal(res.status, 200);
  const json = await res.json();
  assert.equal(json.evaluados, 1);
  assert.equal(json.enviados, 1);
  assert.equal(json.fallidos, 0);
  assert.equal(sentPayloads.length, 1);

  const email = sentPayloads[0];
  assert.deepEqual(email.to, ["carlos@ejemplo.com"]);
  assert.ok(!String(email.html).includes("<script>"));
  assert.ok(
    String(email.html).includes(
      "Ana &lt;script&gt;alert(&quot;xss&quot;)&lt;/script&gt; &amp; Co",
    ),
  );
  assert.ok(String(email.html).includes("Cuota mensual de entrenamiento de tenis"));
  assert.ok(String(email.html).includes("$90.50"));
  assert.ok(String(email.html).includes("2026-12-07"));
  assert.equal(confirmedCalls.length, 1);
  assert.equal(confirmedCalls[0].p_proveedor_id, "resend_msg_001");
});

test("segundo disparo no genera duplicado cuando ya fue enviado", async () => {
  let resendCalls = 0;

  const handler = createReminderHandler({
    getEnv: makeBaseEnv,
    createSupabaseClient: (): SupabaseRpcClient => ({
      rpc: async <T>(fn: string) => {
        if (fn === "obtener_jugadores_para_recordatorio") {
          return { data: [makeCandidate()] as unknown as T, error: null };
        }
        if (fn === "registrar_intento_envio") {
          // Simula que la BD devolvió NULL porque el ciclo ya está ENVIADO
          return { data: null, error: null };
        }
        return { data: null, error: null };
      },
    }),
    fetchFn: async () => {
      resendCalls++;
      return new Response(JSON.stringify({ id: "should_not_happen" }), {
        status: 200,
      });
    },
    sleepFn: async () => {},
  });

  const res = await handler(
    new Request("https://fn.test/enviar-recordatorios", {
      method: "POST",
      headers: { Authorization: "Bearer service_role_demo_key_12345" },
      body: JSON.stringify({ origen: "segundo_disparo" }),
    }),
  );

  assert.equal(res.status, 200);
  const json = await res.json();
  assert.equal(json.enviados, 0);
  assert.equal(json.omitidos, 1);
  assert.equal(resendCalls, 0);
});

test("fallo con un jugador no detiene el envio a los demas y reintenta ante HTTP 429", async () => {
  const failedCalls: Array<Record<string, unknown>> = [];
  const confirmedCalls: Array<Record<string, unknown>> = [];
  let attemptJugador2 = 0;

  const handler = createReminderHandler({
    getEnv: makeBaseEnv,
    createSupabaseClient: (): SupabaseRpcClient => ({
      rpc: async <T>(fn: string, params?: Record<string, unknown>) => {
        if (fn === "obtener_jugadores_para_recordatorio") {
          return {
            data: [
              makeCandidate({
                jugador_id: "jug_invalido",
                nombre: "Jugador Correo Malo",
                correo: "correo-invalido",
              }),
              makeCandidate({
                jugador_id: "jug_error_resend",
                nombre: "Jugador Error Red",
                correo: "error@ejemplo.com",
              }),
              makeCandidate({
                jugador_id: "jug_ok",
                nombre: "Jugador Valido",
                correo: "valido@ejemplo.com",
              }),
            ] as unknown as T,
            error: null,
          };
        }
        if (fn === "registrar_intento_envio") {
          return {
            data: `envio_${params?.p_jugador_id}` as unknown as T,
            error: null,
          };
        }
        if (fn === "marcar_envio_fallido") {
          failedCalls.push(params ?? {});
          return { data: null, error: null };
        }
        if (fn === "confirmar_envio_exitoso") {
          confirmedCalls.push(params ?? {});
          return { data: null, error: null };
        }
        return { data: null, error: null };
      },
    }),
    fetchFn: async (_url, init) => {
      const payload = JSON.parse(String(init?.body));
      if (payload.to[0] === "error@ejemplo.com") {
        throw new Error("Fallo de red simulado");
      }
      attemptJugador2++;
      if (attemptJugador2 === 1) {
        return new Response(JSON.stringify({ message: "Too many requests" }), {
          status: 429,
          headers: { "Retry-After": "1" },
        });
      }
      return new Response(JSON.stringify({ id: "resend_ok_999" }), {
        status: 201,
      });
    },
    sleepFn: async () => {},
  });

  const res = await handler(
    new Request("https://fn.test/enviar-recordatorios", {
      method: "POST",
      headers: { "x-cron-secret": "cron_secret_demo_98765" },
    }),
  );

  assert.equal(res.status, 200);
  const json = await res.json();
  assert.equal(json.evaluados, 3);
  assert.equal(json.enviados, 1);
  assert.equal(json.fallidos, 2);
  assert.equal(failedCalls.length, 2);
  assert.equal(confirmedCalls.length, 1);
  assert.equal(confirmedCalls[0].p_envio_id, "envio_jug_ok");
});

test("utilidades de seguridad validan correctamente", () => {
  assert.equal(timingSafeEqual("abc", "abc"), true);
  assert.equal(timingSafeEqual("abc", "abd"), false);
  assert.equal(timingSafeEqual("abc", "abcd"), false);
  assert.equal(isValidEmail("jugador@tenis.ec"), true);
  assert.equal(isValidEmail("malo\r\n@tenis.ec"), false);
  assert.equal(isValidEmail("sin-arroba.com"), false);
  assert.equal(escapeHtml(`"a" & <b'>`), "&quot;a&quot; &amp; &lt;b&#39;&gt;");
});
