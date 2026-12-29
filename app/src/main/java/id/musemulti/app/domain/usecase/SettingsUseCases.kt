package id.musemulti.app.domain.usecase

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Lang
import id.musemulti.app.core.fail
import id.musemulti.app.data.prefs.PreferencesRepository
import id.musemulti.app.session.ProfileEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

// ---------------------------------------------------------------------------
// Preferences
// ---------------------------------------------------------------------------
class SetShowCirclesUseCase(private val prefs: PreferencesRepository) {
    suspend fun invoke(value: Boolean) = prefs.setShowCircles(value)
}

class SetDarkThemeUseCase(private val prefs: PreferencesRepository) {
    suspend fun invoke(value: Boolean) = prefs.setDarkTheme(value)
}

class SetLanguageUseCase(private val prefs: PreferencesRepository) {
    suspend fun invoke(lang: Lang) = prefs.setLanguage(lang)
}

class SetAutoCheckUpdateUseCase(private val prefs: PreferencesRepository) {
    suspend fun invoke(value: Boolean) = prefs.setAutoCheckUpdate(value)
}

class SetAutoLockTimeoutUseCase(private val prefs: PreferencesRepository) {
    suspend fun invoke(seconds: Int) = prefs.setAutoLockTimeoutSec(seconds)
}

// ---------------------------------------------------------------------------
// Cache clearing (never touches sessions, cookies, updates/ or app data)
// ---------------------------------------------------------------------------
data class CacheClearResult(
    val freedBytes: Long,
    val webViewCacheCleared: Boolean,
)

class ClearCacheUseCase(
    private val cacheDir: File,
    private val engine: ProfileEngine,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val webViewCacheClear: suspend () -> Boolean = { engine.clearHttpCache() },
) {
    private val mutex = Mutex()
    private var inFlight: CompletableDeferred<CacheClearResult>? = null

    /**
     * Deletes cache files (never `updates/`) and clears the WebView HTTP cache.
     * Single-flight: a concurrent call (double tap) joins the running execution and receives the
     * same result instead of deleting/counting twice (T-CACHE-07).
     */
    suspend fun invoke(): CacheClearResult {
        val (deferred, owner) = mutex.withLock {
            val existing = inFlight
            if (existing != null) {
                existing to false
            } else {
                CompletableDeferred<CacheClearResult>().also { inFlight = it } to true
            }
        }
        if (!owner) return deferred.await()
        val result: CacheClearResult = try {
            execute()
        } catch (e: Throwable) {
            mutex.withLock { if (inFlight === deferred) inFlight = null }
            deferred.completeExceptionally(e)
            throw e
        }
        mutex.withLock { if (inFlight === deferred) inFlight = null }
        deferred.complete(result)
        return result
    }

    private suspend fun execute(): CacheClearResult {
        var freed = 0L
        withContext(ioDispatcher) {
            val children = cacheDir.listFiles() ?: emptyArray()
            for (child in children) {
                if (child.name == UPDATES_DIR) continue
                freed += deleteRecursively(child)
            }
        }
        val cleared = try {
            webViewCacheClear()
        } catch (e: Exception) {
            false
        }
        return CacheClearResult(freedBytes = freed, webViewCacheCleared = cleared)
    }

    private fun deleteRecursively(file: File): Long {
        if (!file.exists()) return 0L
        if (file.isDirectory) {
            var sum = 0L
            file.listFiles()?.forEach { sum += deleteRecursively(it) }
            file.delete()
            return sum
        }
        val size = file.length()
        return if (file.delete()) size else 0L
    }

    companion object {
        const val UPDATES_DIR = "updates"
    }
}

// ---------------------------------------------------------------------------
// App info
// ---------------------------------------------------------------------------
data class AppInfo(
    val versionName: String,
    val versionCode: Long,
    val packageName: String,
)

class AppInfoProvider(
    private val context: Context,
    private val fallbackVersionName: String,
    private val fallbackVersionCode: Int,
    private val packageName: String = context.packageName,
) {
    fun get(): AppInfo {
        return try {
            val pm = context.packageManager
            val info = if (Build.VERSION.SDK_INT >= 33) {
                pm.getPackageInfo(packageName, PackageManager.PackageInfoFlags.of(0))
            } else {
                @Suppress("DEPRECATION")
                pm.getPackageInfo(packageName, 0)
            }
            val code = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
            AppInfo(
                versionName = info.versionName ?: fallbackVersionName,
                versionCode = code,
                packageName = packageName,
            )
        } catch (e: Exception) {
            AppInfo(fallbackVersionName, fallbackVersionCode.toLong(), packageName)
        }
    }
}

// ---------------------------------------------------------------------------
// Chat observation (Izin & Chat screen)
// ---------------------------------------------------------------------------
data class ChatData(
    val account: id.musemulti.app.data.db.AccountEntity,
    val permissions: List<id.musemulti.app.data.db.PendingPermissionEntity>,
)

class ObserveChatUseCase(
    private val db: id.musemulti.app.data.db.AppDatabase,
) {
    fun invoke(accountId: String): kotlinx.coroutines.flow.Flow<ChatData?> =
        kotlinx.coroutines.flow.combine(
            db.accountDao().observeAll(),
            db.permissionDao().observeAll(),
        ) { accounts, permissions ->
            val acc = accounts.firstOrNull { it.id == accountId } ?: return@combine null
            ChatData(
                account = acc,
                permissions = permissions
                    .filter { it.accountId == accountId }
                    .sortedWith(compareBy({ it.requestedAt }, { it.id })),
            )
        }.distinctUntilChanged()
}
