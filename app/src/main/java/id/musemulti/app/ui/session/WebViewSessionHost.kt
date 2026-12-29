package id.musemulti.app.ui.session

import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import id.musemulti.app.session.SessionWebController
import id.musemulti.app.ui.components.ConfirmDialog
import id.musemulti.app.ui.components.PillButton
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings

/**
 * Renders the session WebView of [controller] (single profile) with:
 * - a thin progress bar,
 * - popup child WebView overlay (same profile) with a close button,
 * - main-frame error overlay with Retry,
 * - file chooser wiring and camera/microphone site-permission dialog.
 */
@Composable
fun WebViewSessionHost(
    controller: SessionWebController,
    retryUrl: String,
    modifier: Modifier = Modifier,
    showErrorOverlay: Boolean = true,
) {
    val context = LocalContext.current
    val appLabel = remember {
        try {
            context.applicationInfo.loadLabel(context.packageManager).toString()
        } catch (e: Exception) {
            "Muse Multi"
        }
    }
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    val openDoc = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val cb = pendingFileCallback
        pendingFileCallback = null
        cb?.onReceiveValue(if (uri != null) arrayOf(uri) else null)
    }
    val openDocs = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        val cb = pendingFileCallback
        pendingFileCallback = null
        cb?.onReceiveValue(if (uris.isNotEmpty()) uris.toTypedArray() else null)
    }

    DisposableEffect(controller) {
        controller.onFileChooser = { _, multiple, callback ->
            try {
                pendingFileCallback?.onReceiveValue(null)
            } catch (_: Exception) {
            }
            pendingFileCallback = callback
            try {
                if (multiple) openDocs.launch(arrayOf("*/*")) else openDoc.launch(arrayOf("*/*"))
                true
            } catch (e: Exception) {
                pendingFileCallback = null
                runCatching { callback.onReceiveValue(null) }
                false
            }
        }
        onDispose {
            controller.onFileChooser = null
            try {
                pendingFileCallback?.onReceiveValue(null)
            } catch (_: Exception) {
            }
            pendingFileCallback = null
        }
    }

    Box(modifier) {
        AndroidView(
            factory = { controller.webView },
            modifier = Modifier.fillMaxSize(),
        )

        // Thin progress bar.
        if (controller.progress in 1..99) {
            Box(Modifier.fillMaxWidth().height(3.dp).background(Color(0x22000000))) {
                Box(
                    Modifier
                        .fillMaxWidth((controller.progress / 100f).coerceIn(0f, 1f))
                        .height(3.dp)
                        .background(LocalMusePalette.current.blue),
                )
            }
        }

        val popup = controller.popupView
        if (popup != null) {
            key(popup) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Color.White),
                ) {
                    AndroidView(
                        factory = { popup },
                        modifier = Modifier.fillMaxSize(),
                    )
                    val p = LocalMusePalette.current
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(p.card)
                            .border(1.dp, p.line, CircleShape)
                            .clickable { controller.closePopup() },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = null, tint = p.ink, modifier = Modifier.size(20.dp))
                    }
                }
            }
        }

        if (showErrorOverlay && controller.errorDescription != null) {
            val p = LocalMusePalette.current
            val strings = LocalStrings.current
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(p.bg)
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
            ) {
                Box(
                    Modifier.size(72.dp).clip(CircleShape).background(p.soft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.CloudOff, contentDescription = null, tint = p.ink2, modifier = Modifier.size(30.dp))
                }
                Spacer(Modifier.height(16.dp))
                Text(
                    text = strings.loginError,
                    color = p.ink,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    lineHeight = 21.sp,
                )
                Spacer(Modifier.height(18.dp))
                PillButton(
                    text = strings.retry,
                    onClick = { controller.retryAfterError(retryUrl) },
                    height = 50.dp,
                )
            }
        }

        val permRequest = controller.sitePermissionRequest
        if (permRequest != null) {
            ConfirmDialog(
                icon = null,
                title = LocalStrings.current.sitePermissionTitle(appLabel),
                body = LocalStrings.current.sitePermissionBody,
                confirmText = LocalStrings.current.allow,
                cancelText = LocalStrings.current.deny,
                onConfirm = { controller.decideSitePermission(true) },
                onCancel = { controller.decideSitePermission(false) },
            )
        }
    }
}

@Suppress("unused")
private fun WebView.unusedHostRef() = this
