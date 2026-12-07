package com.example.agendatenis.di

import android.content.Context
import com.example.agendatenis.data.datasource.AgendaTenisDataSource
import com.example.agendatenis.data.datasource.DataSourceException
import com.example.agendatenis.data.datasource.SupabaseAgendaTenisDataSource
import com.example.agendatenis.data.remote.*
import com.example.agendatenis.data.repository.AgendaTenisRepositoryImpl
import com.example.agendatenis.data.repository.DataStoreThemeRepository
import com.example.agendatenis.data.repository.IAgendaTenisRepository
import com.example.agendatenis.data.repository.ThemeRepository
import com.example.agendatenis.data.repository.SessionReminderScheduler
import com.example.agendatenis.data.repository.NoOpSessionReminderScheduler
import com.example.agendatenis.notifications.AndroidSessionReminderScheduler
import com.example.agendatenis.data.repository.themeDataStore

/**
 * Contenedor de dependencias para la aplicación AgendaTenis (Manual DI).
 * Gestiona el ciclo de vida de los componentes DataSource y Repository (SSOT).
 */
interface AppContainer {
    val dataSource: AgendaTenisDataSource
    val repository: IAgendaTenisRepository
    fun getThemeRepository(context: Context): ThemeRepository
    fun getSessionReminderScheduler(context: Context): SessionReminderScheduler
}

class DefaultAppContainer(
    appContext: Context? = null,
    customDataSource: AgendaTenisDataSource? = null
) : AppContainer {

    private val supabaseConfig = SupabaseConfig()

    private val sessionStorage: SessionStorage by lazy {
        if (appContext != null) {
            DataStoreSessionStorage(appContext.applicationContext.sessionDataStore)
        } else {
            InMemorySessionStorage()
        }
    }

    private val retrofit by lazy {
        supabaseConfig.validate().getOrElse { err ->
            throw DataSourceException(
                err.message ?: "Configuración de Supabase inválida",
                err
            )
        }
        SupabaseClientFactory.createRetrofit(supabaseConfig)
    }

    private val authApi: SupabaseAuthApi by lazy { retrofit.create(SupabaseAuthApi::class.java) }
    private val restApi: SupabaseRestApi by lazy { retrofit.create(SupabaseRestApi::class.java) }

    private var themeRepository: ThemeRepository? = null
    private var sessionReminderScheduler: SessionReminderScheduler? = null

    @Synchronized
    override fun getThemeRepository(context: Context): ThemeRepository =
        themeRepository ?: DataStoreThemeRepository(context.applicationContext.themeDataStore)
            .also { themeRepository = it }

    @Synchronized
    override fun getSessionReminderScheduler(context: Context): SessionReminderScheduler =
        sessionReminderScheduler ?: AndroidSessionReminderScheduler(context.applicationContext)
            .also { sessionReminderScheduler = it }

    override val dataSource: AgendaTenisDataSource by lazy {
        customDataSource ?: SupabaseAgendaTenisDataSource(
            config = supabaseConfig,
            sessionStorage = sessionStorage,
            authApiProvider = { authApi },
            restApiProvider = { restApi }
        )
    }

    override val repository: IAgendaTenisRepository by lazy {
        AgendaTenisRepositoryImpl(
            dataSource = dataSource,
            sessionReminderScheduler = appContext?.let(::getSessionReminderScheduler)
                ?: NoOpSessionReminderScheduler
        )
    }

    companion object {
        @Volatile
        private var instance: AppContainer? = null

        fun getInstance(context: Context? = null): AppContainer {
            val current = instance
            if (current != null) return current
            return synchronized(this) {
                instance ?: DefaultAppContainer(appContext = context?.applicationContext).also { instance = it }
            }
        }
    }
}
