package id.musemulti.app.update

import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Clock
import id.musemulti.app.core.ConflictReason
import id.musemulti.app.core.NetworkMonitor
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.core.UpdateStage
import id.musemulti.app.core.ValidationCode
import id.musemulti.app.core.errorOrNull
import id.musemulti.app.core.fail
import id.musemulti.app.data.prefs.PreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.security.MessageDigest

/**
 * App-scoped updater state machine (§5.2–§5.3).
 * State lives in memory; only lastUpdateCheckAt / dismissedUpdateVersionCode / autoCheckUpdate persist.
 */
class UpdateManager(
    private val scope: CoroutineScope,
    private val clock: Clock,
    private val prefs: PreferencesRepository,
    private val fetcher: ManifestFetcher,
    private val downloader: ApkDownloader,
    private val installer: ApkInstaller,
    private val network: NetworkMonitor,
    private val manifestUrl: String,
    private val publicKeyBase64: String,
    private val allowedHosts: Set<String>,
    private val currentVersionCode: () -> Int,
    private val updatesDir: File,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val verifier: Ed25519Verifier = DefaultEd25519Verifier.instance,
) {
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()

    private val _feedback = MutableSharedFlow<UpdateFeedback>(extraBufferCapacity = 16)
    val feedback: SharedFlow<UpdateFeedback> = _feedback.asSharedFlow()

    private val mutex = Mutex()
    private var autoChecked = false
    private var downloadJob: Job? = null
    private var cancelRequested = false
    private var lastInfo: UpdateManifest? = null
    private var lastMandatory = false

    // ------------------------------------------------------------------ check
    suspend fun check(manual: Boolean): AppResult<Unit> {
        val start = mutex.withLock {
            val st = _state.value
            if (st is UpdateState.Checking || st is UpdateState.Downloading || st is UpdateState.Verifying) return@withLock false
            if (!manual) {
                if (autoChecked) return@withLock false
                autoChecked = true
                if (st !is UpdateState.Idle && st !is UpdateState.UpToDate && st !is UpdateState.Failed) return@withLock false
            } else {
                if (st is UpdateState.ReadyToInstall || st is UpdateState.AwaitingInstallPermission || st is UpdateState.Installing) {
                    return@withLock false
                }
            }
            _state.value = UpdateState.Checking
            true
        }
        if (!start) return AppResult.Success(Unit)
        val now = clock.now()
        try {
            if (!manual) {
                val p = prefs.current()
                if (!p.autoCheckUpdate || !network.online || now - p.lastUpdateCheckAt < AUTO_INTERVAL_MS) {
                    _state.value = UpdateState.Idle
                    return AppResult.Success(Unit)
                }
            }
            if (manifestUrl.isBlank() || publicKeyBase64.isBlank()) {
                return if (manual) {
                    setFailure(UpdateStage.CHECK, UpdateErrorCode.URL_NOT_ALLOWED, retryable = false, emitFeedback = true)
                } else {
                    _state.value = UpdateState.Idle
                    AppResult.Success(Unit)
                }
            }
            val bytes = when (val r = fetcher.fetch(manifestUrl)) {
                is AppResult.Success -> r.value
                is AppResult.Failure -> return checkFailed(r.error, manual)
            }
            val manifest = when (val v = ManifestVerifier.verify(bytes, publicKeyBase64, allowedHosts, now, verifier)) {
                is AppResult.Success -> v.value
                is AppResult.Failure -> return checkFailed(v.error, manual)
            }
            return when (val decision = VersionPolicy.evaluate(manifest, currentVersionCode())) {
                is VersionDecision.UpToDate -> {
                    prefs.setLastUpdateCheckAt(now)
                    _state.value = UpdateState.UpToDate
                    if (manual) _feedback.tryEmit(UpdateFeedback.UpToDateManual)
                    delay(UP_TO_DATE_VISIBLE_MS)
                    if (_state.value is UpdateState.UpToDate) _state.value = UpdateState.Idle
                    AppResult.Success(Unit)
                }
                is VersionDecision.Available -> {
                    prefs.setLastUpdateCheckAt(now)
                    val p = prefs.current()
                    val hidden = !manual && p.dismissedUpdateVersionCode == manifest.versionCode
                    lastInfo = manifest
                    lastMandatory = decision.effectiveMandatory
                    _state.value = UpdateState.Available(manifest, decision.effectiveMandatory, hidden)
                    if (manual) _feedback.tryEmit(UpdateFeedback.AvailableManual(manifest))
                    AppResult.Success(Unit)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            return setFailure(UpdateStage.CHECK, UpdateErrorCode.NETWORK, retryable = true, emitFeedback = manual)
        }
    }

    private fun checkFailed(error: AppError, manual: Boolean): AppResult<Unit> {
        val rej = error as? AppError.UpdateRejected
        val code = rej?.code ?: UpdateErrorCode.VALIDATION
        val retryable = rej?.retryable ?: true
        _state.value = UpdateState.Failed(UpdateStage.CHECK, code, retryable)
        if (manual) _feedback.tryEmit(UpdateFeedback.Error(UpdateStage.CHECK, code))
        return AppResult.Failure(error)
    }

    private fun setFailure(stage: UpdateStage, code: UpdateErrorCode, retryable: Boolean, emitFeedback: Boolean): AppResult<Unit> {
        _state.value = UpdateState.Failed(stage, code, retryable)
        if (emitFeedback) _feedback.tryEmit(UpdateFeedback.Error(stage, code))
        return fail(AppError.UpdateRejected(code, retryable))
    }

    // ------------------------------------------------------------------ dismiss
    suspend fun dismiss(): AppResult<Unit> = mutex.withLock {
        val st = _state.value as? UpdateState.Available
            ?: return@withLock fail(AppError.Unexpected("invalid_state"))
        if (st.mandatory) return@withLock fail(AppError.CannotDismissMandatory)
        prefs.setDismissedUpdateVersionCode(st.info.versionCode)
        _state.value = st.copy(hidden = true)
        AppResult.Success(Unit)
    }

    // ------------------------------------------------------------------ download
    suspend fun download(): AppResult<Unit> {
        val deferred = mutex.withLock {
            val st = _state.value
            if (st !is UpdateState.Available) return fail(AppError.Unexpected("invalid_state"))
            if (st.hidden) return fail(AppError.Unexpected("invalid_state"))
            if (downloadJob != null) return fail(AppError.Conflict(ConflictReason.IN_FLIGHT))
            cancelRequested = false
            val pending = CompletableDeferred<AppResult<Unit>>()
            val info = st.info
            lastInfo = info
            lastMandatory = st.mandatory
            _state.value = UpdateState.Downloading(0, 0, info.sizeBytes)
            downloadJob = scope.launch {
                val myJob = currentCoroutineContext()[Job]
                try {
                    pending.complete(runDownload(info))
                } catch (e: CancellationException) {
                    pending.complete(fail(AppError.UpdateRejected(UpdateErrorCode.CANCELLED, retryable = true)))
                    throw e
                } finally {
                    mutex.withLock { if (downloadJob === myJob) downloadJob = null }
                }
            }
            pending
        }
        return deferred.await()
    }

    private suspend fun runDownload(info: UpdateManifest): AppResult<Unit> {
        val part = File(updatesDir, DownloadNaming.partName(info.versionCode))
        val target = File(updatesDir, DownloadNaming.fileName(info.versionCode))
        try {
            withContext(ioDispatcher) {
                part.parentFile?.mkdirs()
                part.delete()
            }
            val res = downloader.download(info.apkUrl, part, info.sizeBytes) { read, total -> onProgress(read, total) }
            if (res is AppResult.Failure) {
                part.delete()
                if (cancelRequested) {
                    cancelRequested = false
                    _state.value = UpdateState.Idle
                    return fail(AppError.UpdateRejected(UpdateErrorCode.CANCELLED, retryable = true))
                }
                val rej = res.error as? AppError.UpdateRejected
                val code = rej?.code ?: UpdateErrorCode.IO
                val retryable = rej?.retryable ?: true
                return setFailure(UpdateStage.DOWNLOAD, code, retryable, emitFeedback = false)
            }
            _state.value = UpdateState.Verifying
            if (!part.exists() || part.length() != info.sizeBytes) {
                part.delete()
                return setFailure(UpdateStage.VERIFY, UpdateErrorCode.SIZE_MISMATCH, retryable = true, emitFeedback = false)
            }
            val digest = withContext(ioDispatcher) { sha256Of(part) }
            if (digest != info.sha256) {
                part.delete()
                return setFailure(UpdateStage.VERIFY, UpdateErrorCode.HASH_MISMATCH, retryable = true, emitFeedback = false)
            }
            if (target.exists()) target.delete()
            val moved = withContext(ioDispatcher) {
                if (part.renameTo(target)) {
                    true
                } else {
                    try {
                        part.copyTo(target, overwrite = true)
                        part.delete()
                        target.exists()
                    } catch (e: Exception) {
                        part.delete()
                        target.delete()
                        false
                    }
                }
            }
            if (!moved) {
                return setFailure(UpdateStage.VERIFY, UpdateErrorCode.IO, retryable = true, emitFeedback = false)
            }
            _state.value = UpdateState.ReadyToInstall(info, needsPermission = !installer.canRequestPackageInstalls())
            return AppResult.Success(Unit)
        } catch (e: CancellationException) {
            part.delete()
            if (cancelRequested) {
                cancelRequested = false
                _state.value = UpdateState.Idle
            }
            throw e
        } catch (e: Exception) {
            part.delete()
            return setFailure(UpdateStage.DOWNLOAD, UpdateErrorCode.IO, retryable = true, emitFeedback = false)
        }
    }

    private fun onProgress(bytesRead: Long, expectedSize: Long) {
        if (expectedSize <= 0L) return
        while (true) {
            val cur = _state.value
            if (cur !is UpdateState.Downloading) return
            val clamped = bytesRead.coerceIn(0L, expectedSize)
            val percent = ((clamped * 100L) / expectedSize).toInt().coerceIn(0, 100)
            if (percent < cur.percent) return
            if (percent == cur.percent && clamped <= cur.bytesRead) return
            // Emit at least every 1% (chunk granularity); bytes never decrease.
            if (_state.compareAndSet(cur, UpdateState.Downloading(percent, clamped, expectedSize))) return
        }
    }

    suspend fun cancelDownload(): Boolean {
        val job: Job? = mutex.withLock {
            if (_state.value !is UpdateState.Downloading) return false
            cancelRequested = true
            _state.value = UpdateState.Idle
            val j = downloadJob
            downloadJob = null
            j
        }
        job?.cancel()
        return true
    }

    // ------------------------------------------------------------------ install
    suspend fun install(): AppResult<Unit> {
        val st = _state.value
        if (st !is UpdateState.ReadyToInstall) return fail(AppError.Unexpected("invalid_state"))
        if (!installer.canRequestPackageInstalls()) {
            installer.openInstallPermissionSettings()
            _state.value = UpdateState.AwaitingInstallPermission(st.info)
            return AppResult.Success(Unit)
        }
        return launchInstaller(st.info)
    }

    /**
     * Re-opens the system "install unknown apps" screen from [UpdateState.AwaitingInstallPermission]
     * without changing state; used by the "Buka Izin" action while waiting for the grant.
     */
    suspend fun openInstallPermissionSettings(): AppResult<Unit> {
        _state.value as? UpdateState.AwaitingInstallPermission
            ?: return fail(AppError.Unexpected("invalid_state"))
        installer.openInstallPermissionSettings()
        return AppResult.Success(Unit)
    }

    suspend fun onInstallPermissionResult(): AppResult<Unit> {
        val info = (_state.value as? UpdateState.AwaitingInstallPermission)?.info ?: return AppResult.Success(Unit)
        if (!installer.canRequestPackageInstalls()) return AppResult.Success(Unit)
        return launchInstaller(info)
    }

    private suspend fun launchInstaller(info: UpdateManifest): AppResult<Unit> {
        val file = File(updatesDir, DownloadNaming.fileName(info.versionCode))
        if (!file.exists()) {
            return setFailure(UpdateStage.INSTALL, UpdateErrorCode.IO, retryable = false, emitFeedback = false)
        }
        val res = installer.launchInstall(file)
        return if (res is AppResult.Success) {
            _state.value = UpdateState.Installing(info)
            res
        } else {
            val code = (res.errorOrNull() as? AppError.UpdateRejected)?.code ?: UpdateErrorCode.NO_ACTIVITY
            setFailure(UpdateStage.INSTALL, code, retryable = false, emitFeedback = false)
        }
    }

    // ------------------------------------------------------------------ retry / reset
    suspend fun retry(): AppResult<Unit> {
        val st = _state.value
        return when {
            st is UpdateState.Failed && st.stage == UpdateStage.CHECK -> check(manual = true)
            st is UpdateState.Failed && (st.stage == UpdateStage.DOWNLOAD || st.stage == UpdateStage.VERIFY) -> {
                val info = lastInfo ?: return fail(AppError.Unexpected("invalid_state"))
                val ok = mutex.withLock {
                    if (_state.value !is UpdateState.Failed || downloadJob != null) {
                        false
                    } else {
                        _state.value = UpdateState.Available(info, lastMandatory, hidden = false)
                        true
                    }
                }
                if (ok) download() else fail(AppError.Conflict(ConflictReason.IN_FLIGHT))
            }
            else -> fail(AppError.Unexpected("invalid_state"))
        }
    }

    suspend fun resetError() {
        mutex.withLock {
            if (_state.value is UpdateState.Failed) _state.value = UpdateState.Idle
        }
    }

    // ------------------------------------------------------------------ lifecycle
    /** Cold start: clean stale files, then attempt the throttled auto check (once per process). */
    suspend fun onColdStart() {
        cleanupFiles()
        check(manual = false)
    }

    suspend fun cleanupFiles() = withContext(ioDispatcher) {
        val files = updatesDir.listFiles() ?: return@withContext
        val current = currentVersionCode()
        for (f in files) {
            if (!f.isFile) continue
            val name = f.name
            if (name.endsWith(".part")) {
                f.delete()
                continue
            }
            val v = DownloadNaming.parseVersion(name)
            if (v != null && v <= current) f.delete()
        }
    }

    /**
     * Called when the app resumes / restarts after [UpdateState.Installing].
     * Returns true when an install completed (APK cleaned, feedback emitted).
     */
    suspend fun onAppStartup(): Boolean {
        val st = _state.value
        if (st is UpdateState.Installing) {
            return if (currentVersionCode() >= st.info.versionCode) {
                withContext(ioDispatcher) { File(updatesDir, DownloadNaming.fileName(st.info.versionCode)).delete() }
                _state.value = UpdateState.Idle
                _feedback.tryEmit(UpdateFeedback.UpdateInstalled)
                true
            } else {
                _state.value = UpdateState.ReadyToInstall(st.info, needsPermission = !installer.canRequestPackageInstalls())
                false
            }
        }
        return false
    }

    companion object {
        const val AUTO_INTERVAL_MS = 24L * 60L * 60L * 1000L
        const val UP_TO_DATE_VISIBLE_MS = 2_000L

        fun sha256Of(file: File): String {
            val md = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(32 * 1024)
                while (true) {
                    val r = input.read(buf)
                    if (r < 0) break
                    md.update(buf, 0, r)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }
}

/** Wraps unused-validation helper so callers can express invalid state uniformly in tests. */
internal fun invalidSelection(): AppResult<Nothing> = fail(AppError.Validation(ValidationCode.EMPTY_SELECTION))
