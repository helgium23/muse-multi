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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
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
    val notificationsEnabled: Boolean = false,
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

    suspend fun setNotificationsEnabled(value: Boolean) = dataStore.edit { it[KEY_NOTIFICATIONS_ENABLED] = value }

    // ------------------------------------------------------------------ notification cursors
    // Only numeric sequence cursors keyed by account id and hashed session key are stored;
    // never cookies, tokens, chat text, or raw session identifiers.

    private val cursorMutex = Mutex()

    suspend fun notificationCursors(): Map<String, Map<String, Long>> = cursorMutex.withLock {
        val raw = safeData.map { it[KEY_NOTIFY_CURSORS] }.distinctUntilChanged().first()
        decodeCursors(raw)
    }

    /** Replaces the stored cursor map for one account. */
    suspend fun saveNotificationCursors(accountId: String, cursors: Map<String, Long>) = cursorMutex.withLock {
        dataStore.edit { prefs ->
            val all = decodeCursors(prefs[KEY_NOTIFY_CURSORS]).toMutableMap()
            if (cursors.isEmpty()) all.remove(accountId) else all[accountId] = cursors
            prefs[KEY_NOTIFY_CURSORS] = encodeCursors(all)
        }
    }

    /** Drops cursor rows for accounts that no longer exist. */
    suspend fun pruneNotificationCursors(validAccountIds: Set<String>) = cursorMutex.withLock {
        dataStore.edit { prefs ->
            val all = decodeCursors(prefs[KEY_NOTIFY_CURSORS])
            if (all.keys.all { it in validAccountIds }) return@edit
            val kept = all.filterKeys { it in validAccountIds }
            if (kept.isEmpty()) prefs.remove(KEY_NOTIFY_CURSORS) else prefs[KEY_NOTIFY_CURSORS] = encodeCursors(kept)
        }
    }

    private fun decodeCursors(raw: String?): Map<String, Map<String, Long>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val root = Json.parseToJsonElement(raw) as? JsonObject ?: return emptyMap()
            val out = LinkedHashMap<String, Map<String, Long>>()
            for ((accountId, value) in root) {
                val obj = value as? JsonObject ?: continue
                val inner = LinkedHashMap<String, Long>()
                for ((sessionKey, seqValue) in obj) {
                    val seq = (seqValue as? JsonPrimitive)?.contentOrNull?.toLongOrNull() ?: continue
                    inner[sessionKey] = seq
                }
                if (inner.isNotEmpty()) out[accountId] = inner
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun encodeCursors(all: Map<String, Map<String, Long>>): String {
        val root = buildJsonObject {
            for ((accountId, cursors) in all) {
                put(
                    accountId,
                    buildJsonObject {
                        for ((key, seq) in cursors) put(key, JsonPrimitive(seq))
                    },
                )
            }
        }
        return root.toString()
    }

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
        val KEY_NOTIFICATIONS_ENABLED = booleanPreferencesKey("notificationsEnabled")
        val KEY_NOTIFY_CURSORS = stringPreferencesKey("notifyCursors")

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
        notificationsEnabled = this[PreferencesRepository.KEY_NOTIFICATIONS_ENABLED] ?: false,
    )
}
