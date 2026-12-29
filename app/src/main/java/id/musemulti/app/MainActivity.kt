package id.musemulti.app

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.fragment.app.FragmentActivity
import id.musemulti.app.ui.AppViewModel
import id.musemulti.app.ui.MuseApp

/**
 * Single-Activity host. Extends FragmentActivity because [androidx.biometric.BiometricPrompt]
 * requires a FragmentActivity host.
 */
class MainActivity : FragmentActivity() {
    private val appViewModel: AppViewModel
        get() = (application as MuseMultiApp).appViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val vm = appViewModel
        setContent {
            MuseApp(vm = vm, activity = this)
        }
    }

    override fun onStart() {
        super.onStart()
        appViewModel.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        appViewModel.onAppBackgrounded()
    }
}
