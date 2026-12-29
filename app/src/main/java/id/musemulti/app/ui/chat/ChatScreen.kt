package id.musemulti.app.ui.chat

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PanTool
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Warning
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.musemulti.app.BuildConfig
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.RelativeTimeFormatter
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.data.db.PendingPermissionEntity
import id.musemulti.app.data.db.SessionStates
import id.musemulti.app.domain.SessionRequest
import id.musemulti.app.domain.SessionState
import id.musemulti.app.domain.session
import id.musemulti.app.session.ActivityPoller
import id.musemulti.app.session.ChatController
import id.musemulti.app.session.ChatError
import id.musemulti.app.session.ChatMode
import id.musemulti.app.session.ChatScripts
import id.musemulti.app.session.ChatSendResult
import id.musemulti.app.session.PermissionDecision
import id.musemulti.app.session.PermissionResponder
import id.musemulti.app.session.RespondError
import id.musemulti.app.session.RespondResult
import id.musemulti.app.session.SessionWebController
import id.musemulti.app.session.UsagePoller
import id.musemulti.app.ui.AppViewModel
import id.musemulti.app.ui.LocalAppContainer
import id.musemulti.app.ui.components.AccountAvatar
import id.musemulti.app.ui.components.AvatarRing
import id.musemulti.app.ui.components.BackCircleButton
import id.musemulti.app.ui.components.LoadingBox
import id.musemulti.app.ui.components.OutlinePillButton
import id.musemulti.app.ui.components.PillButton
import id.musemulti.app.ui.components.TokenChip
import id.musemulti.app.ui.session.WebViewSessionHost
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private data class Resolution(
    val decision: PermissionDecision,
    val permission: PendingPermissionEntity,
    val detail: String? = null,
)

private fun permissionSummary(p: PendingPermissionEntity): String =
    id.musemulti.app.domain.Projections.permissionSummary(p)

/**
 * "Izin & Chat" screen (design screen 04). Hosts the account's session WebView inline (expandable)
 * and keeps it alive only while this screen is composed. Activity extraction and permission
 * answer scripts only run against that visible WebView through [SessionJsBridge].
 */
@Composable
fun ChatScreen(
    accountId: String,
    appVm: AppViewModel,
    onBack: () -> Unit,
    onOpenLogin: (accountId: String) -> Unit,
) {
    val container = LocalAppContainer.current
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val chatData by remember(accountId) { container.observeChat.invoke(accountId) }
        .collectAsStateWithLifecycle(initialValue = null)
    var controller by remember { mutableStateOf<SessionWebController?>(null) }
    var sessionOpen by remember { mutableStateOf(false) }
    var attached by remember { mutableStateOf(false) }
    var pageFinished by remember { mutableStateOf(false) }
    var respondingId by remember { mutableStateOf<String?>(null) }
    var lastResolution by remember { mutableStateOf<Resolution?>(null) }
    var draft by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var menuOpen by remember { mutableStateOf(false) }
    var reloadRequested by remember { mutableStateOf(false) }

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
    val stale by poller.stale.collectAsStateWithLifecycle()
    // Token balance ("sisa token") from Muse's subscription endpoint: polled alongside activity
    // while the inline session is expanded and refreshed right after chat/permission actions.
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
    suspend fun refreshAll(force: Boolean): Boolean {
        val activity = poller.refresh(force = force) is AppResult.Success
        usagePoller.refresh(force = force)
        return activity
    }
    val responder = remember(accountId) {
        PermissionResponder(
            db = container.db,
            bridge = container.sessionBridge,
            refresh = { refreshAll(true) },
            timeoutMs = 5_000L,
        )
    }
    val chatController = remember(accountId) {
        ChatController(
            db = container.db,
            bridge = container.sessionBridge,
            refresh = { refreshAll(true) },
            mode = { ChatMode.INJECT },
            timeoutMs = 5_000L,
        )
    }

    // Opening the chat counts as opening the session: records lastOpenedAt and clears the "New" badge.
    LaunchedEffect(accountId) {
        runCatching { container.openSession.invoke(accountId) }
    }

    // Own the session WebView for the lifetime of this screen.
    DisposableEffect(accountId) {
        onDispose {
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

    // Attach to the JS bridge only while the inline WebView panel is expanded on this screen.
    val activeController = controller
    LaunchedEffect(sessionOpen, activeController) {
        if (!sessionOpen || activeController == null) return@LaunchedEffect
        container.sessionBridge.attach(accountId, activeController)
        attached = true
        try {
            kotlinx.coroutines.awaitCancellation()
        } finally {
            attached = false
            pageFinished = false
            container.sessionBridge.detach(accountId, activeController)
        }
    }

    // Extract activity + token balance roughly every 5 s (throttled) while the session panel is
    // expanded. Both pollers keep their own throttle window, so this 1.5 s tick stays cheap.
    LaunchedEffect(attached, pageFinished) {
        if (!attached || !pageFinished) return@LaunchedEffect
        while (isActive) {
            if (activeController?.errorDescription == null) {
                runCatching { refreshAll(false) }
            }
            delay(1_500)
        }
    }

    // Stale-banner "Reload": force an immediate extraction once the session WebView is attached
    // and finished loading (opening the session panel first when it is collapsed).
    LaunchedEffect(reloadRequested, attached, pageFinished) {
        if (!reloadRequested || !attached || !pageFinished) return@LaunchedEffect
        if (activeController?.errorDescription == null) {
            runCatching { refreshAll(true) }
        }
        reloadRequested = false
    }

    val account = chatData?.account
    BackHandler(enabled = true) {
        // Back is ignored while a permission response is in flight (spec §8.7 row 1).
        if (respondingId != null) return@BackHandler
        if (sessionOpen && attached) {
            // Collapse the session panel first when it is open.
            sessionOpen = false
        } else {
            onBack()
        }
    }

    if (account == null) {
        Box(Modifier.fillMaxSize().background(p.bg)) { LoadingBox() }
        return
    }

    val session = account.session()
    val permissions = chatData?.permissions.orEmpty()
    val now = container.clock.now()

    fun handleRespondResult(res: RespondResult, permission: PendingPermissionEntity, decision: PermissionDecision) {
        when (res) {
            is RespondResult.Resolved -> lastResolution = Resolution(decision, permission, permission.action)
            is RespondResult.AckedRefreshFailed -> lastResolution = Resolution(decision, permission, permission.action)
            is RespondResult.AlreadyResolved -> {
                appVm.showToast(strings.permissionAlreadyResolved)
                scope.launch { runCatching { refreshAll(true) } }
            }
            is RespondResult.Failed -> {
                val msg = when (res.reason) {
                    RespondError.SESSION_UNAVAILABLE -> strings.permissionSessionUnavailable
                    RespondError.PAGE_CHANGED -> strings.permissionPageChanged
                    RespondError.TIMEOUT -> strings.permissionTimeout
                    RespondError.VALIDATION, RespondError.IN_FLIGHT -> strings.permissionFailed
                    RespondError.NETWORK -> strings.chatSendFailed
                    RespondError.UNKNOWN -> strings.permissionFailed
                }
                appVm.showToast(msg)
                scope.launch { runCatching { refreshAll(true) } }
            }
        }
    }

    fun respond(permissionId: String, decision: PermissionDecision) {
        val permission = permissions.firstOrNull { it.id == permissionId } ?: return
        if (respondingId != null) return
        if (!attached || !pageFinished) {
            if (!sessionOpen) sessionOpen = true
            appVm.showToast(strings.permissionSessionUnavailable)
            return
        }
        respondingId = permissionId
        scope.launch {
            val res = responder.respond(accountId, permissionId, decision)
            respondingId = null
            handleRespondResult(res, permission, decision)
        }
    }

    fun send() {
        if (sending) return
        val text = draft.trim()
        if (text.isEmpty()) return
        if (text.codePointCount(0, text.length) > ChatScripts.MAX_LENGTH) {
            appVm.showToast(strings.chatTooLong)
            return
        }
        sending = true
        scope.launch {
            when (val r = chatController.sendMessage(accountId, text)) {
                is ChatSendResult.Sent -> {
                    // ChatController already ran refreshAll(true) (activity + token balance).
                    draft = ""
                }
                is ChatSendResult.Failed -> {
                    val msg = when (r.reason) {
                        ChatError.TOO_LONG -> strings.chatTooLong
                        ChatError.SESSION_UNAVAILABLE, ChatError.UNSUPPORTED -> strings.chatUnavailable
                        ChatError.EMPTY -> null
                        else -> strings.chatSendFailed
                    }
                    if (msg != null) appVm.showToast(msg)
                }
            }
            sending = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .imePadding()
            .navigationBarsPadding(),
    ) {
        // ------------------------------------------------------------ header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackCircleButton(
                onClick = {
                    if (sessionOpen && attached) sessionOpen = false else onBack()
                },
                contentDescription = strings.back,
                enabled = respondingId == null,
            )
            Spacer(Modifier.width(12.dp))
            AccountAvatar(
                name = account.name,
                avatarKey = account.avatarKey,
                size = 44.dp,
                ring = when {
                    permissions.isNotEmpty() -> AvatarRing.PERMISSION
                    session != SessionState.ACTIVE -> AvatarRing.EXPIRED
                    else -> AvatarRing.NONE
                },
                pinned = false,
                unread = 0,
                alertBadge = permissions.isNotEmpty(),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                // Name and live token chip share the first line; the status line keeps the full
                // column width so "Sesi aktif · muse.ai" is not squeezed by a billion-scale chip.
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = account.name,
                        color = p.ink,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (account.tokens != null) {
                        Spacer(Modifier.width(8.dp))
                        TokenChip(account.tokens, strings.lang)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val dotColor = when (session) {
                        SessionState.ACTIVE -> p.green
                        SessionState.NEEDS_LOGIN -> p.red
                        SessionState.PENDING_LOGIN -> p.amber
                    }
                    Box(Modifier.size(7.dp).clip(CircleShape).background(dotColor))
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = when (session) {
                            SessionState.ACTIVE -> strings.chatStatusActive
                            SessionState.NEEDS_LOGIN -> strings.chatStatusNeedsLogin
                            SessionState.PENDING_LOGIN -> strings.chatStatusPending
                        },
                        color = p.sub,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Box {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable { menuOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = strings.moreOptions, tint = p.ink, modifier = Modifier.size(22.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = p.card) {
                    DropdownMenuItem(
                        text = { Text(strings.openChatInMuse, color = p.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                        onClick = {
                            menuOpen = false
                            sessionOpen = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(strings.sessionReload, color = p.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                        onClick = {
                            menuOpen = false
                            controller?.let {
                                pageFinished = false
                                it.reload()
                            }
                        },
                    )
                    if (session != SessionState.ACTIVE) {
                        DropdownMenuItem(
                            text = { Text(strings.signInAgain, color = p.blueDeep, fontSize = 14.sp, fontWeight = FontWeight.Bold) },
                            onClick = {
                                menuOpen = false
                                onOpenLogin(accountId)
                            },
                        )
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp).height(1.dp).background(p.line))

        // ------------------------------------------------------------ inline session panel
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(p.soft2)
                .clickable {
                    sessionOpen = !sessionOpen
                }
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(if (attached) p.green else p.faint))
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (sessionOpen) strings.hideSession else strings.openSession,
                color = p.ink,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            if (stale) {
                Text(strings.activityStale, color = p.amberRow, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(6.dp))
            }
            Icon(
                if (sessionOpen) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = p.ink2,
                modifier = Modifier.size(20.dp),
            )
        }

        if (sessionOpen && activeController != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(300.dp)
                    .padding(horizontal = 16.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White)
                    .border(1.dp, p.line, RoundedCornerShape(20.dp)),
            ) {
                WebViewSessionHost(
                    controller = activeController,
                    retryUrl = SessionRequest.MUSE_HOME_URL,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            Spacer(Modifier.height(8.dp))
        }

        // ------------------------------------------------------------ chat feed
        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (session != SessionState.ACTIVE) {
                item(key = "session-banner") {
                    SessionBanner(
                        session = session,
                        strings = strings,
                        onAction = { onOpenLogin(accountId) },
                    )
                }
            }
            if (stale) {
                item(key = "stale-banner") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(p.amberSoft)
                            .clickable {
                                reloadRequested = true
                                if (!sessionOpen) sessionOpen = true
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = p.amberInk, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = strings.activityStale,
                            color = p.amberInk,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Rounded.Refresh, contentDescription = null, tint = p.amberInk, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(strings.reload, color = p.amberInk, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            val previewText = account.previewText?.takeIf { it.isNotBlank() }
            if (previewText != null && session == SessionState.ACTIVE) {
                item(key = "preview") {
                    Column {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            val timeLabel = RelativeTimeFormatter.format(account.previewAt, now, strings.lang)
                            Text(
                                text = timeLabel,
                                color = p.sub,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(p.soft)
                                    .padding(horizontal = 12.dp, vertical = 5.dp),
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        MuseBubble(text = previewText)
                    }
                }
            }
            items(permissions, key = { it.id }) { permission ->
                PermissionCard(
                    permission = permission,
                    now = now,
                    responding = respondingId == permission.id,
                    busy = respondingId != null,
                    onAllow = { respond(permission.id, PermissionDecision.ALLOW) },
                    onDeny = { respond(permission.id, PermissionDecision.DENY) },
                )
            }
            val res = lastResolution
            if (res != null) {
                item(key = "resolution-${res.permission.id}") {
                    ResolutionBubble(resolution = res)
                }
            }
            if (permissions.isEmpty() && lastResolution == null && (previewText == null || session != SessionState.ACTIVE)) {
                item(key = "empty") {
                    Box(
                        Modifier.fillMaxWidth().padding(vertical = 36.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            strings.chatEmpty,
                            color = p.sub,
                            fontSize = 13.5.sp,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        )
                    }
                }
            }
        }

        // ------------------------------------------------------------ composer
        val canSend = session == SessionState.ACTIVE && draft.isNotBlank() && !sending
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 10.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(if (session == SessionState.ACTIVE) p.card else p.soft2)
                .border(1.dp, p.line, RoundedCornerShape(999.dp))
                .padding(start = 20.dp, end = 8.dp, top = 7.dp, bottom = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f)) {
                if (draft.isEmpty()) {
                    Text(
                        strings.composerPlaceholder,
                        color = p.faint,
                        fontSize = 14.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = draft,
                    onValueChange = { if (session == SessionState.ACTIVE) draft = it.take(ChatScripts.MAX_LENGTH + 50) },
                    enabled = session == SessionState.ACTIVE,
                    singleLine = true,
                    textStyle = TextStyle(color = p.ink, fontSize = 14.5.sp, fontWeight = FontWeight.Medium),
                    cursorBrush = SolidColor(p.ink),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(if (canSend) p.ink else p.soft)
                    .clickable(enabled = canSend) { send() },
                contentAlignment = Alignment.Center,
            ) {
                if (sending) {
                    CircularProgressIndicator(color = p.sub, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
                } else {
                    Icon(
                        Icons.AutoMirrored.Rounded.Send,
                        contentDescription = strings.send,
                        tint = if (canSend) p.bg else p.faint,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionBanner(session: SessionState, strings: id.musemulti.app.ui.MuseStrings, onAction: () -> Unit) {
    val p = LocalMusePalette.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(p.redSoft)
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Warning, contentDescription = null, tint = p.redDeep, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(
                text = if (session == SessionState.PENDING_LOGIN) strings.chatStatusPending else strings.sessionExpired,
                color = p.redDeep,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f),
            )
        }
        Spacer(Modifier.height(10.dp))
        PillButton(
            text = if (session == SessionState.PENDING_LOGIN) strings.loginTitle else strings.signInAgain,
            onClick = onAction,
            height = 46.dp,
            fontSize = 14,
        )
    }
}

@Composable
private fun MuseLabel(now: Long, time: Long?, modifier: Modifier = Modifier) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier.size(22.dp).clip(CircleShape).background(p.blue),
            contentAlignment = Alignment.Center,
        ) {
            Text("M", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(6.dp))
        Text("Muse", color = p.ink, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.width(6.dp))
        val timeText = RelativeTimeFormatter.format(time, now, strings.lang)
        if (timeText.isNotBlank()) {
            Text(timeText, color = p.sub, fontSize = 11.5.sp)
        }
    }
}

@Composable
private fun MuseBubble(text: String) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val now = LocalAppContainer.current.clock.now()
    Column(Modifier.fillMaxWidth()) {
        MuseLabel(now = now, time = null)
        Spacer(Modifier.height(6.dp))
        Box(
            modifier = Modifier
                .fillMaxWidth(0.78f)
                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp))
                .background(p.card)
                .border(1.dp, p.line, RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text(text, color = p.ink, fontSize = 14.5.sp, lineHeight = 20.sp)
        }
    }
}

@Composable
private fun PermissionCard(
    permission: PendingPermissionEntity,
    now: Long,
    responding: Boolean,
    busy: Boolean,
    onAllow: () -> Unit,
    onDeny: () -> Unit,
) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val timeText = RelativeTimeFormatter.format(permission.requestedAt, now, strings.lang)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(p.card)
            .border(1.dp, p.line, RoundedCornerShape(26.dp))
            .padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(40.dp).clip(CircleShape).background(p.amberSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PanTool, contentDescription = null, tint = p.amberInk, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(strings.permissionTitle, color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Text(strings.permissionSub, color = p.sub, fontSize = 12.sp)
            }
            if (timeText.isNotBlank()) Text(timeText, color = p.sub, fontSize = 11.5.sp)
        }
        Spacer(Modifier.height(14.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(p.soft2)
                .padding(horizontal = 14.dp, vertical = 4.dp),
        ) {
            PermissionField(strings.fieldAction, permission.action, bold = true)
            val extra = listOfNotNull(
                permission.recipient?.let { strings.fieldRecipient to it },
                permission.subject?.let { strings.fieldSubject to it },
                permission.bodyPreview?.let { strings.fieldBody to it },
            )
            extra.forEach { (label, value) ->
                Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                PermissionField(label, value, bold = false)
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = p.faint, modifier = Modifier.size(14.dp))
            Spacer(Modifier.width(6.dp))
            Text(strings.privacyNote, color = p.sub, fontSize = 12.sp)
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
            OutlinePillButton(
                text = strings.deny,
                onClick = onDeny,
                modifier = Modifier.weight(1f),
                enabled = !busy,
                height = 50.dp,
            )
            PillButton(
                text = if (responding) strings.responding else strings.allow,
                onClick = onAllow,
                modifier = Modifier.weight(1f),
                enabled = !busy,
                loading = responding,
                height = 50.dp,
            )
        }
    }
}

@Composable
private fun PermissionField(label: String, value: String, bold: Boolean) {
    val p = LocalMusePalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            label,
            color = p.faint,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.width(74.dp),
        )
        Text(
            value,
            color = if (bold) p.ink else p.ink2,
            fontSize = 13.5.sp,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            lineHeight = 18.sp,
            maxLines = 3,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ResolutionBubble(resolution: Resolution) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val now = LocalAppContainer.current.clock.now()
    val granted = resolution.decision == PermissionDecision.ALLOW
    val perm = resolution.permission
    Column(Modifier.fillMaxWidth()) {
        MuseLabel(now = now, time = perm.requestedAt)
        Spacer(Modifier.height(6.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth(0.86f)
                .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp))
                .background(p.card)
                .border(1.dp, p.line, RoundedCornerShape(topStart = 6.dp, topEnd = 22.dp, bottomEnd = 22.dp, bottomStart = 22.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(8.dp).clip(CircleShape).background(if (granted) p.green else p.red),
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (granted) strings.grantedTitle else strings.deniedTitle,
                    color = p.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (granted) strings.grantedSub(resolution.detail ?: perm.action) else strings.deniedSub(resolution.detail ?: perm.action),
                color = p.ink2,
                fontSize = 13.5.sp,
                lineHeight = 19.sp,
            )
        }
    }
}
