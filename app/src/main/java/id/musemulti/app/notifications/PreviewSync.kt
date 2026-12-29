package id.musemulti.app.notifications

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import id.musemulti.app.MuseMultiApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Reads the profile's muse.ai cookie header into memory only (main thread required by WebView). */
internal suspend fun readProfileCookie(profileName: String): String? = withContext(Dispatchers.Main) {
    try {
        if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) return@withContext null
        ProfileStore.getInstance().getProfile(profileName)?.cookieManager?.getCookie("https://muse.ai")
    } catch (e: Exception) {
        null
    }
}

/**
 * One-shot read-only preview refresh for accounts that are not covered by the notification
 * foreground service (notifications disabled). It only fetches the session list snippet and, if
 * absent, the latest history message; it never subscribes, sends, marks seen, or logs chat text.
 */
internal class PreviewSyncer(
    private val accounts: suspend () -> List<Pair<String, String>>,
    private val cookieReader: suspend (String) -> String?,
    private val gateway: AccountGateway,
    private val record: suspend (String, WatcherPreview) -> Unit,
    private val log: (String) -> Unit = {},
) {
    suspend fun syncAll() {
        val eligible = try {
            accounts()
        } catch (c: CancellationException) {
            throw c
        } catch (e: Exception) {
            log("accounts failed (${e.javaClass.simpleName})")
            return
        }
        for ((accountId, profileName) in eligible) {
            try {
                syncOne(accountId, profileName)
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                // Safe log: account id and failure class only, never message content or credentials.
                log("account=$accountId failed (${e.javaClass.simpleName})")
            }
        }
    }

    private suspend fun syncOne(accountId: String, profileName: String) {
        val cookie = cookieReader(profileName)?.takeIf { it.isNotBlank() } ?: return
        val session = gateway.open(cookie, onRecord = {}, onClosed = {})
        try {
            val listResp = session.get("/api/session/list")
            if (!listResp.ok) return
            val rows = MuseChatParser.parseSessions(listResp.json()).orEmpty()
            val primary = rows
                .filter { it.isPrimary && !it.archived }
                .maxByOrNull { it.updatedAtMs }
            val snippet = primary?.snippet
            if (!snippet.isNullOrBlank()) {
                record(
                    accountId,
                    WatcherPreview(
                        text = snippet,
                        atMs = primary.updatedAtMs,
                        unreadDelta = 0,
                    ),
                )
                return
            }
            // The newest rows can be delta/commentary events without visible text, so inspect a
            // few of them and let PreviewPicker choose the latest visible message.
            val histResp = session.get("/chat/history?limit=5")
            if (!histResp.ok) return
            val page = MuseChatParser.parseHistory(histResp.json()) ?: return
            PreviewPicker.latest(page.events)?.let { candidate ->
                record(
                    accountId,
                    WatcherPreview(
                        text = candidate.text,
                        atMs = candidate.timestampMs,
                        unreadDelta = 0,
                    ),
                )
            }
        } finally {
            runCatching { session.close() }
        }
    }
}

/** Periodic background preview refresh when message notifications (and their FGS) are off. */
class PreviewSyncJobService : JobService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var workJob: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        val app = application as? MuseMultiApp ?: return false
        workJob?.cancel()
        workJob = scope.launch {
            try {
                if (!app.container.prefs.current().notificationsEnabled) {
                    app.container.previewSyncer.syncAll()
                }
            } catch (c: CancellationException) {
                throw c
            } catch (e: Exception) {
                app.container.log.w("PreviewSync", "job failed: ${e.javaClass.simpleName}")
                withContext(Dispatchers.Main) { jobFinished(params, true) }
                return@launch
            }
            withContext(Dispatchers.Main) { jobFinished(params, false) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        workJob?.cancel()
        workJob = null
        return true
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

/** Schedules the platform JobScheduler (15-minute periodic, network-bound, persisted) preview sync. */
object PreviewSyncScheduler {
    private const val JOB_ID = 0x4D5601
    private const val PERIOD_MS = 15 * 60 * 1000L

    fun update(context: Context, notificationsEnabled: Boolean) {
        val js = context.applicationContext.getSystemService(JobScheduler::class.java) ?: return
        if (notificationsEnabled) {
            runCatching { js.cancel(JOB_ID) }
            return
        }
        try {
            if (js.getPendingJob(JOB_ID) != null) return
            val component = ComponentName(context.applicationContext, PreviewSyncJobService::class.java)
            val info = JobInfo.Builder(JOB_ID, component)
                .setPeriodic(PERIOD_MS)
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build()
            runCatching { js.schedule(info) }
        } catch (_: Exception) {
        }
    }
}
