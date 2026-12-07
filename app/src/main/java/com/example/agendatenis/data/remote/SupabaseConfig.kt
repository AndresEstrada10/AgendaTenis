package com.example.agendatenis.data.remote

import com.example.agendatenis.BuildConfig

data class SupabaseConfig(
    val url: String = BuildConfig.SUPABASE_URL,
    val anonKey: String = BuildConfig.SUPABASE_ANON_KEY
) {
    val normalizedUrl: String
        get() = url.trim().trimEnd('/')

    val isConfigured: Boolean
        get() = normalizedUrl.isNotBlank() && anonKey.isNotBlank()

    val isSecureHttps: Boolean
        get() = normalizedUrl.startsWith("https://", ignoreCase = true)

    fun validate(): Result<Unit> {
        if (!isConfigured) {
            return Result.failure(
                IllegalStateException(
                    "Falta configurar SUPABASE_URL y SUPABASE_ANON_KEY en local.properties"
                )
            )
        }
        if (!isSecureHttps && !isLocalTestUrl(normalizedUrl)) {
            return Result.failure(
                IllegalStateException(
                    "La URL de Supabase debe usar HTTPS por seguridad"
                )
            )
        }
        return Result.success(Unit)
    }

    private fun isLocalTestUrl(target: String): Boolean {
        return target.startsWith("http://localhost", ignoreCase = true) ||
            target.startsWith("http://127.0.0.1", ignoreCase = true) ||
            target.startsWith("http://[::1]", ignoreCase = true)
    }
}
