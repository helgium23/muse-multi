package id.musemulti.app.notifications

import id.musemulti.app.AppContainer
import id.musemulti.app.data.db.SessionStates
import id.musemulti.app.session.ProfileNames
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps Home previews/unread badges fresh in real time while the app is visible even when
 * message notifications are disabled. It uses the same read-only gateway watcher as the
 * foreground notification service, but delivers no notifications and stops as soon as the app
 * goes to background (when notifications are enabled the FGS watcher takes over).
 */
class ForegroundPreviewMonitor(private val container: AppContainer) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val foreground = MutableStateFlow(false)
    private var started = false

    fun start() {
        synchronized(this) {
            if (started) return
            started = true
        }
        scope.launch {
            combine(
                container.ready,
                container.prefs.flow.map { it.notificationsEnabled }.distinctUntilChanged(),
                foreground,
            ) { ready, notificationsEnabled, isForeground ->
                Triple(ready, notificationsEnabled, isForeground)
            }.collectLatest { (ready, notificationsEnabled, isForeground) ->
                if (!ready || notificationsEnabled || !isForeground) return@collectLatest
                runWhileForeground()
            }
        }
    }

    fun setForeground(value: Boolean) {
        foreground.value = value
    }

    private suspend fun runWhileForeground() = coroutineScope {
        val workers = HashMap<String, Pair<String, Job>>()
        try {
            // Map to only the worker-relevant fields and distinct them: preview/unread writes touch
            // the accounts table and must not restart the watchers (which would loop forever).
            container.db.accountDao().observeAll()
                .map { accounts ->
                    accounts
                        .filter { it.sessionState == SessionStates.ACTIVE && ProfileNames.isValid(it.profileName) }
                        .map { it.id to it.profileName }
                        .sortedBy { it.first }
                }
                .distinctUntilChanged()
                .collect { eligible ->
                    val byId = eligible.toMap()
                    val iterator = workers.entries.iterator()
                    while (iterator.hasNext()) {
                        val (id, handle) = iterator.next()
                        val profileName = byId[id]
                        if (profileName == null || profileName != handle.first) {
                            handle.second.cancel()
                            iterator.remove()
                        }
                    }
                    for ((accountId, profileName) in eligible) {
                        if (workers.containsKey(accountId)) continue
                        val job = launch {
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
                                isSuppressed = { id ->
                                    ForegroundTracker.foreground && ForegroundTracker.openChatAccountId == id
                                },
                                // Preview-only mode: no device notifications are posted.
                                deliver = { _, _ -> },
                                onPreview = { preview ->
                                    container.recordPreview.invoke(
                                        accountId,
                                        preview.text,
                                        preview.atMs,
                                        preview.unreadDelta,
                                    )
                                },
                                clock = { System.currentTimeMillis() },
                                log = { msg -> container.log.i("PreviewMonitor", "account=$accountId $msg") },
                            )
                            watcher.run()
                        }
                        workers[accountId] = profileName to job
                    }
                }
        } finally {
            workers.values.forEach { it.second.cancel() }
        }
    }
}
