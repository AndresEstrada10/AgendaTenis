# Infraestructura Backend de Recordatorios Automáticos — AgendaTenis

Esta carpeta contiene la solución completa de base de datos, funciones en la nube y automatización para el envío de recordatorios de pago por correo a los jugadores de **AgendaTenis**.

## Arquitectura

- **Base de Datos (Supabase PostgreSQL):**
  - Gestión de jugadores con valor mensual individual y correo electrónico.
  - Registro histórico de pagos.
  - Tabla de auditoría e idempotencia `recordatorios_envios` con RLS habilitado (lectura según rol, escritura exclusiva de `service_role`) para prevención de correos duplicados.
- **Supabase Cron (`pg_cron` + `pg_net` + Supabase Vault):**
  - Ejecución programada diaria a las `08:00 AM America/Guayaquil` (`13:00 UTC`).
  - Funciona de forma completamente autónoma, incluso cuando la aplicación móvil está cerrada.
- **Supabase Edge Function (`enviar-recordatorios`):**
  - Función Deno (TypeScript) que procesa los cálculos de vencimiento según la zona horaria `America/Guayaquil`.
  - Verifica autenticación mediante `x-cron-secret` / `Authorization: Bearer` contra `CRON_SECRET` o `SUPABASE_SERVICE_ROLE_KEY` (rechaza peticiones sin autorización o con `anon_key` con `401`).
  - Rechaza destinatarios o HTML enviados desde el cliente (`400 Bad Request`): siempre consulta los correos directamente desde PostgreSQL.
  - Escapa todo contenido dinámico en el HTML para evitar inyección.
  - Verifica las dos condiciones de recordatorio configuradas:
    1. **Aproximación de fecha (`PROXIMO`):** `dias_restantes > 0 AND dias_restantes <= dias_anticipacion` (1–7 días, default 3).
    2. **Mismo día (`HOY`):** `dias_restantes = 0` (fecha de pago alcanzada).
- **Servicio de Envío (Resend):**
  - Envío transaccional con manejo de rate limit (`HTTP 429`) y verificación estricta (`HTTP 200/201` + `id`).
  - Un fallo con un jugador se registra como `FALLIDO` (hasta 5 reintentos controlados) sin interrumpir el envío a los demás jugadores.

---

## Estructura de Archivos

```
supabase/
├── .env.example                                     # Plantilla de variables de entorno (sin secretos reales)
├── README.md                                        # Guía de configuración, despliegue y verificación
├── migrations/
│   ├── 20261122_initial_schema.sql                  # Tablas base, cálculos y recordatorios_envios
│   ├── 20261206_complete_schema_and_rls.sql         # Esquema completo, trigger Auth y RLS en todas las tablas
│   ├── 20261207_secure_reminders_and_cron.sql       # Endurecimiento de RPCs, permisos service_role y pg_cron con Vault
│   └── 20261210_coach_principal_horarios_y_auth.sql # Coach Principal persistente, horarios por jugador, historial_sesiones y cron seguro
└── functions/
    ├── enviar-recordatorios/
    │   ├── deno.json                                # Configuración del compilador Deno
    │   ├── handler.ts                               # Lógica segura y testeable de validación, HTML y envío
    │   └── index.ts                                 # Entrypoint Deno/Supabase
    └── gestionar-coach/
        ├── deno.json                                # Configuración del compilador Deno
        ├── handler.ts                               # Creación/edición segura de COACH y COACH PRINCIPAL (solo ADMIN)
        └── index.ts                                 # Entrypoint Deno/Supabase con Auth Admin API (`email_confirm: true`)
```

---

## Pasos para Despliegue y Configuración

### 1. Requisitos Previos
1. Proyecto creado en [Supabase](https://supabase.com).
2. Cuenta en [Resend](https://resend.com) con una API Key (`re_...`).
   - **Importante sobre el remitente:** Con `AgendaTenis <onboarding@resend.dev>`, Resend solo permite enviar correos al email dueño de tu cuenta de Resend. Para enviar recordatorios a los correos reales de cualquier jugador, verifica un dominio propio en Resend (Registros DNS SPF/DKIM) y configura `RESEND_FROM_EMAIL` con ese dominio (ej. `AgendaTenis <recordatorios@tudominio.com>`).
3. Supabase CLI instalado:
   ```bash
   npm install -g supabase
   ```

### 2. Vincular el Proyecto y Aplicar Migraciones
```bash
cd D:/ULEAM/2026-2-6to/AppMoviles/AgendaTenis
supabase login
supabase link --project-ref TU_PROJECT_REF
supabase db push
```
*(Alternativamente, ejecuta en orden los scripts de `supabase/migrations/` en el SQL Editor de Supabase: `20261122_initial_schema.sql`, `20261206_complete_schema_and_rls.sql` y `20261207_secure_reminders_and_cron.sql`.)*

### 3. Configurar Secretos de la Edge Function
Genera un secreto aleatorio largo para `CRON_SECRET` y configura los secretos en Supabase (nunca los subas a Git ni a la app Android):
```bash
supabase secrets set RESEND_API_KEY=re_tu_clave_secreta_de_resend
supabase secrets set RESEND_FROM_EMAIL="AgendaTenis <onboarding@resend.dev>"
supabase secrets set CRON_SECRET="tu_secreto_cron_largo_y_aleatorio"
```
*(Nota: `SUPABASE_URL` y `SUPABASE_SERVICE_ROLE_KEY` se inyectan automáticamente en Supabase Edge Functions.)*

### 4. Desplegar las Edge Functions
```bash
supabase functions deploy enviar-recordatorios
supabase functions deploy gestionar-coach
```
*Nota de seguridad: la verificación JWT está declarada por función en `supabase/config.jsonc`:*
- *`enviar-recordatorios` usa `verify_jwt: false` únicamente porque es invocada por `pg_cron` sin JWT de usuario y valida estrictamente `x-cron-secret` (Vault) o `SUPABASE_SERVICE_ROLE_KEY` con `timingSafeEqual` en cada petición (`401` si falla).*
- *`gestionar-coach` usa `verify_jwt: true` (verificación JWT en el gateway) además de validar internamente el token con `auth.getUser(jwt)` y exigir `rol = 'ADMIN'` y `estado = 'ACTIVO'` en `public.usuarios`.*

### 5. Configurar Supabase Vault para `pg_cron`
En el **SQL Editor** de Supabase, guarda la URL de tu proyecto y el **mismo** `CRON_SECRET` en Vault para que el cron diario pueda autenticar la llamada:
```sql
SELECT vault.create_secret('https://TU_PROJECT_REF.supabase.co', 'agendatenis_supabase_url');
SELECT vault.create_secret('tu_secreto_cron_largo_y_aleatorio', 'agendatenis_cron_secret');
```
Verifica que el job esté programado:
```sql
SELECT jobid, jobname, schedule, active FROM cron.job;
```

---

## Verificación y Pruebas Manuales

### 1. Probar invocación autorizada (debe retornar 200)
```bash
curl -i --location --request POST 'https://TU_PROJECT_REF.supabase.co/functions/v1/enviar-recordatorios' \
  --header 'x-cron-secret: tu_secreto_cron_largo_y_aleatorio' \
  --header 'Content-Type: application/json' \
  --data '{"origen": "prueba_manual"}'
```

### 2. Verificar seguridad (deben ser rechazadas)
- **Sin autorización (`401`):**
  ```bash
  curl -i --request POST 'https://TU_PROJECT_REF.supabase.co/functions/v1/enviar-recordatorios' \
    --header 'Content-Type: application/json' --data '{}'
  ```
- **Intentando inyectar destinatario desde el cliente (`400`):**
  ```bash
  curl -i --request POST 'https://TU_PROJECT_REF.supabase.co/functions/v1/enviar-recordatorios' \
    --header 'x-cron-secret: tu_secreto_cron_largo_y_aleatorio' \
    --header 'Content-Type: application/json' \
    --data '{"to": "otro@ejemplo.com"}'
  ```

### 3. Ver logs y tabla de envíos
- Logs en vivo de la Edge Function:
  ```bash
  supabase functions logs enviar-recordatorios --tail
  ```
- Auditoría de envíos en SQL Editor:
  ```sql
  SELECT jugador_id, tipo_recordatorio, ciclo_fecha_pago, correo_destinatario, valor_mensual, estado, proveedor_id, intentos, error_mensaje, enviado_en
  FROM public.recordatorios_envios
  ORDER BY creado_en DESC;
  ```
- Ejecuciones del cron:
  ```sql
  SELECT jobid, status, return_message, start_time, end_time
  FROM cron.job_run_details
  ORDER BY start_time DESC
  LIMIT 20;
  ```
