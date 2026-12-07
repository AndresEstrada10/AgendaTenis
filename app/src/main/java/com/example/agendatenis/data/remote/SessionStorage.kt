package com.example.agendatenis.data.remote

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.IOException

val Context.sessionDataStore: DataStore<Preferences> by preferencesDataStore(name = "agendatenis_session")

data class StoredSession(
    val accessToken: String = "",
    val refreshToken: String = "",
    val authUserId: String = "",
    val recordarSesion: Boolean = true
) {
    val hasTokens: Boolean
        get() = accessToken.isNotBlank() && refreshToken.isNotBlank() && authUserId.isNotBlank()
}

interface SessionStorage {
    suspend fun read(): StoredSession
    suspend fun save(session: StoredSession, persistToDisk: Boolean)
    suspend fun updateRememberSession(remember: Boolean)
    suspend fun clear()
}

class InMemorySessionStorage : SessionStorage {
    @Volatile
    private var current = StoredSession()

    override suspend fun read(): StoredSession = withContext(Dispatchers.IO) { current }

    override suspend fun save(session: StoredSession, persistToDisk: Boolean) = withContext(Dispatchers.IO) {
        current = if (persistToDisk) session else session.copy(refreshToken = "")
    }

    override suspend fun updateRememberSession(remember: Boolean) = withContext(Dispatchers.IO) {
        current = current.copy(recordarSesion = remember)
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        current = StoredSession(recordarSesion = current.recordarSesion)
    }
}

class DataStoreSessionStorage(
    private val dataStore: DataStore<Preferences>
) : SessionStorage {

    private val accessTokenKey = stringPreferencesKey("sb_access_token")
    private val refreshTokenKey = stringPreferencesKey("sb_refresh_token")
    private val authUserIdKey = stringPreferencesKey("sb_auth_user_id")
    private val recordarSesionKey = booleanPreferencesKey("sb_recordar_sesion")

    @Volatile
    private var activeMemorySession: StoredSession? = null

    override suspend fun read(): StoredSession = withContext(Dispatchers.IO) {
        activeMemorySession?.let { return@withContext it }
        val prefs = dataStore.data
            .catch { error ->
                if (error is IOException) emit(emptyPreferences()) else throw error
            }
            .first()
        val stored = StoredSession(
            accessToken = prefs[accessTokenKey].orEmpty(),
            refreshToken = prefs[refreshTokenKey].orEmpty(),
            authUserId = prefs[authUserIdKey].orEmpty(),
            recordarSesion = prefs[recordarSesionKey] ?: true
        )
        activeMemorySession = stored
        stored
    }

    override suspend fun save(session: StoredSession, persistToDisk: Boolean) = withContext(Dispatchers.IO) {
        activeMemorySession = session
        dataStore.edit { prefs ->
            prefs[recordarSesionKey] = session.recordarSesion
            if (persistToDisk && session.recordarSesion) {
                prefs[accessTokenKey] = session.accessToken
                prefs[refreshTokenKey] = session.refreshToken
                prefs[authUserIdKey] = session.authUserId
            } else {
                prefs.remove(accessTokenKey)
                prefs.remove(refreshTokenKey)
                prefs.remove(authUserIdKey)
            }
        }
        Unit
    }

    override suspend fun updateRememberSession(remember: Boolean) = withContext(Dispatchers.IO) {
        val current = activeMemorySession ?: read()
        val updated = current.copy(recordarSesion = remember)
        activeMemorySession = updated
        dataStore.edit { prefs ->
            prefs[recordarSesionKey] = remember
            if (!remember) {
                prefs.remove(accessTokenKey)
                prefs.remove(refreshTokenKey)
                prefs.remove(authUserIdKey)
            } else if (updated.hasTokens) {
                prefs[accessTokenKey] = updated.accessToken
                prefs[refreshTokenKey] = updated.refreshToken
                prefs[authUserIdKey] = updated.authUserId
            }
        }
        Unit
    }

    override suspend fun clear() = withContext(Dispatchers.IO) {
        val remember = activeMemorySession?.recordarSesion ?: true
        activeMemorySession = StoredSession(recordarSesion = remember)
        dataStore.edit { prefs ->
            prefs.remove(accessTokenKey)
            prefs.remove(refreshTokenKey)
            prefs.remove(authUserIdKey)
        }
        Unit
    }
}
