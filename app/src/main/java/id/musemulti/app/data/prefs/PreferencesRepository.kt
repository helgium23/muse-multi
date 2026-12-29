package id.musemulti.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import id.musemulti.app.core.Lang
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.IOException

data class AppPreferences(
    val showCircles: Boolean = true,
    val darkTheme: Boolean = false,
    val language: Lang = Lang.ID,
    val autoCheckUpdate: Boolean = true,
    val lastUpdateCheckAt: Long = 0L,
    val dismissedUpdateVersionCode: Int = 0,
    val appLockEnabled: Boolean = false,
    val autoLockTimeoutSec: Int = 60,
    val pinHash: String? = null,
    val pinSalt: String? = null,
)

class PreferencesRepository(private val dataStore: DataStore<Preferences>) {

    private val safeData: Flow<Preferences> = dataStore.data.catch { e ->
        if (e is IOException) emit(emptyPreferences()) else throw e
    }

    val flow: Flow<AppPreferences> = safeData.map { it.toAppPreferences() }.distinctUntilChanged()

    suspend fun current(): AppPreferences = flow.first()

    suspend fun setShowCircles(value: Boolean) = dataStore.edit { it[KEY_SHOW_CIRCLES] = value }

    suspend fun setDarkTheme(value: Boolean) = dataStore.edit { it[KEY_DARK_THEME] = value }

    suspend fun setLanguage(lang: Lang) = dataStore.edit { it[KEY_LANGUAGE] = lang.code }

    suspend fun setAutoCheckUpdate(value: Boolean) = dataStore.edit { it[KEY_AUTO_CHECK] = value }

    suspend fun setLastUpdateCheckAt(value: Long) = dataStore.edit { it[KEY_LAST_UPDATE_CHECK] = value }

    suspend fun setDismissedUpdateVersionCode(value: Int) = dataStore.edit { it[KEY_DISMISSED_VERSION] = value }

    suspend fun setAutoLockTimeoutSec(value: Int) = dataStore.edit {
        it[KEY_AUTO_LOCK_TIMEOUT] = if (value in VALID_TIMEOUTS) value else DEFAULT_TIMEOUT
    }

    /** Stores lock state + PIN material atomically; null hash disables. */
    suspend fun setAppLock(enabled: Boolean, pinHash: String?, pinSalt: String?) = dataStore.edit { p ->
        p[KEY_LOCK_ENABLED] = enabled
        if (pinHash != null) p[KEY_PIN_HASH] = pinHash else p.remove(KEY_PIN_HASH)
        if (pinSalt != null) p[KEY_PIN_SALT] = pinSalt else p.remove(KEY_PIN_SALT)
    }

    /** Internal: Muse server-action id discovered from the live page (not part of AppPreferences). */
    suspend fun usageActionId(): String? = safeData.map { it[KEY_USAGE_ACTION_ID] }.distinctUntilChanged().first()

    suspend fun setUsageActionId(value: String) = dataStore.edit { it[KEY_USAGE_ACTION_ID] = value }

    companion object {
        const val FILE_NAME = "muse_prefs"
        const val DEFAULT_TIMEOUT = 60
        val VALID_TIMEOUTS = setOf(0, 60, 300, 900)

        val KEY_SHOW_CIRCLES = booleanPreferencesKey("showCircles")
        val KEY_DARK_THEME = booleanPreferencesKey("darkTheme")
        val KEY_LANGUAGE = stringPreferencesKey("language")
        val KEY_AUTO_CHECK = booleanPreferencesKey("autoCheckUpdate")
        val KEY_LAST_UPDATE_CHECK = longPreferencesKey("lastUpdateCheckAt")
        val KEY_DISMISSED_VERSION = intPreferencesKey("dismissedUpdateVersionCode")
        val KEY_LOCK_ENABLED = booleanPreferencesKey("appLockEnabled")
        val KEY_AUTO_LOCK_TIMEOUT = intPreferencesKey("autoLockTimeoutSec")
        val KEY_PIN_HASH = stringPreferencesKey("pinHash")
        val KEY_PIN_SALT = stringPreferencesKey("pinSalt")
        val KEY_USAGE_ACTION_ID = stringPreferencesKey("usageActionId")

        fun create(context: Context): PreferencesRepository {
            val ds = PreferenceDataStoreFactory.create(
                corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
                scope = CoroutineScope(Dispatchers.IO + SupervisorJob()),
                produceFile = { context.applicationContext.preferencesDataStoreFile(FILE_NAME) },
            )
            return PreferencesRepository(ds)
        }

        /** For tests: file-backed DataStore with a custom scope + optional corruption handler. */
        fun createForFile(
            file: File,
            scope: CoroutineScope,
            corruptionHandler: ReplaceFileCorruptionHandler<Preferences>? =
                ReplaceFileCorruptionHandler { emptyPreferences() },
        ): PreferencesRepository {
            val ds = PreferenceDataStoreFactory.create(
                corruptionHandler = corruptionHandler,
                scope = scope,
                produceFile = { file },
            )
            return PreferencesRepository(ds)
        }
    }
}

private fun Preferences.toAppPreferences(): AppPreferences {
    val timeout = this[PreferencesRepository.KEY_AUTO_LOCK_TIMEOUT] ?: PreferencesRepository.DEFAULT_TIMEOUT
    return AppPreferences(
        showCircles = this[PreferencesRepository.KEY_SHOW_CIRCLES] ?: true,
        darkTheme = this[PreferencesRepository.KEY_DARK_THEME] ?: false,
        language = Lang.from(this[PreferencesRepository.KEY_LANGUAGE]),
        autoCheckUpdate = this[PreferencesRepository.KEY_AUTO_CHECK] ?: true,
        lastUpdateCheckAt = this[PreferencesRepository.KEY_LAST_UPDATE_CHECK] ?: 0L,
        dismissedUpdateVersionCode = this[PreferencesRepository.KEY_DISMISSED_VERSION] ?: 0,
        appLockEnabled = this[PreferencesRepository.KEY_LOCK_ENABLED] ?: false,
        autoLockTimeoutSec = if (timeout in PreferencesRepository.VALID_TIMEOUTS) timeout else PreferencesRepository.DEFAULT_TIMEOUT,
        pinHash = this[PreferencesRepository.KEY_PIN_HASH],
        pinSalt = this[PreferencesRepository.KEY_PIN_SALT],
    )
}
