package id.musemulti.app.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.musemulti.app.BuildConfig
import id.musemulti.app.core.AppResult
import id.musemulti.app.domain.SessionRequest
import id.musemulti.app.notifications.ForegroundTracker
import id.musemulti.app.session.ActivityPoller
import id.musemulti.app.session.SessionWebController
import id.musemulti.app.session.UsagePoller
import id.musemulti.app.ui.LocalAppContainer
import id.musemulti.app.ui.components.LoadingBox
import id.musemulti.app.ui.session.WebViewSessionHost
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/**
 * Full-screen session screen: the account's isolated Muse WebView fills the entire window,
 * edge-to-edge, with only a small translucent floating back button on top.
 *
 * The WebView is owned for the lifetime of this screen and kept attached to the JS bridge so
 * the existing session/activity/token pollers continue to work while the page is visible.
 * Back (system or button) walks WebView history and closes popups first, then leaves the screen.
 */
@Composable
fun ChatScreen(
    accountId: String,
    onBack: () -> Unit,
) {
    val container = LocalAppContainer.current
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val context = LocalContext.current

    val chatData by remember(accountId) { container.observeChat.invoke(accountId) }
        .collectAsStateWithLifecycle(initialValue = null)
    var controller by remember { mutableStateOf<SessionWebController?>(null) }
    var attached by remember { mutableStateOf(false) }
    var pageFinished by remember { mutableStateOf(false) }

    val poller = remember(accountId) {
        ActivityPoller(
            accountId = accountId,
            bridge = container.sessionBridge,
            refresh = { id, snapshot, fetchedAt ->
                container.refreshActivity.invoke(id, snapshot, fetchedAt) is AppResult.Success
            },
            clock = container.clock,
            log = container.log,
        )
    }
    val usagePoller = remember(accountId) {
        UsagePoller(
            accountId = accountId,
            bridge = container.sessionBridge,
            refresh = { id, snapshot, fetchedAt ->
                container.refreshUsage.invoke(id, snapshot, fetchedAt) is AppResult.Success
            },
            clock = container.clock,
            actionId = { container.usageActionIdStore.current() },
            onActionId = { container.usageActionIdStore.update(it) },
            log = container.log,
        )
    }

    // Opening the screen counts as opening the session and clears this account's notification.
    // While this chat is on screen in the foreground, new-message notifications for it are muted
    // (the cursor still advances).
    LaunchedEffect(accountId) {
        ForegroundTracker.openChatAccountId = accountId
        runCatching { container.notifier.cancelMessage(accountId) }
        runCatching { container.openSession.invoke(accountId) }
    }

    // Own the session WebView for the lifetime of this screen.
    DisposableEffect(accountId) {
        onDispose {
            if (ForegroundTracker.openChatAccountId == accountId) {
                ForegroundTracker.openChatAccountId = null
            }
            controller?.let { c ->
                container.sessionBridge.detach(accountId, c)
                c.flushCookies()
                c.destroy()
            }
            controller = null
        }
    }

    LaunchedEffect(accountId, chatData?.account?.profileName) {
        val acc = chatData?.account ?: return@LaunchedEffect
        if (controller != null) return@LaunchedEffect
        val c = SessionWebController(
            context = context,
            profileName = acc.profileName,
            tracker = container.tracker,
            testHostsEnabled = BuildConfig.TEST_HOSTS_ENABLED,
            log = container.log,
        )
        c.onPageStarted = { if (controller === c) pageFinished = false }
        c.onPageFinished = { _, _ -> if (controller === c) pageFinished = true }
        controller = c
        c.load(SessionRequest.MUSE_HOME_URL)
    }

    val activeController = controller
    LaunchedEffect(activeController) {
        if (activeController == null) return@LaunchedEffect
        container.sessionBridge.attach(accountId, activeController)
        attached = true
        try {
            awaitCancellation()
        } finally {
            attached = false
            pageFinished = false
            container.sessionBridge.detach(accountId, activeController)
        }
    }

    // Extract activity + token balance roughly every 5 s (pollers keep their own throttle) once
    // the page has finished loading in the visible WebView.
    LaunchedEffect(attached, pageFinished) {
        if (!attached || !pageFinished) return@LaunchedEffect
        while (isActive) {
            if (activeController?.errorDescription == null) {
                runCatching {
                    poller.refresh(force = false)
                    usagePoller.refresh(force = false)
                }
            }
            delay(1_500)
        }
    }

    BackHandler(enabled = true) {
        if (activeController?.goBack() != true) onBack()
    }

    val account = chatData?.account
    if (account == null) {
        Box(Modifier.fillMaxSize().background(p.bg)) { LoadingBox() }
        return
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .imePadding(),
    ) {
        if (activeController != null) {
            WebViewSessionHost(
                controller = activeController,
                retryUrl = SessionRequest.MUSE_HOME_URL,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            LoadingBox()
        }

        // Small semi-transparent floating back control (never part of the web content).
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(start = 12.dp, top = 8.dp)
                .size(38.dp)
                .clip(CircleShape)
                .background(p.card.copy(alpha = 0.72f))
                .border(1.dp, p.line.copy(alpha = 0.55f), CircleShape)
                .clickable {
                    if (activeController?.goBack() != true) onBack()
                },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = strings.back,
                tint = p.ink,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
