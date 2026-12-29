package id.musemulti.app.ui.login

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.musemulti.app.BuildConfig
import id.musemulti.app.core.AppResult
import id.musemulti.app.domain.AccountIdentity
import id.musemulti.app.domain.CompleteResult
import id.musemulti.app.domain.LoginMode
import id.musemulti.app.domain.LoginTarget
import id.musemulti.app.domain.LoginTicket
import id.musemulti.app.domain.SessionRequest
import id.musemulti.app.domain.SessionState
import id.musemulti.app.session.EngineSupport
import id.musemulti.app.session.MuseScripts
import id.musemulti.app.session.SessionSignals
import id.musemulti.app.session.SessionStateDetector
import id.musemulti.app.session.SessionWebController
import id.musemulti.app.ui.LocalAppContainer
import id.musemulti.app.ui.components.BackCircleButton
import id.musemulti.app.ui.components.ConfirmDialog
import id.musemulti.app.ui.misc.UnsupportedScreen
import id.musemulti.app.ui.session.WebViewSessionHost
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull

private data class ProbeResult(
    val title: String,
    val hasLoginForm: Boolean,
    val hasLoggedInMarker: Boolean,
    val selectorVersion: Int,
)

private fun parseProbe(raw: String?): ProbeResult? {
    if (raw.isNullOrBlank()) return null
    return try {
        val o = Json.parseToJsonElement(raw) as? JsonObject ?: return null
        fun bool(name: String) = (o[name] as? JsonPrimitive)?.takeIf { !it.isString }?.booleanOrNull ?: false
        fun str(name: String) = (o[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull.orEmpty()
        fun int(name: String) = (o[name] as? JsonPrimitive)?.takeIf { !it.isString }?.contentOrNull?.toIntOrNull() ?: 1
        ProbeResult(str("title"), bool("hasLoginForm"), bool("hasLoggedInMarker"), int("selectorVersion"))
    } catch (e: Exception) {
        null
    }
}

private fun parseIdentity(raw: String?): AccountIdentity? {
    if (raw.isNullOrBlank()) return null
    return try {
        val o = Json.parseToJsonElement(raw) as? JsonObject ?: return null
        fun str(name: String) = (o[name] as? JsonPrimitive)?.takeIf { it.isString }?.contentOrNull?.takeIf { it.isNotBlank() }
        val name = str("name")
        val hint = str("hint")
        if (name == null && hint == null) null else AccountIdentity(detectedName = name, identityHint = hint)
    } catch (e: Exception) {
        null
    }
}

/**
 * Official Muse login screen (new profile, quick login or re-login).
 * The WebView is bound to the ticket's profile (setProfile is its first call). Login is detected by
 * [SessionStateDetector] polling the versioned probe script, with "Saya sudah login" as manual fallback.
 */
@Composable
fun LoginScreen(
    accountId: String,
    onClosed: () -> Unit,
    onCompleted: (CompleteResult, LoginTarget, LoginMode) -> Unit,
) {
    val container = LocalAppContainer.current
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val accountState by produceState<Pair<Boolean, id.musemulti.app.data.db.AccountEntity?>>(false to null, accountId) {
        value = true to container.db.accountDao().getById(accountId)
    }
    val accountLoaded = accountState.first
    val account = accountState.second
    var ticket by remember { mutableStateOf<LoginTicket?>(null) }
    var unsupported by remember { mutableStateOf(false) }
    var completing by remember { mutableStateOf(false) }
    var loginError by remember { mutableStateOf<String?>(null) }
    var completionRequested by remember { mutableStateOf(false) }
    var lastAttemptAt by remember { mutableStateOf(0L) }
    var showCancelConfirm by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var pageFinished by remember { mutableStateOf(false) }
    val controllerRef = remember { mutableStateOf<SessionWebController?>(null) }

    DisposableEffect(accountId) {
        onDispose {
            controllerRef.value?.let { c ->
                container.sessionBridge.detach(accountId, c)
                c.flushCookies()
                c.destroy()
            }
            controllerRef.value = null
        }
    }

    LaunchedEffect(accountId, account?.id) {
        val acc = account ?: return@LaunchedEffect
        if (controllerRef.value != null) return@LaunchedEffect
        if (container.engine.support() is EngineSupport.Unsupported) {
            unsupported = true
            return@LaunchedEffect
        }
        val t = container.loginRegistry.get(accountId) ?: LoginTicket(
            accountId = acc.id,
            profileName = acc.profileName,
            mode = LoginMode.RELOGIN,
            target = LoginTarget.Home,
            placeholderName = null,
            startedAt = container.clock.now(),
        ).also { container.loginRegistry.put(it) }
        ticket = t
        runCatching { container.engine.ensureProfile(t.profileName) }
        val c = SessionWebController(
            context = context,
            profileName = t.profileName,
            tracker = container.tracker,
            testHostsEnabled = BuildConfig.TEST_HOSTS_ENABLED,
            log = container.log,
        )
        controllerRef.value = c
        container.sessionBridge.attach(accountId, c)
        c.onPageStarted = { pageFinished = false }
        c.onPageFinished = { _, _ -> pageFinished = true }
        c.load(SessionRequest.MUSE_HOME_URL)
    }

    fun triggerComplete() {
        if (completing) return
        val c = controllerRef.value ?: return
        completing = true
        loginError = null
        lastAttemptAt = container.clock.now()
        scope.launch {
            try {
                val identityRaw = (c.evaluate(MuseScripts.identityScript, 2_000L) as? AppResult.Success)?.value
                val identity = parseIdentity(identityRaw)
                c.flushCookies()
                when (val res = container.completeLogin.invoke(accountId, identity)) {
                    is AppResult.Success -> {
                        c.flushCookies()
                        val t = ticket
                        onCompleted(res.value, t?.target ?: LoginTarget.Home, t?.mode ?: LoginMode.RELOGIN)
                    }
                    is AppResult.Failure -> {
                        completing = false
                        loginError = strings.loginCompleteFailed
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                completing = false
                loginError = strings.loginCompleteFailed
            }
        }
    }

    // Poll the page while it is a loaded muse.ai document; two consistent signals flip to ACTIVE.
    // Completion is retried automatically (and after manual "I'm already signed in") until it
    // succeeds or the screen leaves, so a transient failure never strands the user here.
    val controller = controllerRef.value
    val currentTicket = ticket
    LaunchedEffect(controller, currentTicket?.accountId) {
        val c = controller ?: return@LaunchedEffect
        if (currentTicket == null) return@LaunchedEffect
        val detector = SessionStateDetector(SessionState.PENDING_LOGIN)
        while (isActive) {
            delay(1_000)
            if (completing || c.errorDescription != null) continue
            if (completionRequested) {
                if (container.clock.now() - lastAttemptAt >= 3_000L) triggerComplete()
                continue
            }
            if (!pageFinished) continue
            val url = c.currentUrl ?: continue
            val host = SessionStateDetector.hostOf(url)?.lowercase() ?: continue
            if (host != "muse.ai" && !host.endsWith(".muse.ai")) continue
            val raw = when (val r = c.evaluate(MuseScripts.probeScript(), 2_500L)) {
                is AppResult.Success -> r.value
                is AppResult.Failure -> continue
            }
            val probe = parseProbe(raw) ?: continue
            val eval = detector.evaluate(
                SessionSignals(
                    url = url,
                    title = probe.title,
                    hasLoginForm = probe.hasLoginForm,
                    hasLoggedInMarker = probe.hasLoggedInMarker,
                    isMainFrameFinished = true,
                    isChildFrame = false,
                    selectorVersion = probe.selectorVersion,
                ),
                container.clock.now(),
            )
            if (eval.transitionedToActive) {
                completionRequested = true
                triggerComplete()
            }
        }
    }

    fun handleBack() {
        if (completing) return
        val t = ticket
        when {
            t == null -> onClosed()
            t.mode == LoginMode.RELOGIN -> onClosed()
            else -> showCancelConfirm = true
        }
    }

    BackHandler(enabled = true) { handleBack() }

    if (unsupported) {
        UnsupportedScreen(onClose = onClosed)
        return
    }

    if (accountLoaded && account == null && !unsupported) {
        // Account disappeared (rolled back / deleted): nothing left to sign in to.
        LaunchedEffect(Unit) { onClosed() }
        return
    }
    if (account == null) {
        Box(Modifier.fillMaxSize().background(p.bg)) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = p.ink, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
            }
        }
        return
    }

    val isRelogin = ticket?.mode == LoginMode.RELOGIN
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 24.dp, end = 16.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackCircleButton(onClick = { handleBack() }, contentDescription = strings.back)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(strings.loginScreenTitle, color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = if (isRelogin) strings.loginHintRelogin else strings.loginHintNew,
                    color = p.sub,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !completing) { menuOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = strings.moreOptions, tint = p.ink, modifier = Modifier.size(22.dp))
                }
                DropdownMenu(
                    expanded = menuOpen,
                    onDismissRequest = { menuOpen = false },
                    containerColor = p.card,
                ) {
                    DropdownMenuItem(
                        text = { Text(strings.loginManualFallback, color = p.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                        onClick = {
                            menuOpen = false
                            completionRequested = true
                            triggerComplete()
                        },
                    )
                }
            }
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, bottom = 14.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Color.White),
        ) {
            val c = controllerRef.value
            if (c == null || ticket == null) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center,
                ) {
                    CircularProgressIndicator(color = p.ink, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(strings.loginLoading, color = p.sub, fontSize = 13.sp)
                }
            } else {
                WebViewSessionHost(
                    controller = c,
                    retryUrl = SessionRequest.MUSE_HOME_URL,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            val err = loginError
            if (err != null && !completing) {
                Column(
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(p.redSoft)
                        .clickable {
                            completionRequested = true
                            triggerComplete()
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(err, color = p.redDeep, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    Spacer(Modifier.height(4.dp))
                    Text(strings.retry, color = p.redDeep, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (completing) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color(0xE6FFFFFF)),
                    contentAlignment = Alignment.Center,
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = p.ink, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(strings.loginDetecting, color = p.ink, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }

    if (showCancelConfirm) {
        ConfirmDialog(
            icon = null,
            title = strings.loginCancelTitle,
            body = strings.loginCancelBody,
            confirmText = strings.loginCancelConfirm,
            cancelText = strings.loginContinue,
            destructive = true,
            onCancel = { showCancelConfirm = false },
            onConfirm = {
                showCancelConfirm = false
                scope.launch {
                    container.cancelNewAccount.invoke(accountId)
                    onClosed()
                }
            },
        )
    }
}
