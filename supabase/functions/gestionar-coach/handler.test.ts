import test from "node:test";
import assert from "node:assert/strict";
import {
  createGestionarCoachHandler,
  type SupabaseAdminGateway,
  type UsuarioPerfil,
} from "./handler.ts";

function makeBaseEnv() {
  return {
    supabaseUrl: "https://ejemplo.supabase.co",
    supabaseServiceRoleKey: "service_role_test_key",
  };
}

function makeGateway(overrides: Partial<SupabaseAdminGateway> = {}): SupabaseAdminGateway {
  const adminProfile: UsuarioPerfil = {
    id: "user_admin_1",
    auth_user_id: "auth-admin-1",
    nombre: "Andres Estrada",
    correo: "andres@agendatenis.com",
    rol: "ADMIN",
    estado: "ACTIVO",
    es_coach_principal: false,
  };

  return {
    getUserByJwt: async (jwt) => (jwt === "valid_admin_jwt" ? { id: "auth-admin-1" } : null),
    getProfileByAuthId: async (authId) => (authId === "auth-admin-1" ? adminProfile : null),
    getProfileById: async () => null,
    getProfileByEmail: async () => null,
    createAuthUser: async () => ({ ok: true, authUserId: "auth-new-coach-uuid" }),
    updateAuthUser: async () => ({ ok: true }),
    deleteAuthUser: async () => {},
    upsertCoachProfile: async ({ authUserId, nombre, correo, estado, esCoachPrincipal }) => ({
      ok: true,
      usuario: {
        id: "user_coach_new",
        auth_user_id: authUserId,
        nombre,
        correo,
        rol: "COACH",
        estado,
        es_coach_principal: esCoachPrincipal,
      },
    }),
    updateCoachProfile: async (usuarioId, { nombre, correo, estado, esCoachPrincipal }) => ({
      ok: true,
      usuario: {
        id: usuarioId,
        auth_user_id: "auth-coach-2",
        nombre,
        correo,
        rol: "COACH",
        estado,
        es_coach_principal: esCoachPrincipal,
      },
    }),
    ...overrides,
  };
}

test("rechaza solicitudes sin token o de usuarios que no son ADMIN", async () => {
  const handler = createGestionarCoachHandler({
    getEnv: makeBaseEnv,
    createGateway: () =>
      makeGateway({
        getUserByJwt: async (jwt) => (jwt === "coach_jwt" ? { id: "auth-coach-1" } : null),
        getProfileByAuthId: async () => ({
          id: "user_coach_1",
          auth_user_id: "auth-coach-1",
          nombre: "Jorge",
          correo: "jorge@agendatenis.com",
          rol: "COACH",
          estado: "ACTIVO",
          es_coach_principal: true,
        }),
      }),
  });

  const resSinToken = await handler(
    new Request("https://fn.test/gestionar-coach", {
      method: "POST",
      body: JSON.stringify({ nombre: "Nuevo", correo: "n@a.com", contrasena: "password1" }),
    }),
  );
  assert.equal(resSinToken.status, 401);

  const resCoachPrincipal = await handler(
    new Request("https://fn.test/gestionar-coach", {
      method: "POST",
      headers: {
        Authorization: "Bearer coach_jwt",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({ nombre: "Nuevo", correo: "n@a.com", contrasena: "password1" }),
    }),
  );
  assert.equal(resCoachPrincipal.status, 403);
});

test("crea coach principal con Auth confirmado y nunca escala a ADMIN", async () => {
  let createdAuthPayload: Record<string, unknown> | null = null;
  const handler = createGestionarCoachHandler({
    getEnv: makeBaseEnv,
    createGateway: () =>
      makeGateway({
        createAuthUser: async (params) => {
          createdAuthPayload = params;
          return { ok: true, authUserId: "uuid-coach-principal" };
        },
      }),
  });

  const res = await handler(
    new Request("https://fn.test/gestionar-coach", {
      method: "POST",
      headers: {
        Authorization: "Bearer valid_admin_jwt",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        accion: "crear",
        nombre: "Carlos Mendoza",
        correo: "Carlos.Mendoza@AgendaTenis.com",
        contrasena: "CoachPass123",
        estado: "ACTIVO",
        es_coach_principal: true,
      }),
    }),
  );

  assert.equal(res.status, 201);
  const body = await res.json();
  assert.equal(body.usuario.rol, "COACH");
  assert.equal(body.usuario.es_coach_principal, true);
  assert.equal(body.usuario.correo, "carlos.mendoza@agendatenis.com");
  assert.equal(createdAuthPayload?.email, "carlos.mendoza@agendatenis.com");
});

test("hace rollback en Auth si falla la creación del perfil en base de datos", async () => {
  let deletedAuthId: string | null = null;
  const handler = createGestionarCoachHandler({
    getEnv: makeBaseEnv,
    createGateway: () =>
      makeGateway({
        upsertCoachProfile: async () => ({ ok: false, error: "db error" }),
        deleteAuthUser: async (id) => {
          deletedAuthId = id;
        },
      }),
  });

  const res = await handler(
    new Request("https://fn.test/gestionar-coach", {
      method: "POST",
      headers: {
        Authorization: "Bearer valid_admin_jwt",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        accion: "crear",
        nombre: "Laura Vega",
        correo: "laura@agendatenis.com",
        contrasena: "password123",
      }),
    }),
  );

  assert.equal(res.status, 500);
  assert.equal(deletedAuthId, "auth-new-coach-uuid");
});

test("actualiza correo y es_coach_principal sincronizando Auth y perfil", async () => {
  let authUpdateCall: Record<string, unknown> | null = null;
  const handler = createGestionarCoachHandler({
    getEnv: makeBaseEnv,
    createGateway: () =>
      makeGateway({
        getProfileById: async () => ({
          id: "user_coach_2",
          auth_user_id: "auth-coach-2",
          nombre: "Mariana Silva",
          correo: "mariana@agendatenis.com",
          rol: "COACH",
          estado: "ACTIVO",
          es_coach_principal: false,
        }),
        updateAuthUser: async (authId, params) => {
          authUpdateCall = { authId, ...params };
          return { ok: true };
        },
      }),
  });

  const res = await handler(
    new Request("https://fn.test/gestionar-coach", {
      method: "POST",
      headers: {
        Authorization: "Bearer valid_admin_jwt",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        accion: "actualizar",
        usuario_id: "user_coach_2",
        nombre: "Mariana Silva",
        correo: "mariana.nueva@agendatenis.com",
        estado: "ACTIVO",
        es_coach_principal: true,
      }),
    }),
  );

  assert.equal(res.status, 200);
  const body = await res.json();
  assert.equal(body.usuario.es_coach_principal, true);
  assert.equal(body.usuario.correo, "mariana.nueva@agendatenis.com");
  assert.equal(authUpdateCall?.authId, "auth-coach-2");
  assert.equal(authUpdateCall?.email, "mariana.nueva@agendatenis.com");
});

test("bloquea intento de escalamiento a rol ADMIN", async () => {
  const handler = createGestionarCoachHandler({
    getEnv: makeBaseEnv,
    createGateway: () => makeGateway(),
  });

  const res = await handler(
    new Request("https://fn.test/gestionar-coach", {
      method: "POST",
      headers: {
        Authorization: "Bearer valid_admin_jwt",
        "Content-Type": "application/json",
      },
      body: JSON.stringify({
        accion: "crear",
        nombre: "Intento Admin",
        correo: "escalar@agendatenis.com",
        contrasena: "password123",
        rol: "ADMIN",
      }),
    }),
  );

  assert.equal(res.status, 403);
});
