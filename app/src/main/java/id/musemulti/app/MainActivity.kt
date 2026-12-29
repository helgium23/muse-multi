package id.musemulti.app

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import id.musemulti.app.notifications.NotificationPermission
import id.musemulti.app.ui.AppViewModel
import id.musemulti.app.ui.MuseApp

/**
 * Single-Activity host. Extends FragmentActivity because [androidx.biometric.BiometricPrompt]
 * requires a FragmentActivity host.
 */
class MainActivity : FragmentActivity() {
    private val appViewModel: AppViewModel
        get() = (application as MuseMultiApp).appViewModel

    private var pendingNotificationPermission: ((Boolean) -> Unit)? = null

    /**
     * Requests POST_NOTIFICATIONS (Android 13+) with a fixed lower-16-bit request code.
     * FragmentActivity rejects the random codes Compose's rememberLauncherForActivityResult
     * can generate for permission contracts, so the runtime request is owned here.
     */
    fun requestNotificationPermission(onResult: (Boolean) -> Unit) {
        if (Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        ) {
            onResult(NotificationPermission.isGranted(this))
            return
        }
        pendingNotificationPermission = onResult
        ActivityCompat.requestPermissions(
            this,
            arrayOf(Manifest.permission.POST_NOTIFICATIONS),
            REQUEST_POST_NOTIFICATIONS,
        )
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_POST_NOTIFICATIONS) {
            val callback = pendingNotificationPermission
            pendingNotificationPermission = null
            val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
            callback?.invoke(granted)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handleNotificationIntent(intent)
        enableEdgeToEdge()
        val vm = appViewModel
        setContent {
            MuseApp(vm = vm, activity = this)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleNotificationIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        appViewModel.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        appViewModel.onAppBackgrounded()
    }

    /** Routes a notification tap into the app and clears that account's message notification. */
    private fun handleNotificationIntent(intent: Intent?) {
        val accountId = intent?.getStringExtra(EXTRA_OPEN_ACCOUNT_ID)?.takeIf { it.isNotBlank() } ?: return
        intent.removeExtra(EXTRA_OPEN_ACCOUNT_ID)
        val app = application as MuseMultiApp
        app.container.pendingChatAccountId.value = accountId
        app.container.notifier.cancelMessage(accountId)
    }

    companion object {
        const val EXTRA_OPEN_ACCOUNT_ID = "id.musemulti.app.extra.OPEN_ACCOUNT_ID"
        private const val REQUEST_POST_NOTIFICATIONS = 0x4D01
    }
}
