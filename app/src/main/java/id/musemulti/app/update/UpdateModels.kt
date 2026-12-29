package id.musemulti.app.update

import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.core.UpdateStage

data class UpdateManifest(
    val schema: Int,
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val mandatory: Boolean,
    val minSupportedVersionCode: Int,
    val publishedAt: String,
    val changelog: List<String>,
)

sealed interface VersionDecision {
    data object UpToDate : VersionDecision
    data class Available(val manifest: UpdateManifest, val effectiveMandatory: Boolean) : VersionDecision
}

object VersionPolicy {
    fun evaluate(manifest: UpdateManifest, currentVersionCode: Int): VersionDecision {
        if (manifest.versionCode <= currentVersionCode) return VersionDecision.UpToDate
        return VersionDecision.Available(
            manifest = manifest,
            effectiveMandatory = manifest.mandatory || manifest.minSupportedVersionCode > currentVersionCode,
        )
    }
}

object DownloadNaming {
    private val APK_RE = Regex("^muse-multi-(\\d+)\\.apk$")

    /** File name for a version code; rejects non-positive / extreme invalid values. */
    fun fileName(versionCode: Int): String {
        require(versionCode > 0) { "versionCode must be positive" }
        return "muse-multi-$versionCode.apk"
    }

    fun partName(versionCode: Int): String = fileName(versionCode) + ".part"

    fun parseVersion(name: String): Int? = APK_RE.matchEntire(name)?.groupValues?.get(1)?.toIntOrNull()
}

sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object UpToDate : UpdateState
    data class Available(val info: UpdateManifest, val mandatory: Boolean, val hidden: Boolean) : UpdateState
    data class Downloading(val percent: Int, val bytesRead: Long, val totalBytes: Long) : UpdateState
    data object Verifying : UpdateState
    data class ReadyToInstall(val info: UpdateManifest, val needsPermission: Boolean) : UpdateState
    data class AwaitingInstallPermission(val info: UpdateManifest) : UpdateState
    data class Installing(val info: UpdateManifest) : UpdateState
    data class Failed(val stage: UpdateStage, val code: UpdateErrorCode, val retryable: Boolean) : UpdateState
}

sealed interface UpdateFeedback {
    data object UpToDateManual : UpdateFeedback
    data class AvailableManual(val info: UpdateManifest) : UpdateFeedback
    data class Error(val stage: UpdateStage, val code: UpdateErrorCode) : UpdateFeedback
    data object UpdateInstalled : UpdateFeedback
}

object GitHubHosts {
    /** Default allowed hosts for manifest + APK URLs (GitHub Releases). */
    val DEFAULT: Set<String> = setOf(
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "raw.githubusercontent.com",
    )
}
