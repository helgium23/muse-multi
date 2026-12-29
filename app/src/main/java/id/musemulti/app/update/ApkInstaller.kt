package id.musemulti.app.update

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.UpdateErrorCode
import id.musemulti.app.core.fail
import java.io.File

interface ApkInstaller {
    fun canRequestPackageInstalls(): Boolean
    fun openInstallPermissionSettings()

    /** Launches the system package installer for the verified APK inside `cacheDir/updates/`. */
    fun launchInstall(apkFile: File): AppResult<Unit>
}

class AndroidApkInstaller(
    private val context: Context,
    private val packageName: String = context.packageName,
) : ApkInstaller {
    override fun canRequestPackageInstalls(): Boolean =
        context.packageManager.canRequestPackageInstalls()

    override fun openInstallPermissionSettings() {
        try {
            val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                data = Uri.parse("package:$packageName")
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        } catch (e: Exception) {
            // Settings screen not available on this device; state stays AwaitingInstallPermission.
        }
    }

    override fun launchInstall(apkFile: File): AppResult<Unit> {
        return try {
            val uri = FileProvider.getUriForFile(context, "$packageName.fileprovider", apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, APK_MIME)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                clipData = ClipData.newRawUri("apk", uri)
            }
            if (intent.resolveActivity(context.packageManager) == null) {
                return fail(AppError.UpdateRejected(UpdateErrorCode.NO_ACTIVITY, retryable = false))
            }
            context.startActivity(intent)
            AppResult.Success(Unit)
        } catch (e: Exception) {
            fail(AppError.UpdateRejected(UpdateErrorCode.NO_ACTIVITY, retryable = false))
        }
    }

    companion object {
        const val APK_MIME = "application/vnd.android.package-archive"
    }
}
