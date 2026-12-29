package id.musemulti.app.testutil

import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Clock
import id.musemulti.app.core.IdGenerator
import id.musemulti.app.core.NetworkMonitor
import id.musemulti.app.core.fail
import id.musemulti.app.session.EngineSupport
import id.musemulti.app.session.InMemoryProfileSessionTracker
import id.musemulti.app.session.ProfileEngine
import id.musemulti.app.session.ProfileSessionTracker
import id.musemulti.app.session.PurgeOutcome
import id.musemulti.app.update.ApkDownloader
import id.musemulti.app.update.ApkInstaller
import id.musemulti.app.update.ManifestFetcher
import java.io.File

/** Deterministic wall clock for tests. Never reads the real time. */
class FakeClock(var now: Long = 1_700_000_000_000L) : Clock {
    override fun now(): Long = now

    fun advance(ms: Long) {
        now += ms
    }
}

/** Deterministic sequential IDs: id-1, id-2, ... */
class SeqIdGenerator(private val prefix: String = "id") : IdGenerator {
    private var next = 0
    val issued = mutableListOf<String>()
    override fun newId(): String = "$prefix-${++next}".also { issued += it }
}

class FakeNetworkMonitor(override var online: Boolean = true) : NetworkMonitor

/**
 * In-memory [ProfileEngine] that mirrors the real WebView engine rules:
 * - purgeProfileNow returns Failed(PROFILE_IN_MEMORY) when the profile was instantiated in this "process";
 * - NotFound for unknown profiles;
 * - can be scripted to throw or return a custom outcome.
 */
class FakeProfileEngine(
    var supportResult: EngineSupport = EngineSupport.Supported,
    val tracker: ProfileSessionTracker = InMemoryProfileSessionTracker(),
) : ProfileEngine {
    val ensureCalls = mutableListOf<String>()
    val wipeCalls = mutableListOf<String>()
    val purgeCalls = mutableListOf<String>()
    var clearHttpCacheCalls = 0
    var clearHttpCacheResult: Boolean = true
    var clearHttpCacheThrows: Exception? = null
    val knownProfiles: MutableSet<String> = mutableSetOf()
    val purgeExceptions = mutableMapOf<String, Exception>()
    var purgeOverride: ((String) -> PurgeOutcome?)? = null
    var ensureOverride: ((String) -> AppResult<Unit>?)? = null

    override fun support(): EngineSupport = supportResult

    override suspend fun ensureProfile(profileName: String): AppResult<Unit> {
        ensureCalls += profileName
        ensureOverride?.invoke(profileName)?.let { return it }
        if (!id.musemulti.app.session.ProfileNames.isValid(profileName)) {
            return fail(AppError.Validation(id.musemulti.app.core.ValidationCode.INVALID))
        }
        if (support() is EngineSupport.Unsupported) return fail(AppError.EngineUnsupported)
        knownProfiles += profileName
        return AppResult.Success(Unit)
    }

    override suspend fun wipeSessionData(profileName: String): AppResult<Unit> {
        wipeCalls += profileName
        return AppResult.Success(Unit)
    }

    override suspend fun purgeProfileNow(profileName: String): PurgeOutcome {
        purgeCalls += profileName
        purgeOverride?.invoke(profileName)?.let { return it }
        purgeExceptions[profileName]?.let { throw it }
        if (tracker.isInstantiated(profileName)) return PurgeOutcome.Failed("PROFILE_IN_MEMORY")
        return if (knownProfiles.remove(profileName)) PurgeOutcome.Success else PurgeOutcome.NotFound
    }

    override suspend fun clearHttpCache(): Boolean {
        clearHttpCacheCalls++
        clearHttpCacheThrows?.let { throw it }
        return clearHttpCacheResult
    }
}

/** Scriptable manifest fetcher. */
class FakeManifestFetcher(
    var result: AppResult<ByteArray> = fail(AppError.UpdateRejected(id.musemulti.app.core.UpdateErrorCode.NETWORK, retryable = true)),
) : ManifestFetcher {
    val urls = mutableListOf<String>()
    var onFetch: (suspend (String) -> AppResult<ByteArray>)? = null

    override suspend fun fetch(url: String): AppResult<ByteArray> {
        urls += url
        onFetch?.let { return it(url) }
        return result
    }
}

/** Scriptable APK downloader. Writes [payload] to the part file and reports progress. */
class FakeApkDownloader(
    var payload: ByteArray = ByteArray(0),
    var result: AppResult<Unit>? = null,
    var chunkSize: Int = 64 * 1024,
) : ApkDownloader {
    val calls = mutableListOf<Triple<String, File, Long>>()
    var throwCancellation = false
    var onDownload: (suspend (String, File, Long, (Long, Long) -> Unit) -> AppResult<Unit>)? = null
    var started = kotlinx.coroutines.CompletableDeferred<Unit>()
    var gate: kotlinx.coroutines.CompletableDeferred<Unit>? = null

    override suspend fun download(
        url: String,
        destPart: File,
        expectedSize: Long,
        onProgress: (bytesRead: Long, total: Long) -> Unit,
    ): AppResult<Unit> {
        calls += Triple(url, destPart, expectedSize)
        started.complete(Unit)
        onDownload?.let { return it(url, destPart, expectedSize, onProgress) }
        gate?.await()
        if (throwCancellation) throw kotlinx.coroutines.CancellationException("cancelled")
        destPart.parentFile?.mkdirs()
        destPart.delete()
        var written = 0
        val out = destPart.outputStream()
        out.use { o ->
            while (written < payload.size) {
                val end = minOf(payload.size, written + chunkSize)
                o.write(payload, written, end - written)
                written = end
                onProgress(written.toLong(), expectedSize)
            }
        }
        result?.let { r ->
            if (r is AppResult.Failure) destPart.delete()
            return r
        }
        return AppResult.Success(Unit)
    }
}

/** Fake system installer; records calls. */
class FakeInstaller(
    var canInstall: Boolean = true,
    var launchResult: AppResult<Unit> = AppResult.Success(Unit),
    var onOpenSettings: () -> Unit = {},
) : ApkInstaller {
    val installed = mutableListOf<File>()
    var openSettingsCalls = 0

    override fun canRequestPackageInstalls(): Boolean = canInstall

    override fun openInstallPermissionSettings() {
        openSettingsCalls++
        onOpenSettings()
    }

    override fun launchInstall(apkFile: File): AppResult<Unit> {
        installed += apkFile
        return launchResult
    }
}
