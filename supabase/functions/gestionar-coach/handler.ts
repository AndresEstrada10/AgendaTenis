// ========================================================================
// Lógica pura y testeable de la Edge Function: gestionar-coach
// AgendaTenis — Creación y actualización segura de cuentas de COACH / COACH PRINCIPAL
// Utiliza privilegios administrativos únicamente en el backend (service_role).
// Nunca expone service_role ni contraseñas en el cliente Android.
// ========================================================================

export interface UsuarioPerfil {
  id: string;
  auth_user_id: string | null;
  nombre: string;
  correo: string;
  rol: "ADMIN" | "COACH";
  estado: "ACTIVO" | "INACTIVO";
  es_coach_principal: boolean;
}

export interface GestionarCoachEnv {
  supabaseUrl?: string;
  supabaseServiceRoleKey?: string;
}

export interface SupabaseAdminGateway {
  getUserByJwt(jwt: string): Promise<{ id: string } | null>;
  getProfileByAuthId(authUserId: string): Promise<UsuarioPerfil | null>;
  getProfileById(usuarioId: string): Promise<UsuarioPerfil | null>;
  getProfileByEmail(correo: string): Promise<UsuarioPerfil | null>;
  createAuthUser(params: {
    email: string;
    password: string;
    nombre: string;
  }): Promise<{ ok: true; authUserId: string } | { ok: false; status: number; error: string }>;
  updateAuthUser(
    authUserId: string,
    params: { email?: string; password?: string; nombre?: string },
  ): Promise<{ ok: true } | { ok: false; status: number; error: string }>;
  deleteAuthUser(authUserId: string): Promise<void>;
  upsertCoachProfile(params: {
    authUserId: string;
    nombre: string;
    correo: string;
    estado: "ACTIVO" | "INACTIVO";
    esCoachPrincipal: boolean;
  }): Promise<{ ok: true; usuario: UsuarioPerfil } | { ok: false; error: string }>;
  updateCoachProfile(
    usuarioId: string,
    params: {
      nombre: string;
      correo: string;
      estado: "ACTIVO" | "INACTIVO";
      esCoachPrincipal: boolean;
    },
  ): Promise<{ ok: true; usuario: UsuarioPerfil } | { ok: false; error: string }>;
}

export interface GestionarCoachDeps {
  getEnv: () => GestionarCoachEnv;
  createGateway: (url: string, serviceRoleKey: string) => SupabaseAdminGateway;
}

const EMAIL_REGEX =
  /^[^\s@<>()[\]\\,;:\"]+@[^\s@<>()[\]\\,;:\"]+\.[^\s@<>()[\]\\,;:\"]{2,}$/;

const corsHeaders = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Headers":
    "authorization, x-client-info, apikey, content-type",
  "Access-Control-Allow-Methods": "POST, PATCH, OPTIONS",
};

const jsonHeaders = {
  "Content-Type": "application/json; charset=utf-8",
  "Cache-Control": "no-store",
};

function jsonResponse(status: number, payload: unknown): Response {
  return new Response(JSON.stringify(payload), {
    status,
    headers: { ...corsHeaders, ...jsonHeaders },
  });
}

function extractBearerToken(authHeader: string | null): string {
  if (!authHeader) return "";
  const match = authHeader.trim().match(/^Bearer\s+(.+)$/i);
  return match ? match[1].trim() : "";
}

export function isValidEmail(email: string): boolean {
  const trimmed = email.trim();
  if (!trimmed || trimmed.length > 254 || /[\r\n\s]/.test(trimmed)) {
    return false;
  }
  return EMAIL_REGEX.test(trimmed);
}

function normalizeEstado(raw: unknown): "ACTIVO" | "INACTIVO" | null {
  if (raw === undefined || raw === null) return "ACTIVO";
  if (typeof raw !== "string") return null;
  const upper = raw.trim().toUpperCase();
  if (upper === "ACTIVO" || upper === "INACTIVO") return upper;
  return null;
}

export function createGestionarCoachHandler(deps: GestionarCoachDeps) {
  return async (req: Request): Promise<Response> => {
    if (req.method === "OPTIONS") {
      return new Response("ok", { headers: corsHeaders });
    }

    if (req.method !== "POST" && req.method !== "PATCH") {
      return jsonResponse(405, {
        error: "Método no permitido. Use POST o PATCH.",
      });
    }

    try {
      const env = deps.getEnv();
      const supabaseUrl = (env.supabaseUrl ?? "").trim();
      const serviceRoleKey = (env.supabaseServiceRoleKey ?? "").trim();

      if (!supabaseUrl || !serviceRoleKey) {
        return jsonResponse(500, {
          error: "Configuración del servidor Supabase incompleta.",
        });
      }

      const jwt = extractBearerToken(req.headers.get("authorization"));
      if (!jwt) {
        return jsonResponse(401, {
          error: "Se requiere una sesión autenticada de administrador.",
        });
      }

      const gateway = deps.createGateway(supabaseUrl, serviceRoleKey);
      const callerAuth = await gateway.getUserByJwt(jwt);
      if (!callerAuth?.id) {
        return jsonResponse(401, {
          error: "Tu sesión ha expirado. Inicia sesión nuevamente.",
        });
      }

      const callerProfile = await gateway.getProfileByAuthId(callerAuth.id);
      if (
        !callerProfile ||
        callerProfile.rol !== "ADMIN" ||
        callerProfile.estado !== "ACTIVO"
      ) {
        return jsonResponse(403, {
          error: "Solo un administrador activo puede gestionar cuentas de coaches.",
        });
      }

      let rawBody: unknown;
      try {
        rawBody = await req.json();
      } catch {
        return jsonResponse(400, {
          error: "El cuerpo JSON de la solicitud es inválido.",
        });
      }

      if (
        typeof rawBody !== "object" ||
        rawBody === null ||
        Array.isArray(rawBody)
      ) {
        return jsonResponse(400, {
          error: "El cuerpo de la solicitud debe ser un objeto JSON.",
        });
      }

      const body = rawBody as Record<string, unknown>;
      const accion =
        typeof body.accion === "string"
          ? body.accion.trim().toLowerCase()
          : req.method === "PATCH"
            ? "actualizar"
            : "crear";

      if (body.rol !== undefined && String(body.rol).toUpperCase() !== "COACH") {
        return jsonResponse(403, {
          error: "Esta operación únicamente permite gestionar cuentas con rol COACH o COACH PRINCIPAL.",
        });
      }

      const nombre = typeof body.nombre === "string" ? body.nombre.trim() : "";
      const correo =
        typeof body.correo === "string" ? body.correo.trim().toLowerCase() : "";
      const contrasena =
        typeof body.contrasena === "string" ? body.contrasena : "";
      const estado = normalizeEstado(body.estado);
      const esCoachPrincipal = Boolean(body.es_coach_principal === true);

      if (!nombre || !correo) {
        return jsonResponse(400, {
          error: "El nombre y el correo electrónico son obligatorios.",
        });
      }
      if (!isValidEmail(correo)) {
        return jsonResponse(400, {
          error: "El correo electrónico no tiene un formato válido.",
        });
      }
      if (!estado) {
        return jsonResponse(400, {
          error: "El estado debe ser ACTIVO o INACTIVO.",
        });
      }

      if (accion === "crear") {
        if (contrasena.length < 6) {
          return jsonResponse(400, {
            error: "La contraseña debe tener al menos 6 caracteres.",
          });
        }

        const existingEmail = await gateway.getProfileByEmail(correo);
        if (existingEmail) {
          return jsonResponse(409, {
            error: "El correo ya está registrado en el sistema.",
          });
        }

        const authCreated = await gateway.createAuthUser({
          email: correo,
          password: contrasena,
          nombre,
        });

        if (!authCreated.ok) {
          return jsonResponse(authCreated.status, {
            error: authCreated.error,
          });
        }

        const profileResult = await gateway.upsertCoachProfile({
          authUserId: authCreated.authUserId,
          nombre,
          correo,
          estado,
          esCoachPrincipal,
        });

        if (!profileResult.ok) {
          await gateway.deleteAuthUser(authCreated.authUserId);
          return jsonResponse(500, {
            error: `No se pudo crear el perfil del coach: ${profileResult.error}`,
          });
        }

        return jsonResponse(201, { usuario: profileResult.usuario });
      }

      if (accion === "actualizar") {
        const usuarioId =
          typeof body.usuario_id === "string" ? body.usuario_id.trim() : "";
        if (!usuarioId) {
          return jsonResponse(400, {
            error: "El campo usuario_id es obligatorio para actualizar.",
          });
        }

        const existente = await gateway.getProfileById(usuarioId);
        if (!existente) {
          return jsonResponse(404, {
            error: "Coach no encontrado.",
          });
        }
        if (existente.rol !== "COACH") {
          return jsonResponse(403, {
            error: "No se puede modificar una cuenta de administrador desde este módulo.",
          });
        }

        if (contrasena.length > 0 && contrasena.length < 6) {
          return jsonResponse(400, {
            error: "La nueva contraseña debe tener al menos 6 caracteres.",
          });
        }

        const duplicado = await gateway.getProfileByEmail(correo);
        if (duplicado && duplicado.id !== existente.id) {
          return jsonResponse(409, {
            error: "El correo ya está registrado por otro usuario.",
          });
        }

        const correoCambio =
          existente.correo.trim().toLowerCase() !== correo;
        const nombreCambio = existente.nombre.trim() !== nombre;

        if (existente.auth_user_id) {
          if (correoCambio || contrasena.length > 0 || nombreCambio) {
            const authUpdated = await gateway.updateAuthUser(
              existente.auth_user_id,
              {
                ...(correoCambio ? { email: correo } : {}),
                ...(contrasena.length > 0 ? { password: contrasena } : {}),
                nombre,
              },
            );
            if (!authUpdated.ok) {
              return jsonResponse(authUpdated.status, {
                error: authUpdated.error,
              });
            }
          }
        } else if (contrasena.length >= 6) {
          // Reparar cuenta legada sin auth_user_id si el admin proporciona contraseña
          const authCreated = await gateway.createAuthUser({
            email: correo,
            password: contrasena,
            nombre,
          });
          if (!authCreated.ok) {
            return jsonResponse(authCreated.status, {
              error: authCreated.error,
            });
          }
          const linked = await gateway.upsertCoachProfile({
            authUserId: authCreated.authUserId,
            nombre,
            correo,
            estado,
            esCoachPrincipal,
          });
          if (!linked.ok) {
            await gateway.deleteAuthUser(authCreated.authUserId);
            return jsonResponse(500, { error: linked.error });
          }
          return jsonResponse(200, { usuario: linked.usuario });
        }

        const updatedProfile = await gateway.updateCoachProfile(existente.id, {
          nombre,
          correo,
          estado,
          esCoachPrincipal,
        });

        if (!updatedProfile.ok) {
          return jsonResponse(500, {
            error: updatedProfile.error,
          });
        }

        return jsonResponse(200, { usuario: updatedProfile.usuario });
      }

      return jsonResponse(400, {
        error: "Acción inválida. Use 'crear' o 'actualizar'.",
      });
    } catch (err: unknown) {
      const msg = err instanceof Error ? err.message : "Error interno";
      console.error("Error no controlado en gestionar-coach:", msg);
      return jsonResponse(500, {
        error: "Error interno al procesar la solicitud.",
      });
    }
  };
}
