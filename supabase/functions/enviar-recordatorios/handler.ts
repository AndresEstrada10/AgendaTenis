// ========================================================================
// Lógica pura y testeable de la Edge Function: enviar-recordatorios
// AgendaTenis — Etapa 4 (Parte 2: Recordatorios de Pago por Correo)
// ========================================================================

export interface JugadorRecordatorio {
  jugador_id: string;
  nombre: string;
  correo: string;
  valor_mensual: number;
  coach_id: string;
  fecha_ancla: string;
  proxima_fecha: string;
  dias_restantes: number;
  tipo_recordatorio: "PROXIMO" | "HOY" | "VENCIDO";
  asunto: string;
  motivo: string;
}

export interface UsuarioAuthPerfil {
  id: string;
  rol: "ADMIN" | "COACH";
  estado: "ACTIVO" | "INACTIVO";
  es_coach_principal: boolean;
}

export interface JugadorDetalleDb {
  id: string;
  nombre: string;
  correo: string;
  valor_mensual: number;
  coach_id: string;
  estado: "ACTIVO" | "INACTIVO";
}

export interface CalculoPagoRow {
  fecha_ancla: string;
  nro_pagos: number;
  proxima_fecha: string;
}

export interface ResendSuccessResponse {
  id: string;
}

export interface ResendErrorResponse {
  statusCode?: number;
  message?: string;
  name?: string;
}

export interface RpcResponse<T = unknown> {
  data: T | null;
  error: { message?: string } | null;
}

export interface SupabaseRpcClient {
  rpc<T = unknown>(
    fn: string,
    params?: Record<string, unknown>,
  ): Promise<RpcResponse<T>>;
  getUserByJwt?: (jwt: string) => Promise<{ id: string } | null>;
  getUsuarioByAuthId?: (authUserId: string) => Promise<UsuarioAuthPerfil | null>;
  getJugadorById?: (jugadorId: string) => Promise<JugadorDetalleDb | null>;
  getDiasAnticipacion?: (coachId: string) => Promise<number>;
}

export interface HandlerEnv {
  supabaseUrl?: string;
  supabaseServiceRoleKey?: string;
  resendApiKey?: string;
  resendFromEmail?: string;
  cronSecret?: string;
}

export interface HandlerDeps {
  getEnv: () => HandlerEnv;
  createSupabaseClient: (
    url: string,
    serviceRoleKey: string,
  ) => SupabaseRpcClient;
  fetchFn?: typeof fetch;
  sleepFn?: (ms: number) => Promise<void>;
  nowFn?: () => Date;
}

const CONCEPTO_PAGO = "Cuota mensual de entrenamiento de tenis";
const MAX_BODY_BYTES = 4096;
const ALLOWED_BODY_KEYS = new Set(["origen", "test", "jugador_id"]);
const EMAIL_REGEX =
  /^[^\s@<>()[\]\\,;:\"]+@[^\s@<>()[\]\\,;:\"]+\.[^\s@<>()[\]\\,;:\"]{2,}$/;
const RATE_LIMIT_DELAY_MS = 600;

const jsonHeaders = {
  "Content-Type": "application/json; charset=utf-8",
  "Cache-Control": "no-store",
};

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type, x-cron-secret",
  "Access-Control-Allow-Methods": "POST, OPTIONS",
};

export function timingSafeEqual(a: string, b: string): boolean {
  const encoder = new TextEncoder();
  const bytesA = encoder.encode(a);
  const bytesB = encoder.encode(b);
  const maxLen = Math.max(bytesA.length, bytesB.length);
  let diff = bytesA.length ^ bytesB.length;
  for (let i = 0; i < maxLen; i++) {
    const byteA = i < bytesA.length ? bytesA[i] : 0;
    const byteB = i < bytesB.length ? bytesB[i] : 0;
    diff |= byteA ^ byteB;
  }
  return diff === 0;
}

export function escapeHtml(value: string): string {
  return value
    .replaceAll("&", "&amp;")
    .replaceAll("<", "&lt;")
    .replaceAll(">", "&gt;")
    .replaceAll('"', "&quot;")
    .replaceAll("'", "&#39;");
}

export function sanitizeHeaderValue(value: string): string {
  return value.replace(/[\r\n\u0000-\u001F\u007F]/g, " ").trim();
}

export function isValidEmail(email: string): boolean {
  const trimmed = email.trim();
  if (!trimmed || trimmed.length > 254 || /[\r\n\s]/.test(trimmed)) {
    return false;
  }
  return EMAIL_REGEX.test(trimmed);
}

function defaultSleep(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function extractBearerToken(authHeader: string | null): string {
  if (!authHeader) return "";
  const match = authHeader.trim().match(/^Bearer\s+(.+)$/i);
  return match ? match[1].trim() : "";
}

function isAuthorized(req: Request, env: HandlerEnv): boolean {
  const cronSecret = (env.cronSecret ?? "").trim();
  const serviceKey = (env.supabaseServiceRoleKey ?? "").trim();
  const cronHeader = (req.headers.get("x-cron-secret") ?? "").trim();
  const bearerToken = extractBearerToken(req.headers.get("authorization"));

  if (cronSecret.length > 0) {
    if (cronHeader.length > 0 && timingSafeEqual(cronHeader, cronSecret)) {
      return true;
    }
    if (bearerToken.length > 0 && timingSafeEqual(bearerToken, cronSecret)) {
      return true;
    }
  }

  if (
    serviceKey.length > 0 &&
    bearerToken.length > 0 &&
    timingSafeEqual(bearerToken, serviceKey)
  ) {
    return true;
  }

  return false;
}

async function parseAndValidateRequestBody(
  req: Request,
): Promise<
  | { ok: true; origen: string; jugadorId?: string }
  | { ok: false; status: number; error: string }
> {
  const rawBody = await req.text();
  if (new TextEncoder().encode(rawBody).length > MAX_BODY_BYTES) {
    return {
      ok: false,
      status: 413,
      error: "El cuerpo de la solicitud excede el tamaño máximo permitido.",
    };
  }

  if (rawBody.trim().length === 0) {
    return { ok: true, origen: "manual" };
  }

  let parsed: unknown;
  try {
    parsed = JSON.parse(rawBody);
  } catch {
    return {
      ok: false,
      status: 400,
      error: "El cuerpo JSON de la solicitud es inválido.",
    };
  }

  if (typeof parsed !== "object" || parsed === null || Array.isArray(parsed)) {
    return {
      ok: false,
      status: 400,
      error: "El cuerpo de la solicitud debe ser un objeto JSON.",
    };
  }

  const record = parsed as Record<string, unknown>;
  for (const key of Object.keys(record)) {
    if (!ALLOWED_BODY_KEYS.has(key)) {
      return {
        ok: false,
        status: 400,
        error:
          "Solicitud inválida: la función no acepta destinatarios ni contenido desde el cliente. Los datos se leen exclusivamente desde la base de datos.",
      };
    }
  }

  if (record.test !== undefined && typeof record.test !== "boolean") {
    return {
      ok: false,
      status: 400,
      error: "El campo 'test' debe ser booleano.",
    };
  }

  let origen = "manual";
  if (record.origen !== undefined) {
    if (
      typeof record.origen !== "string" ||
      record.origen.trim().length === 0 ||
      record.origen.trim().length > 64 ||
      !/^[a-zA-Z0-9_.-]+$/.test(record.origen.trim())
    ) {
      return {
        ok: false,
        status: 400,
        error: "El campo 'origen' tiene un formato inválido.",
      };
    }
    origen = record.origen.trim();
  }

  let jugadorId: string | undefined;
  if (record.jugador_id !== undefined) {
    if (
      typeof record.jugador_id !== "string" ||
      record.jugador_id.trim().length === 0 ||
      record.jugador_id.trim().length > 128 ||
      !/^[a-zA-Z0-9_.-]+$/.test(record.jugador_id.trim())
    ) {
      return {
        ok: false,
        status: 400,
        error: "El identificador del jugador tiene un formato inválido.",
      };
    }
    jugadorId = record.jugador_id.trim();
  }

  return { ok: true, origen, jugadorId };
}

export function getGuayaquilDateIso(now: Date = new Date()): string {
  const formatter = new Intl.DateTimeFormat("en-CA", {
    timeZone: "America/Guayaquil",
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  });
  return formatter.format(now);
}

export function diffDaysIso(fromIso: string, toIso: string): number {
  const [fy, fm, fd] = fromIso.split("-").map(Number);
  const [ty, tm, td] = toIso.split("-").map(Number);
  const fromUtc = Date.UTC(fy, fm - 1, fd);
  const toUtc = Date.UTC(ty, tm - 1, td);
  return Math.round((toUtc - fromUtc) / 86_400_000);
}

export function buildReminderEmailContent(candidato: JugadorRecordatorio): {
  subject: string;
  textoPlano: string;
  htmlBody: string;
} {
  const nombreTrim = String(candidato.nombre ?? "").trim() || "Jugador";
  const motivoTrim = String(candidato.motivo ?? "").trim();
  const fechaTrim = String(candidato.proxima_fecha ?? "").trim();
  const valorNumero = Number(candidato.valor_mensual);
  const valorFormateado = Number.isFinite(valorNumero)
    ? valorNumero.toFixed(2)
    : "0.00";

  const subject = sanitizeHeaderValue(
    candidato.asunto ||
      (candidato.tipo_recordatorio === "VENCIDO"
        ? "Recordatorio de pago vencido - AgendaTenis"
        : candidato.tipo_recordatorio === "HOY"
          ? "Recordatorio de pago: hoy inicia tu siguiente periodo mensual - AgendaTenis"
          : "Se aproxima el final de tu periodo mensual - AgendaTenis"),
  );

  const textoPlano =
    `Hola ${nombreTrim},\n\n` +
    `Te recordamos que se aproxima el pago de tu siguiente periodo mensual en AgendaTenis.\n\n` +
    `Jugador: ${nombreTrim}\n` +
    `Concepto: ${CONCEPTO_PAGO}\n` +
    `Motivo: ${motivoTrim}\n` +
    `Fecha de vencimiento del periodo: ${fechaTrim}\n` +
    `Monto mensual a pagar: $${valorFormateado}\n\n` +
    `Por favor, coordina el pago del siguiente mes con tu entrenador responsable para mantener tus sesiones programadas.\n\n` +
    `Saludos,\nEquipo AgendaTenis`;

  const nombreHtml = escapeHtml(nombreTrim);
  const motivoHtml = escapeHtml(motivoTrim);
  const fechaHtml = escapeHtml(fechaTrim);
  const conceptoHtml = escapeHtml(CONCEPTO_PAGO);
  const badgeClass =
    candidato.tipo_recordatorio === "PROXIMO" ? "badge-prox" : "badge-hoy";
  const badgeText =
    candidato.tipo_recordatorio === "VENCIDO"
      ? "PAGO VENCIDO"
      : candidato.tipo_recordatorio === "HOY"
        ? "VENCE HOY"
        : "PRÓXIMO VENCIMIENTO";

  const htmlBody = `<!DOCTYPE html>
<html lang="es">
<head>
  <meta charset="utf-8">
  <style>
    body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, Helvetica, Arial, sans-serif; background-color: #F8F9FA; margin: 0; padding: 20px; }
    .container { max-width: 560px; margin: 0 auto; background: #ffffff; border-radius: 12px; overflow: hidden; border: 1px solid #E2E8F0; }
    .header { background-color: #2E7D32; padding: 24px; text-align: center; color: #ffffff; }
    .header h1 { margin: 0; font-size: 24px; font-weight: 700; }
    .content { padding: 28px 24px; color: #1E293B; line-height: 1.6; }
    .badge { display: inline-block; padding: 6px 12px; border-radius: 6px; font-size: 13px; font-weight: bold; margin-bottom: 16px; }
    .badge-hoy { background-color: #FEE2E2; color: #DC2626; border: 1px solid #F87171; }
    .badge-prox { background-color: #FEF3C7; color: #D97706; border: 1px solid #FCD34D; }
    .card-info { background-color: #F1F5F9; border-radius: 8px; padding: 16px; margin: 20px 0; border-left: 4px solid #2E7D32; }
    .info-row { display: flex; justify-content: space-between; margin-bottom: 8px; font-size: 15px; gap: 12px; }
    .info-label { color: #64748B; font-weight: 500; }
    .info-val { font-weight: 700; color: #0F172A; text-align: right; }
    .cuota-destacada { font-size: 22px; color: #2E7D32; font-weight: 800; }
    .footer { padding: 18px 24px; background-color: #F8FAFC; text-align: center; font-size: 12px; color: #94A3B8; border-top: 1px solid #E2E8F0; }
  </style>
</head>
<body>
  <div class="container">
    <div class="header">
      <h1>AgendaTenis</h1>
      <p style="margin: 4px 0 0 0; opacity: 0.9; font-size: 14px;">Gestión de Clases y Entrenamientos</p>
    </div>
    <div class="content">
      <span class="badge ${badgeClass}">${badgeText}</span>
      <p style="font-size: 16px;">Estimado/a <strong>${nombreHtml}</strong>,</p>
      <p>${motivoHtml}</p>

      <div class="card-info">
        <div class="info-row">
          <span class="info-label">Jugador:</span>
          <span class="info-val">${nombreHtml}</span>
        </div>
        <div class="info-row">
          <span class="info-label">Concepto:</span>
          <span class="info-val">${conceptoHtml}</span>
        </div>
        <div class="info-row">
          <span class="info-label">Fecha de vencimiento:</span>
          <span class="info-val">${fechaHtml}</span>
        </div>
        <div class="info-row" style="margin-top: 12px; border-top: 1px dashed #CBD5E1; padding-top: 10px;">
          <span class="info-label" style="align-self: center;">Monto a pagar:</span>
          <span class="cuota-destacada">$${valorFormateado}</span>
        </div>
      </div>

      <p style="font-size: 14px; color: #475569;">
        Por favor, coordina el registro de tu pago con tu coach responsable para mantener tu cupo y horarios asignados.
      </p>
    </div>
    <div class="footer">
      AgendaTenis &bull; Notificación generada automáticamente
    </div>
  </div>
</body>
</html>`;

  return { subject, textoPlano, htmlBody };
}

async function sendEmailViaResend(
  fetchFn: typeof fetch,
  sleepFn: (ms: number) => Promise<void>,
  params: {
    resendApiKey: string;
    from: string;
    to: string;
    subject: string;
    html: string;
    text: string;
  },
): Promise<{ ok: true; providerId: string } | { ok: false; error: string }> {
  const maxAttempts = 2;

  for (let attempt = 1; attempt <= maxAttempts; attempt++) {
    let response: Response;
    try {
      response = await fetchFn("https://api.resend.com/emails", {
        method: "POST",
        headers: {
          Authorization: `Bearer ${params.resendApiKey}`,
          "Content-Type": "application/json",
        },
        body: JSON.stringify({
          from: params.from,
          to: [params.to],
          subject: params.subject,
          html: params.html,
          text: params.text,
        }),
      });
    } catch (networkErr: unknown) {
      const errMsg =
        networkErr instanceof Error ? networkErr.message : "Error de red";
      return {
        ok: false,
        error: `Excepción de red al contactar Resend: ${errMsg}`.slice(0, 500),
      };
    }

    const rawText = await response.text();
    let parsed: (ResendSuccessResponse & ResendErrorResponse) | null = null;
    if (rawText.trim().length > 0) {
      try {
        parsed = JSON.parse(rawText);
      } catch {
        parsed = null;
      }
    }

    if (response.ok && parsed?.id) {
      return { ok: true, providerId: String(parsed.id) };
    }

    if (response.status === 429 && attempt < maxAttempts) {
      const retryAfterSec = Number(response.headers.get("retry-after") ?? "1");
      const delayMs = Number.isFinite(retryAfterSec)
        ? Math.min(Math.max(retryAfterSec * 1000, 300), 2500)
        : 1000;
      await sleepFn(delayMs);
      continue;
    }

    const detail =
      parsed?.message ||
      (rawText.trim().length > 0 ? rawText.trim().slice(0, 200) : "") ||
      `HTTP ${response.status}`;
    return {
      ok: false,
      error: `Resend HTTP ${response.status}: ${detail}`.slice(0, 500),
    };
  }

  return { ok: false, error: "Resend error desconocido tras reintento." };
}

export function createReminderHandler(deps: HandlerDeps) {
  const fetchFn = deps.fetchFn ?? fetch;
  const sleepFn = deps.sleepFn ?? defaultSleep;
  const nowFn = deps.nowFn ?? (() => new Date());

  return async (req: Request): Promise<Response> => {
    if (req.method === "OPTIONS") {
      return new Response("ok", { headers: corsHeaders });
    }

    if (req.method !== "POST") {
      return new Response(
        JSON.stringify({ error: "Método no permitido. Use POST." }),
        { status: 405, headers: { ...corsHeaders, ...jsonHeaders } },
      );
    }

    try {
      const env = deps.getEnv();
      const supabaseUrl = (env.supabaseUrl ?? "").trim();
      const supabaseServiceKey = (env.supabaseServiceRoleKey ?? "").trim();
      const resendApiKey = (env.resendApiKey ?? "").trim();
      const senderEmail =
        sanitizeHeaderValue((env.resendFromEmail ?? "").trim()) ||
        "AgendaTenis <onboarding@resend.dev>";

      if (!supabaseUrl || !supabaseServiceKey) {
        return new Response(
          JSON.stringify({
            error: "Variables de entorno de Supabase no configuradas.",
          }),
          { status: 500, headers: { ...corsHeaders, ...jsonHeaders } },
        );
      }

      const isServerAuth = isAuthorized(req, env);
      const bearerToken = extractBearerToken(req.headers.get("authorization"));
      let callerProfile: UsuarioAuthPerfil | null = null;
      let supabaseClientCache: SupabaseRpcClient | null = null;

      const getSupabaseClient = () => {
        if (!supabaseClientCache) {
          supabaseClientCache = deps.createSupabaseClient(
            supabaseUrl,
            supabaseServiceKey,
          );
        }
        return supabaseClientCache;
      };

      if (!isServerAuth) {
        if (!bearerToken) {
          return new Response(
            JSON.stringify({ error: "No autorizado." }),
            { status: 401, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        const supabase = getSupabaseClient();
        if (!supabase.getUserByJwt || !supabase.getUsuarioByAuthId) {
          return new Response(
            JSON.stringify({ error: "No autorizado." }),
            { status: 401, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        const authUser = await supabase.getUserByJwt(bearerToken);
        if (!authUser?.id) {
          return new Response(
            JSON.stringify({
              error: "Tu sesión ha expirado. Inicia sesión nuevamente.",
            }),
            { status: 401, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        callerProfile = await supabase.getUsuarioByAuthId(authUser.id);
        if (!callerProfile || callerProfile.estado !== "ACTIVO") {
          return new Response(
            JSON.stringify({
              error: "No tienes permisos para enviar recordatorios de pago.",
            }),
            { status: 403, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }
      }

      const bodyValidation = await parseAndValidateRequestBody(req);
      if (!bodyValidation.ok) {
        return new Response(
          JSON.stringify({ error: bodyValidation.error }),
          {
            status: bodyValidation.status,
            headers: { ...corsHeaders, ...jsonHeaders },
          },
        );
      }

      // Usuarios autenticados desde la app solo pueden enviar recordatorio a un jugador específico
      if (!isServerAuth && !bodyValidation.jugadorId) {
        return new Response(
          JSON.stringify({
            error: "Se requiere indicar el jugador para el envío manual.",
          }),
          { status: 403, headers: { ...corsHeaders, ...jsonHeaders } },
        );
      }

      if (!resendApiKey) {
        return new Response(
          JSON.stringify({
            error:
              "RESEND_API_KEY no configurada. Configure la clave en Supabase Secrets.",
          }),
          { status: 500, headers: { ...corsHeaders, ...jsonHeaders } },
        );
      }

      const supabase = getSupabaseClient();

      // --- FLUJO MANUAL INDIVIDUAL (desde botón en ficha del jugador) ---
      if (bodyValidation.jugadorId) {
        if (!supabase.getJugadorById) {
          return new Response(
            JSON.stringify({
              error: "Consulta de jugador no disponible en el servidor.",
            }),
            { status: 500, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        const jugador = await supabase.getJugadorById(bodyValidation.jugadorId);
        if (!jugador) {
          return new Response(
            JSON.stringify({ error: "Jugador no encontrado." }),
            { status: 404, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        if (callerProfile) {
          const esAdmin = callerProfile.rol === "ADMIN";
          const esPrincipal =
            callerProfile.rol === "COACH" && callerProfile.es_coach_principal;
          const esPropietario = jugador.coach_id === callerProfile.id;
          if (!esAdmin && !esPrincipal && !esPropietario) {
            return new Response(
              JSON.stringify({
                error:
                  "No tienes permisos para enviar recordatorios a jugadores de otro entrenador.",
              }),
              { status: 403, headers: { ...corsHeaders, ...jsonHeaders } },
            );
          }
        }

        if (jugador.estado !== "ACTIVO") {
          return new Response(
            JSON.stringify({
              error:
                "No se puede enviar un recordatorio porque el jugador está inactivo.",
            }),
            { status: 400, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        const correoNorm = String(jugador.correo ?? "").trim().toLowerCase();
        if (!isValidEmail(correoNorm)) {
          return new Response(
            JSON.stringify({
              error:
                "El jugador no tiene un correo electrónico válido registrado.",
            }),
            { status: 400, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        const valorMensual = Number(jugador.valor_mensual);
        if (!Number.isFinite(valorMensual) || valorMensual <= 0) {
          return new Response(
            JSON.stringify({
              error: "El jugador no tiene una cuota mensual válida configurada.",
            }),
            { status: 400, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        const { data: calcData, error: calcError } = await supabase.rpc<
          CalculoPagoRow[] | CalculoPagoRow
        >("calcular_proxima_fecha_pago", { p_jugador_id: jugador.id });

        if (calcError) {
          return new Response(
            JSON.stringify({
              error: "No se pudo consultar el estado de pago del jugador.",
            }),
            { status: 500, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        const calcRow = Array.isArray(calcData) ? calcData[0] : calcData;
        if (!calcRow?.proxima_fecha) {
          return new Response(
            JSON.stringify({
              error: "No existe información de pago calculable para este jugador.",
            }),
            { status: 400, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        const diasAnticipacion = supabase.getDiasAnticipacion
          ? await supabase.getDiasAnticipacion(jugador.coach_id)
          : 3;
        const hoyIso = getGuayaquilDateIso(nowFn());
        const proximaFechaIso = String(calcRow.proxima_fecha).slice(0, 10);
        const diasRestantes = diffDaysIso(hoyIso, proximaFechaIso);

        if (diasRestantes > diasAnticipacion) {
          return new Response(
            JSON.stringify({
              error: `El jugador se encuentra al día en sus pagos (próximo vencimiento: ${proximaFechaIso}). No tiene un pago pendiente para recordar.`,
            }),
            { status: 409, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        const tipoRecordatorio: "PROXIMO" | "HOY" | "VENCIDO" =
          diasRestantes < 0
            ? "VENCIDO"
            : diasRestantes === 0
              ? "HOY"
              : "PROXIMO";

        const asunto =
          tipoRecordatorio === "VENCIDO"
            ? "Recordatorio de pago vencido - AgendaTenis"
            : tipoRecordatorio === "HOY"
              ? "Recordatorio de pago: hoy inicia tu siguiente periodo mensual - AgendaTenis"
              : "Se aproxima el final de tu periodo mensual - AgendaTenis";

        const motivo =
          tipoRecordatorio === "VENCIDO"
            ? `Tu cuota mensual venció el ${proximaFechaIso} (hace ${Math.abs(diasRestantes)} día(s)). Por favor realiza el pago correspondiente al periodo pendiente.`
            : tipoRecordatorio === "HOY"
              ? "Tu periodo mensual finaliza hoy. Por favor realiza el pago correspondiente al siguiente mes."
              : `Tu periodo mensual está próximo a finalizar (en ${diasRestantes} día(s)). Por favor prepárate para pagar el siguiente mes.`;

        const candidatoManual: JugadorRecordatorio = {
          jugador_id: jugador.id,
          nombre: jugador.nombre,
          correo: correoNorm,
          valor_mensual: valorMensual,
          coach_id: jugador.coach_id,
          fecha_ancla: String(calcRow.fecha_ancla ?? proximaFechaIso).slice(0, 10),
          proxima_fecha: proximaFechaIso,
          dias_restantes: diasRestantes,
          tipo_recordatorio: tipoRecordatorio,
          asunto,
          motivo,
        };

        const { subject, textoPlano, htmlBody } =
          buildReminderEmailContent(candidatoManual);

        const { data: envioId, error: regError } = await supabase.rpc<
          string | null
        >("registrar_intento_envio", {
          p_jugador_id: candidatoManual.jugador_id,
          p_tipo: candidatoManual.tipo_recordatorio,
          p_ciclo: candidatoManual.proxima_fecha,
          p_correo: correoNorm,
          p_valor: candidatoManual.valor_mensual,
          p_asunto: subject,
          p_mensaje: textoPlano,
        });

        if (regError) {
          return new Response(
            JSON.stringify({
              error: `No se pudo registrar el intento de envío: ${regError.message ?? "Error BD"}`,
            }),
            { status: 500, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        if (!envioId) {
          return new Response(
            JSON.stringify({
              error: `Ya se envió un recordatorio de pago para este periodo (${proximaFechaIso}) o hay un envío en curso. No se generó un correo duplicado.`,
            }),
            { status: 409, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        const sendResult = await sendEmailViaResend(fetchFn, sleepFn, {
          resendApiKey,
          from: senderEmail,
          to: correoNorm,
          subject,
          html: htmlBody,
          text: textoPlano,
        });

        if (!sendResult.ok) {
          await supabase.rpc("marcar_envio_fallido", {
            p_envio_id: envioId,
            p_error: sendResult.error,
          });
          return new Response(
            JSON.stringify({
              error: `No se pudo enviar el correo: ${sendResult.error}`,
            }),
            { status: 502, headers: { ...corsHeaders, ...jsonHeaders } },
          );
        }

        await supabase.rpc("confirmar_envio_exitoso", {
          p_envio_id: envioId,
          p_proveedor_id: sendResult.providerId,
        });

        return new Response(
          JSON.stringify({
            status: "ok",
            origen: bodyValidation.origen,
            enviado: true,
            jugador_id: jugador.id,
            jugador: jugador.nombre,
            correo: correoNorm,
            tipo: tipoRecordatorio,
            ciclo_fecha_pago: proximaFechaIso,
            proveedor_id: sendResult.providerId,
            mensaje: `Recordatorio de pago enviado correctamente a ${correoNorm}.`,
          }),
          { status: 200, headers: { ...corsHeaders, ...jsonHeaders } },
        );
      }

      // --- FLUJO AUTOMÁTICO PROGRAMADO (pg_cron diario - sin modificaciones) ---
      const { data: candidatos, error: rpcError } = await supabase.rpc<
        JugadorRecordatorio[]
      >("obtener_jugadores_para_recordatorio");

      if (rpcError) {
        console.error(
          "Error al ejecutar obtener_jugadores_para_recordatorio:",
          rpcError,
        );
        return new Response(
          JSON.stringify({
            error: "Error al calcular recordatorios en base de datos.",
            detalle: rpcError.message ?? "Error RPC",
          }),
          { status: 500, headers: { ...corsHeaders, ...jsonHeaders } },
        );
      }

      const listaCandidatos: JugadorRecordatorio[] = Array.isArray(candidatos)
        ? candidatos
        : [];

      console.log(
        `Evaluando ${listaCandidatos.length} candidato(s) [origen=${bodyValidation.origen}] en America/Guayaquil...`,
      );

      const resultados: Array<Record<string, unknown>> = [];
      let exitosos = 0;
      let omitidos = 0;
      let fallidos = 0;

      for (let i = 0; i < listaCandidatos.length; i++) {
        const candidato = listaCandidatos[i];
        const correoNorm = String(candidato.correo ?? "").trim().toLowerCase();
        let envioId: string | null = null;

        try {
          const { subject, textoPlano, htmlBody } =
            buildReminderEmailContent(candidato);

          const { data: registeredId, error: regError } = await supabase.rpc<
            string | null
          >("registrar_intento_envio", {
            p_jugador_id: candidato.jugador_id,
            p_tipo: candidato.tipo_recordatorio,
            p_ciclo: candidato.proxima_fecha,
            p_correo: correoNorm,
            p_valor: candidato.valor_mensual,
            p_asunto: subject,
            p_mensaje: textoPlano,
          });

          if (regError) {
            console.error(
              `Error al registrar intento para jugador ${candidato.jugador_id}:`,
              regError,
            );
            fallidos++;
            resultados.push({
              jugador_id: candidato.jugador_id,
              jugador: candidato.nombre,
              correo: correoNorm,
              tipo: candidato.tipo_recordatorio,
              estado: "FALLIDO",
              error: regError.message ?? "Error al registrar intento",
            });
            continue;
          }

          envioId = registeredId;
          if (!envioId) {
            omitidos++;
            resultados.push({
              jugador_id: candidato.jugador_id,
              jugador: candidato.nombre,
              correo: correoNorm,
              tipo: candidato.tipo_recordatorio,
              estado: "OMITIDO",
              motivo:
                "Envío ya confirmado previamente, en curso o límite de reintentos alcanzado.",
            });
            continue;
          }

          if (!isValidEmail(correoNorm)) {
            const errorMsg = "Correo electrónico del jugador inválido.";
            await supabase.rpc("marcar_envio_fallido", {
              p_envio_id: envioId,
              p_error: errorMsg,
            });
            fallidos++;
            resultados.push({
              jugador_id: candidato.jugador_id,
              jugador: candidato.nombre,
              correo: correoNorm,
              tipo: candidato.tipo_recordatorio,
              estado: "FALLIDO",
              error: errorMsg,
            });
            continue;
          }

          const sendResult = await sendEmailViaResend(fetchFn, sleepFn, {
            resendApiKey,
            from: senderEmail,
            to: correoNorm,
            subject,
            html: htmlBody,
            text: textoPlano,
          });

          if (sendResult.ok) {
            const { error: confirmError } = await supabase.rpc(
              "confirmar_envio_exitoso",
              {
                p_envio_id: envioId,
                p_proveedor_id: sendResult.providerId,
              },
            );
            if (confirmError) {
              console.error(
                `Advertencia al confirmar envio ${envioId}:`,
                confirmError,
              );
            }

            exitosos++;
            resultados.push({
              jugador_id: candidato.jugador_id,
              jugador: candidato.nombre,
              correo: correoNorm,
              tipo: candidato.tipo_recordatorio,
              estado: "ENVIADO",
              proveedor_id: sendResult.providerId,
            });
          } else {
            await supabase.rpc("marcar_envio_fallido", {
              p_envio_id: envioId,
              p_error: sendResult.error,
            });

            fallidos++;
            resultados.push({
              jugador_id: candidato.jugador_id,
              jugador: candidato.nombre,
              correo: correoNorm,
              tipo: candidato.tipo_recordatorio,
              estado: "FALLIDO",
              error: sendResult.error,
            });
          }

          if (i < listaCandidatos.length - 1) {
            await sleepFn(RATE_LIMIT_DELAY_MS);
          }
        } catch (playerErr: unknown) {
          const message =
            playerErr instanceof Error
              ? playerErr.message
              : "Excepción inesperada procesando jugador";
          if (envioId) {
            await supabase.rpc("marcar_envio_fallido", {
              p_envio_id: envioId,
              p_error: message.slice(0, 500),
            });
          }
          console.error(
            `Error aislado procesando jugador ${candidato.jugador_id}:`,
            message,
          );
          fallidos++;
          resultados.push({
            jugador_id: candidato.jugador_id,
            jugador: candidato.nombre,
            correo: correoNorm,
            tipo: candidato.tipo_recordatorio,
            estado: "FALLIDO",
            error: message.slice(0, 500),
          });
        }
      }

      return new Response(
        JSON.stringify({
          status: "ok",
          origen: bodyValidation.origen,
          evaluados: listaCandidatos.length,
          enviados: exitosos,
          omitidos,
          fallidos,
          zona_horaria: "America/Guayaquil",
          detalles: resultados,
        }),
        { status: 200, headers: { ...corsHeaders, ...jsonHeaders } },
      );
    } catch (err: unknown) {
      const message =
        err instanceof Error ? err.message : "Error interno desconocido";
      console.error("Error no controlado en Edge Function:", message);
      return new Response(
        JSON.stringify({
          error: "Error interno en el procesamiento.",
        }),
        { status: 500, headers: { ...corsHeaders, ...jsonHeaders } },
      );
    }
  };
}
