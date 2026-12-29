package id.musemulti.app

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import id.musemulti.app.core.Clock
import id.musemulti.app.core.DispatcherProvider
import id.musemulti.app.core.IdGenerator
import id.musemulti.app.core.NetworkMonitor
import id.musemulti.app.core.SafeLog
import id.musemulti.app.core.SystemClock
import id.musemulti.app.core.UuidGenerator
import id.musemulti.app.data.ActionGate
import id.musemulti.app.data.PurgeExecutor
import id.musemulti.app.data.StartupGate
import id.musemulti.app.data.db.AppDatabase
import id.musemulti.app.data.prefs.PreferencesRepository
import id.musemulti.app.domain.LoginSessionRegistry
import id.musemulti.app.domain.lock.AppLockManager
import id.musemulti.app.domain.undo.UndoManager
import id.musemulti.app.domain.usecase.AbandonLoginUseCase
import id.musemulti.app.domain.usecase.AddMembersToGroupUseCase
import id.musemulti.app.domain.usecase.AppInfoProvider
import id.musemulti.app.domain.usecase.BeginNewAccountUseCase
import id.musemulti.app.domain.usecase.BeginQuickLoginUseCase
import id.musemulti.app.domain.usecase.CancelNewAccountUseCase
import id.musemulti.app.domain.usecase.ClearCacheUseCase
import id.musemulti.app.domain.usecase.CompleteLoginUseCase
import id.musemulti.app.domain.usecase.CreateGroupUseCase
import id.musemulti.app.domain.usecase.DeleteAccountsUseCase
import id.musemulti.app.domain.usecase.DeleteGroupUseCase
import id.musemulti.app.domain.usecase.MoveAccountsToGroupUseCase
import id.musemulti.app.domain.usecase.ObserveChatUseCase
import id.musemulti.app.domain.usecase.ObserveGroupDetailUseCase
import id.musemulti.app.domain.usecase.ObserveHomeUseCase
import id.musemulti.app.domain.usecase.ObservePickCandidatesUseCase
import id.musemulti.app.domain.usecase.OpenSessionUseCase
import id.musemulti.app.domain.usecase.RecordAccountPreviewUseCase
import id.musemulti.app.domain.usecase.RefreshActivityUseCase
import id.musemulti.app.domain.usecase.RefreshUsageUseCase
import id.musemulti.app.domain.usecase.SetAutoCheckUpdateUseCase
import id.musemulti.app.domain.usecase.SetAutoLockTimeoutUseCase
import id.musemulti.app.domain.usecase.SetDarkThemeUseCase
import id.musemulti.app.domain.usecase.SetLanguageUseCase
import id.musemulti.app.domain.usecase.SetShowCirclesUseCase
import id.musemulti.app.domain.usecase.TogglePinForSelectionUseCase
import id.musemulti.app.domain.usecase.UpdateAccountUseCase
import id.musemulti.app.notifications.AccountGateway
import id.musemulti.app.notifications.CursorStore
import id.musemulti.app.notifications.ForegroundPreviewMonitor
import id.musemulti.app.notifications.LiveAccountGateway
import id.musemulti.app.notifications.MonitorController
import id.musemulti.app.notifications.MuseNotifier
import id.musemulti.app.notifications.PrefsCursorStore
import id.musemulti.app.notifications.PreviewSyncer
import id.musemulti.app.notifications.WatcherPreview
import id.musemulti.app.notifications.readProfileCookie
import id.musemulti.app.session.InMemoryProfileSessionTracker
import id.musemulti.app.session.ProfileEngine
import id.musemulti.app.session.ProfileSessionTracker
import id.musemulti.app.session.UsageActionIdStore
import id.musemulti.app.session.WebViewProfileEngine
import id.musemulti.app.session.WebViewSessionBridge
import id.musemulti.app.update.AndroidApkInstaller
import id.musemulti.app.update.ApkDownloader
import id.musemulti.app.update.ApkInstaller
import id.musemulti.app.update.GitHubHosts
import id.musemulti.app.update.ManifestFetcher
import id.musemulti.app.update.OkHttpApkDownloader
import id.musemulti.app.update.OkHttpManifestFetcher
import id.musemulti.app.update.UpdateManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.io.File

/**
 * Manual dependency graph (app-scoped). One instance lives in [MuseMultiApp].
 * Nothing here touches WebView profiles before [PurgeExecutor.onColdStart] has completed.
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    val clock: Clock = SystemClock()
    val ids: IdGenerator = UuidGenerator()
    val dispatchers = DispatcherProvider()
    val log = SafeLog { tag, msg -> if (BuildConfig.DEBUG) android.util.Log.d(tag, msg) }

    val db: AppDatabase = AppDatabase.create(appContext)
    val prefs: PreferencesRepository = PreferencesRepository.create(appContext)
    val networkMonitor: NetworkMonitor = AndroidNetworkMonitor(appContext)
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val gate = ActionGate()
    val tracker: ProfileSessionTracker = InMemoryProfileSessionTracker()
    val engine: ProfileEngine = WebViewProfileEngine(appContext, tracker, log)
    val startupGate = StartupGate()
    val purgeExecutor = PurgeExecutor(db, engine, tracker, clock, log)
    val undoManager = UndoManager(gate, appScope, PurgeExecutor.UNDO_WINDOW_MS, log)
    val loginRegistry = LoginSessionRegistry()
    val groupDraft = id.musemulti.app.domain.GroupDraftStore()
    val sessionBridge = WebViewSessionBridge()

    val updateManager: UpdateManager = createUpdateManager(appContext, networkMonitor, clock, prefs, appScope)
    val lockManager: AppLockManager = AppLockManager(prefs, { clock.now() }, dispatchers.io)
    val appInfoProvider = AppInfoProvider(appContext, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)

    /** Becomes true once the cold-start purge gate has finished and lock state was restored. */
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready

    /** Account id requested by a notification tap; consumed once navigation is ready. */
    val pendingChatAccountId = MutableStateFlow<String?>(null)

    // ------------------------------------------------------------------ notifications
    val notifier: MuseNotifier = MuseNotifier(appContext)
    internal val accountGateway: AccountGateway = LiveAccountGateway()
    internal val cursorStore: CursorStore = PrefsCursorStore(prefs)
    val recordPreview = RecordAccountPreviewUseCase(db, clock, gate)
    internal val previewSyncer: PreviewSyncer = PreviewSyncer(
        accounts = {
            db.accountDao().getAll()
                .filter { it.sessionState == id.musemulti.app.data.db.SessionStates.ACTIVE && id.musemulti.app.session.ProfileNames.isValid(it.profileName) }
                .map { it.id to it.profileName }
        },
        cookieReader = { name -> readProfileCookie(name) },
        gateway = accountGateway,
        record = { accountId, preview ->
            recordPreview.invoke(accountId, preview.text, preview.atMs, preview.unreadDelta)
        },
        log = { msg -> log.i("PreviewSync", msg) },
    )
    val foregroundPreviewMonitor: ForegroundPreviewMonitor = ForegroundPreviewMonitor(this)
    val monitorController: MonitorController = MonitorController(appContext, this)

    // ------------------------------------------------------------------ use cases
    val beginNewAccount = BeginNewAccountUseCase(db, loginRegistry, clock, ids, gate)
    val beginQuickLogin = BeginQuickLoginUseCase(db, loginRegistry, clock, ids, gate)
    val completeLogin = CompleteLoginUseCase(db, loginRegistry, clock, gate, undoManager, purgeExecutor)
    val cancelNewAccount = CancelNewAccountUseCase(db, loginRegistry, clock, purgeExecutor)
    val abandonLogin = AbandonLoginUseCase(db, loginRegistry, clock, gate)
    val openSession = OpenSessionUseCase(db, clock, gate)
    val updateAccount = UpdateAccountUseCase(db, clock, gate)
    val observeHome = ObserveHomeUseCase(db, prefs, clock)
    val observeGroupDetail = ObserveGroupDetailUseCase(db, clock)
    val observePickCandidates = ObservePickCandidatesUseCase(db)
    val observeChat = ObserveChatUseCase(db)
    val refreshActivity = RefreshActivityUseCase(db, clock, gate)
    val refreshUsage = RefreshUsageUseCase(db, clock, gate)
    val usageActionIdStore = UsageActionIdStore(
        read = { prefs.usageActionId() },
        write = { prefs.setUsageActionId(it) },
    )
    val deleteAccounts = DeleteAccountsUseCase(db, clock, gate, undoManager, purgeExecutor)
    val togglePin = TogglePinForSelectionUseCase(db, clock, gate, undoManager)
    val moveAccounts = MoveAccountsToGroupUseCase(db, clock, gate, undoManager)
    val createGroup = CreateGroupUseCase(db, clock, ids, gate, undoManager)
    val addMembers = AddMembersToGroupUseCase(db, clock, gate, undoManager)
    val deleteGroup = DeleteGroupUseCase(db, clock, gate, undoManager)
    val clearCache = ClearCacheUseCase(appContext.cacheDir, engine, dispatchers.io)
    val setShowCircles = SetShowCirclesUseCase(prefs)
    val setDarkTheme = SetDarkThemeUseCase(prefs)
    val setLanguage = SetLanguageUseCase(prefs)
    val setAutoCheckUpdate = SetAutoCheckUpdateUseCase(prefs)
    val setAutoLockTimeout = SetAutoLockTimeoutUseCase(prefs)

    /** Runs once at process start (from [MuseMultiApp]). */
    fun runStartup() {
        foregroundPreviewMonitor.start()
        appScope.launch {
            try {
                purgeExecutor.onColdStart()
            } catch (e: Exception) {
                log.w("AppContainer", "Cold-start purge failed: ${e.javaClass.simpleName}")
            } finally {
                startupGate.markDone()
            }
            try {
                lockManager.initialize()
            } catch (e: Exception) {
                log.w("AppContainer", "Lock initialize failed: ${e.javaClass.simpleName}")
            }
            _ready.value = true
            runCatching { monitorController.sync() }
                .onFailure { log.w("AppContainer", "Monitor sync failed: ${it.javaClass.simpleName}") }
            try {
                updateManager.onAppStartup()
                updateManager.onColdStart()
            } catch (e: Exception) {
                log.w("AppContainer", "Update startup failed: ${e.javaClass.simpleName}")
            }
        }
    }

    companion object {
        fun createUpdateManager(
            appContext: Context,
            network: NetworkMonitor,
            clock: Clock,
            prefs: PreferencesRepository,
            scope: CoroutineScope,
            manifestFetcher: ManifestFetcher? = null,
            apkDownloader: ApkDownloader? = null,
            installer: ApkInstaller? = null,
            manifestUrl: String = BuildConfig.UPDATE_MANIFEST_URL,
            publicKeyBase64: String = BuildConfig.UPDATE_PUBLIC_KEY,
            allowedHostsRaw: String = BuildConfig.UPDATE_ALLOWED_HOSTS,
            currentVersionCode: () -> Int = { BuildConfig.VERSION_CODE },
        ): UpdateManager {
            val hosts = allowedHostsRaw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.toSet()
                .ifEmpty { GitHubHosts.DEFAULT }
            val insecureTest = BuildConfig.DEBUG && BuildConfig.TEST_HOSTS_ENABLED
            return UpdateManager(
                scope = scope,
                clock = clock,
                prefs = prefs,
                fetcher = manifestFetcher ?: OkHttpManifestFetcher(allowedHosts = hosts, allowInsecureTestHosts = insecureTest),
                downloader = apkDownloader ?: OkHttpApkDownloader(),
                installer = installer ?: AndroidApkInstaller(appContext),
                network = network,
                manifestUrl = manifestUrl,
                publicKeyBase64 = publicKeyBase64,
                allowedHosts = hosts,
                currentVersionCode = currentVersionCode,
                updatesDir = File(appContext.cacheDir, "updates"),
            )
        }
    }
}

class AndroidNetworkMonitor(context: Context) : NetworkMonitor {
    private val cm = context.applicationContext.getSystemService(ConnectivityManager::class.java)

    override val online: Boolean
        get() = try {
            val network = cm?.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (e: Exception) {
            false
        }
}
