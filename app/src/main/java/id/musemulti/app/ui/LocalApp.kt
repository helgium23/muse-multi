package id.musemulti.app.ui

import androidx.compose.runtime.staticCompositionLocalOf
import id.musemulti.app.AppContainer

val LocalAppContainer = staticCompositionLocalOf<AppContainer> { error("AppContainer is not provided") }
