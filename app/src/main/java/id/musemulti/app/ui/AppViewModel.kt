package id.musemulti.app.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import id.musemulti.app.AppContainer
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Lang
import id.musemulti.app.data.prefs.AppPreferences
import id.musemulti.app.domain.lock.LockState
import id.musemulti.app.domain.lock.PinResult
import id.musemulti.app.domain.undo.UndoOffer
import id.musemulti.app.update.UpdateFeedback
import id.musemulti.app.update.UpdateState
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ToastMessage(
    val id: Long,
    val text: String,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null,
)

/** App-scoped UI state: preferences, lock, undo slot, updater state, transient toast. */
class AppViewModel(val container: AppContainer) : ViewModel() {
    val prefs: StateFlow<AppPreferences> = container.prefs.flow
        .stateIn(viewModelScope, SharingStarted.Eagerly, AppPreferences())

    val ready: StateFlow<Boolean> = container.ready
    val lockState: StateFlow<LockState> = container.lockManager.state
    val undoOffer: StateFlow<UndoOffer?> = container.undoManager.current
    val updateState: StateFlow<UpdateState> = container.updateManager.state

    private val _toast = MutableStateFlow<ToastMessage?>(null)
    val toast: StateFlow<ToastMessage?> = _toast.asStateFlow()

    private var toastSeq = 0L
    private var toastJob: kotlinx.coroutines.Job? = null

    init {
        viewModelScope.launch {
            container.updateManager.feedback.collect { fb -> onUpdateFeedback(fb) }
        }
    }

    val strings: MuseStrings get() = MuseStrings(prefs.value.language)

    fun showToast(text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null, durationMs: Long = 2_800L) {
        toastJob?.cancel()
        val msg = ToastMessage(++toastSeq, text, actionLabel, onAction)
        _toast.value = msg
        toastJob = viewModelScope.launch {
            delay(durationMs)
            if (_toast.value?.id == msg.id) _toast.value = null
        }
    }

    fun dismissToast() {
        toastJob?.cancel()
        _toast.value = null
    }

    // ------------------------------------------------------------------ undo
    fun undo(offerId: Long) {
        viewModelScope.launch {
            when (container.undoManager.undo(offerId)) {
                is AppResult.Success -> Unit
                is AppResult.Failure -> showToast(strings.undoFailed)
            }
        }
    }

    // ------------------------------------------------------------------ prefs
    fun setShowCircles(value: Boolean) {
        viewModelScope.launch { container.setShowCircles.invoke(value) }
    }

    fun setDarkTheme(value: Boolean) {
        viewModelScope.launch { container.setDarkTheme.invoke(value) }
    }

    fun setLanguage(lang: Lang) {
        viewModelScope.launch { container.setLanguage.invoke(lang) }
    }

    fun setAutoCheck(value: Boolean) {
        viewModelScope.launch { container.setAutoCheckUpdate.invoke(value) }
    }

    fun setAutoLock(seconds: Int) {
        viewModelScope.launch { container.setAutoLockTimeout.invoke(seconds) }
    }

    fun setNotificationsEnabled(value: Boolean) {
        viewModelScope.launch {
            container.prefs.setNotificationsEnabled(value)
            runCatching { container.monitorController.apply(value) }
        }
    }

    // ------------------------------------------------------------------ updater
    fun checkUpdate() {
        viewModelScope.launch { container.updateManager.check(manual = true) }
    }

    fun downloadUpdate() {
        viewModelScope.launch { container.updateManager.download() }
    }

    fun cancelDownload() {
        viewModelScope.launch {
            if (container.updateManager.cancelDownload()) showToast(strings.updateCancelled)
        }
    }

    fun installUpdate() {
        viewModelScope.launch {
            when (container.updateManager.state.value) {
                is UpdateState.AwaitingInstallPermission -> container.updateManager.openInstallPermissionSettings()
                else -> container.updateManager.install()
            }
        }
    }

    fun retryUpdate() {
        viewModelScope.launch { container.updateManager.retry() }
    }

    fun resetUpdateError() {
        viewModelScope.launch { container.updateManager.resetError() }
    }

    fun laterUpdate() {
        viewModelScope.launch {
            val st = container.updateManager.state.value
            if (st is UpdateState.Available && st.mandatory) return@launch
            when (container.updateManager.dismiss()) {
                is AppResult.Success -> showToast(strings.updateDismissed)
                is AppResult.Failure -> Unit
            }
        }
    }

    private fun onUpdateFeedback(fb: UpdateFeedback) {
        val s = strings
        when (fb) {
            is UpdateFeedback.UpToDateManual -> showToast(s.updateUpToDate)
            is UpdateFeedback.AvailableManual -> showToast(s.updateNewAvailable)
            is UpdateFeedback.UpdateInstalled -> showToast(s.updateInstalled)
            is UpdateFeedback.Error -> showToast(s.updateError(fb.stage.name, fb.code.name))
        }
    }

    // ------------------------------------------------------------------ lock / lifecycle
    suspend fun verifyPin(pin: String): PinResult = container.lockManager.verifyPin(pin)

    fun onBiometricResult(success: Boolean) {
        container.lockManager.onBiometricResult(success)
    }

    fun onAppBackgrounded() {
        id.musemulti.app.notifications.ForegroundTracker.foreground = false
        container.foregroundPreviewMonitor.setForeground(false)
        container.lockManager.onAppBackgrounded(container.clock.now())
    }

    fun onAppForegrounded() {
        id.musemulti.app.notifications.ForegroundTracker.foreground = true
        container.foregroundPreviewMonitor.setForeground(true)
        runCatching { container.monitorController.sync() }
        viewModelScope.launch {
            container.lockManager.onAppForegrounded(container.clock.now())
            val st = container.updateManager.state.value
            if (st is UpdateState.AwaitingInstallPermission) {
                container.updateManager.onInstallPermissionResult()
            }
        }
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = AppViewModel(container) as T
    }
}
