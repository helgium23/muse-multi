package id.musemulti.app.notifications

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import id.musemulti.app.MuseMultiApp
import id.musemulti.app.core.Lang
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.data.db.SessionStates
import id.musemulti.app.session.ProfileNames
import id.musemulti.app.ui.MuseStrings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Process-wide UI visibility used only to avoid alerting for the chat currently on screen. */
object ForegroundTracker {
    @Volatile
    var foreground: Boolean = false

    @Volatile
    var openChatAccountId: String? = null
}

/**
 * Foreground service that keeps one read-only gateway watcher per eligible (logged-in) account.
 * It only reads history/subscriptions; it never sends chat messages, never marks chats seen,
 * never modifies accounts and never instantiates hidden WebViews.
 */
class MuseMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private lateinit var container: id.musemulti.app.AppContainer
    private val workers = HashMap<String, WorkerHandle>()
    private val lastNames = HashMap<String, String>()

    @Volatile
    private var language: Lang = Lang.ID

    @Volatile
    private var foregroundStarted = false

    @Volatile
    private var eligibleCount = 0

    private data class WorkerHandle(val profileName: String, val job: Job)

    override fun onCreate() {
        super.onCreate()
        container = (application as MuseMultiApp).container
        language = runCatching { (application as MuseMultiApp).appViewModel.prefs.value.language }.getOrDefault(Lang.ID)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startInForeground()
        launchEngine()
        return START_STICKY
    }

    override fun onDestroy() {
        workers.values.forEach { it.job.cancel() }
        workers.clear()
        scope.cancel()
        runCatching { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
        foregroundStarted = false
        super.onDestroy()
    }

    private fun currentStrings(): MuseStrings = MuseStrings(language)

    private fun startInForeground() {
        if (foregroundStarted) return
        val notifier = container.notifier
        val notification = notifier.buildMonitorNotification(currentStrings(), eligibleCount)
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        try {
            ServiceCompat.startForeground(this, MuseNotifier.MONITOR_NOTIFICATION_ID, notification, type)
            foregroundStarted = true
        } catch (e: Exception) {
            container.log.w("MuseMonitor", "startForeground failed: ${e.javaClass.simpleName}")
            stopSelf()
        }
    }

    private fun launchEngine() {
        if (engineStarted) return
        engineStarted = true
        scope.launch {
            launch {
                container.prefs.flow.collect { prefs ->
                    language = prefs.language
                    if (!prefs.notificationsEnabled) {
                        stopSelf()
                    } else if (foregroundStarted) {
                        postMonitorSafely()
                    }
                }
            }
            launch {
                container.db.accountDao().observeAll().collect { accounts ->
                    onAccounts(accounts)
                }
            }
        }
    }

    @Volatile
    private var engineStarted = false

    private fun onAccounts(accounts: List<AccountEntity>) {
        val eligible = accounts.filter { it.sessionState == SessionStates.ACTIVE && ProfileNames.isValid(it.profileName) }
        val eligibleById = eligible.associateBy { it.id }
        val validIds = accounts.mapTo(mutableSetOf()) { it.id }

        // Stop workers for accounts that were removed, signed out, or changed profile.
        val iterator = workers.entries.iterator()
        while (iterator.hasNext()) {
            val (id, handle) = iterator.next()
            val acc = eligibleById[id]
            if (acc == null || acc.profileName != handle.profileName) {
                handle.job.cancel()
                iterator.remove()
            }
        }
        // Cancel message notification when its account is gone or no longer eligible.
        for (id in lastNames.keys) {
            if (id !in eligibleById) runCatching { container.notifier.cancelMessage(id) }
        }
        // Refresh notification titles for renamed accounts and cancel notifications of deleted ones.
        for ((id, previousName) in lastNames.toMap()) {
            if (id !in validIds) {
                runCatching { container.notifier.cancelMessage(id) }
                lastNames.remove(id)
                continue
            }
            val current = accounts.firstOrNull { it.id == id }
            if (current != null && current.name != previousName && id in eligibleById) {
                runCatching { container.notifier.updateTitleIfActive(id, current.name, language) }
            }
        }
        for (acc in accounts) lastNames[acc.id] = acc.name

        // Start workers for newly eligible accounts.
        for (acc in eligible) {
            if (workers.containsKey(acc.id)) continue
            val accountId = acc.id
            val profileName = acc.profileName
            val job = scope.launch { runWorker(accountId, profileName) }
            workers[accountId] = WorkerHandle(profileName, job)
        }

        eligibleCount = eligible.size
        container.log.i("MuseMonitor", "accounts=${accounts.size} eligible=${eligible.size} foreground=$foregroundStarted")
        if (foregroundStarted) postMonitorSafely()
        scope.launch {
            runCatching { container.prefs.pruneNotificationCursors(validIds) }
        }
    }

    private fun postMonitorSafely() {
        container.notifier.postMonitor(currentStrings(), eligibleCount).onFailure {
            container.log.w("MuseMonitor", "monitor notification failed: ${it.javaClass.simpleName}")
        }
    }

    private suspend fun runWorker(accountId: String, profileName: String) {
        val watcher = AccountWatcher(
            accountId = accountId,
            profileName = profileName,
            cookieReader = { name -> readProfileCookie(name) },
            gateway = container.accountGateway,
            cursors = container.cursorStore,
            accountInfo = {
                container.db.accountDao().getById(accountId)
                    ?.takeIf { it.sessionState == SessionStates.ACTIVE }
                    ?.let { WatcherAccount(it.id, it.name) }
            },
            isSuppressed = { id -> ForegroundTracker.foreground && ForegroundTracker.openChatAccountId == id },
            deliver = { account, tsMs ->
                val lang = language
                withContext(Dispatchers.IO) {
                    container.notifier.notifyMessage(account.id, account.name, lang, tsMs)
                }
            },
            onPreview = { preview ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        container.recordPreview.invoke(
                            accountId,
                            preview.text,
                            preview.atMs,
                            preview.unreadDelta,
                        )
                    }
                }
            },
            clock = { System.currentTimeMillis() },
            log = { msg -> container.log.i("MuseMonitor", "account=$accountId $msg") },
        )
        watcher.run()
    }

    companion object {
        const val ACTION_STOP = "id.musemulti.app.action.STOP_MONITOR"

        fun start(context: Context) {
            try {
                val intent = Intent(context, MuseMonitorService::class.java)
                ContextCompat.startForegroundService(context, intent)
            } catch (e: Exception) {
                // Background FGS start restrictions: next foreground sync will retry.
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, MuseMonitorService::class.java)) }
        }
    }
}

/** Starts/stops the monitoring foreground service to match the persisted preference. */
class MonitorController(
    private val context: Context,
    private val container: id.musemulti.app.AppContainer,
) {
    fun sync() {
        container.appScope.launch {
            val enabled = runCatching { container.prefs.current().notificationsEnabled }.getOrDefault(false)
            apply(enabled)
        }
    }

    suspend fun apply(enabled: Boolean) {
        if (enabled) {
            PreviewSyncScheduler.update(context, notificationsEnabled = true)
            MuseMonitorService.start(context)
        } else {
            MuseMonitorService.stop(context)
            PreviewSyncScheduler.update(context, notificationsEnabled = false)
            runCatching { container.notifier.cancelAllMessages() }
        }
    }
}

/** Restarts monitoring after reboot or app update when the user enabled notifications. */
class MuseBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        val pending = goAsync()
        val appContext = context.applicationContext
        val app = appContext as? MuseMultiApp ?: run {
            pending.finish()
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val enabled = app.container.prefs.current().notificationsEnabled
                if (enabled) {
                    PreviewSyncScheduler.update(appContext, notificationsEnabled = true)
                    MuseMonitorService.start(appContext)
                } else {
                    PreviewSyncScheduler.update(appContext, notificationsEnabled = false)
                }
            } catch (_: Exception) {
            } finally {
                pending.finish()
            }
        }
    }
}
