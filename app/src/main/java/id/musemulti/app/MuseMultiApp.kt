package id.musemulti.app

import android.app.Application
import id.musemulti.app.ui.AppViewModel

/** Application entry: builds the manual DI graph once and runs the cold-start sequence. */
class MuseMultiApp : Application() {
    lateinit var container: AppContainer
        private set

    lateinit var appViewModel: AppViewModel
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        appViewModel = AppViewModel(container)
        container.runStartup()
    }
}
