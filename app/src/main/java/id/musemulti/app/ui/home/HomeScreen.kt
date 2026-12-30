package id.musemulti.app.ui.home

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import id.musemulti.app.core.AccountValidator
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.Lang
import id.musemulti.app.core.NameValidation
import id.musemulti.app.core.ValidationCode
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.domain.AccountRow
import id.musemulti.app.domain.GroupSummary
import id.musemulti.app.domain.HomeItem
import id.musemulti.app.domain.HomeModel
import id.musemulti.app.domain.PreviewKind
import id.musemulti.app.domain.Projections
import id.musemulti.app.domain.SessionState
import id.musemulti.app.domain.session
import id.musemulti.app.ui.LocalAppContainer
import id.musemulti.app.ui.components.AccountAvatar
import id.musemulti.app.ui.components.AvatarRing
import id.musemulti.app.ui.components.ConfirmDialog
import id.musemulti.app.ui.components.CountPill
import id.musemulti.app.ui.components.EmptyState
import id.musemulti.app.ui.components.GroupAvatar
import id.musemulti.app.ui.components.LoadingBox
import id.musemulti.app.ui.components.MuseSheet
import id.musemulti.app.ui.components.MuseTextField
import id.musemulti.app.ui.components.OutlinePillButton
import id.musemulti.app.ui.components.PillButton
import id.musemulti.app.ui.components.SheetOption
import id.musemulti.app.ui.components.Tag
import id.musemulti.app.ui.components.TokenChip
import kotlinx.coroutines.launch
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings

data class HomeCallbacks(
    val onOpenAccount: (AccountEntity) -> Unit,
    val onOpenGroup: (GroupSummary) -> Unit,
    val onAdd: () -> Unit,
    val onSearch: () -> Unit,
    val onCreateGroup: () -> Unit,
    val onMark: () -> Unit,
    val onToast: (String) -> Unit = {},
)

@Composable
fun HomeScreen(callbacks: HomeCallbacks) {
    val container = LocalAppContainer.current
    val vm: HomeViewModel = viewModel(factory = HomeViewModel.Factory(container))
    val model by vm.model.collectAsStateWithLifecycle()
    val strings = LocalStrings.current
    val p = LocalMusePalette.current
    val lang = strings.lang
    val scope = rememberCoroutineScope()
    var menuOpen by remember { mutableStateOf(false) }

    // Long-press account menu (Home only).
    var accountMenu by remember { mutableStateOf<AccountEntity?>(null) }
    var renameTarget by remember { mutableStateOf<AccountEntity?>(null) }
    var renameTaken by remember { mutableStateOf<Set<String>>(emptySet()) }
    var renameError by remember { mutableStateOf<String?>(null) }
    var deleteTarget by remember { mutableStateOf<AccountEntity?>(null) }
    var actionBusy by remember { mutableStateOf(false) }

    fun takenNamesFor(acc: AccountEntity): Set<String> {
        val out = mutableSetOf<String>()
        model?.allItems?.forEach { item ->
            when (item) {
                is HomeItem.Account -> if (item.account.id != acc.id) out += AccountValidator.nameKey(item.account.name)
                is HomeItem.Group -> out += AccountValidator.nameKey(item.summary.name)
            }
        }
        return out
    }

    fun togglePin(acc: AccountEntity) {
        accountMenu = null
        scope.launch {
            val res = container.togglePin.invoke(listOf(acc.id))
            if (res is AppResult.Failure) callbacks.onToast(strings.errPinFailed)
        }
    }

    fun startRename(acc: AccountEntity) {
        accountMenu = null
        renameError = null
        renameTaken = takenNamesFor(acc)
        renameTarget = acc
    }

    fun submitRename(acc: AccountEntity, normalized: String) {
        if (actionBusy) return
        actionBusy = true
        renameError = null
        scope.launch {
            val res = container.updateAccount.invoke(acc.id, name = normalized)
            actionBusy = false
            when (res) {
                is AppResult.Success -> {
                    renameTarget = null
                    runCatching { container.notifier.updateTitleIfActive(acc.id, res.value.name, lang) }
                }
                is AppResult.Failure -> renameError = when (val e = res.error) {
                    is AppError.Validation -> when (e.code) {
                        ValidationCode.EMPTY -> strings.errNameEmpty
                        ValidationCode.TOO_LONG -> strings.errNameTooLong
                        ValidationCode.TAKEN -> strings.errNameTaken
                        else -> strings.errNameInvalid
                    }
                    is AppError.Conflict -> strings.errNameTaken
                    else -> strings.renameFailed
                }
            }
        }
    }

    fun confirmDelete(acc: AccountEntity) {
        if (actionBusy) return
        actionBusy = true
        scope.launch {
            val res = container.deleteAccounts.invoke(listOf(acc.id))
            actionBusy = false
            deleteTarget = null
            if (res is AppResult.Success) {
                runCatching { container.notifier.cancelMessage(acc.id) }
            } else {
                callbacks.onToast(strings.errDeleteFailed)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(p.bg).statusBarsPadding()) {
        when (val m = model) {
            null -> LoadingBox()
            else -> {
                Column(Modifier.fillMaxSize()) {
                    HomeHeader(title = strings.homeTitle, onSearch = callbacks.onSearch)
                    if (m.allItems.isEmpty()) {
                        EmptyState(
                            icon = Icons.Rounded.Groups,
                            title = strings.homeEmptyTitle,
                            body = strings.homeEmptyBody,
                            modifier = Modifier.padding(top = 40.dp),
                            action = {
                                PillButton(
                                    text = strings.homeEmptyCta,
                                    onClick = callbacks.onAdd,
                                    leadingIcon = Icons.Rounded.Add,
                                )
                            },
                        )
                    } else {
                        HomeList(
                            m = m,
                            lang = lang,
                            callbacks = callbacks,
                            onMenu = { menuOpen = true },
                            onAccountLongPress = { accountMenu = it },
                        )
                    }
                }
            }
        }
        if (menuOpen) {
            MuseSheet(onDismiss = { menuOpen = false }) {
                Text(
                    text = strings.section,
                    color = p.sub,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp,
                    modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
                )
                SheetOption(
                    title = strings.groupTitle,
                    subtitle = strings.groupSub,
                    onClick = {
                        menuOpen = false
                        callbacks.onCreateGroup()
                    },
                )
                Spacer(Modifier.height(8.dp))
                SheetOption(
                    title = strings.markTitle,
                    subtitle = strings.markSub,
                    onClick = {
                        menuOpen = false
                        callbacks.onMark()
                    },
                )
                Spacer(Modifier.height(14.dp))
                OutlinePillButton(
                    text = strings.cancel,
                    onClick = { menuOpen = false },
                    modifier = Modifier.fillMaxWidth(),
                    height = 52.dp,
                )
            }
        }
    }

    // Long-press account action sheet: pin/unpin, rename, delete.
    accountMenu?.let { acc ->
        MuseSheet(onDismiss = { accountMenu = null }) {
            Text(
                text = strings.menuAccountSection.uppercase(),
                color = p.sub,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.6.sp,
                modifier = Modifier.padding(start = 4.dp, bottom = 4.dp),
            )
            Text(
                text = acc.name,
                color = p.ink,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 4.dp, bottom = 10.dp),
            )
            val pinned = acc.pinIndex != null
            SheetOption(
                title = if (pinned) strings.menuUnpin else strings.menuPin,
                subtitle = if (pinned) strings.menuUnpinSub else strings.menuPinSub,
                onClick = { togglePin(acc) },
            )
            Spacer(Modifier.height(8.dp))
            SheetOption(
                title = strings.menuRename,
                subtitle = strings.menuRenameSub,
                onClick = { startRename(acc) },
            )
            Spacer(Modifier.height(8.dp))
            SheetOption(
                title = strings.menuDelete,
                subtitle = strings.menuDeleteSub,
                destructive = true,
                onClick = {
                    accountMenu = null
                    deleteTarget = acc
                },
            )
            Spacer(Modifier.height(14.dp))
            OutlinePillButton(
                text = strings.cancel,
                onClick = { accountMenu = null },
                modifier = Modifier.fillMaxWidth(),
                height = 52.dp,
            )
        }
    }

    renameTarget?.let { acc ->
        RenameAccountDialog(
            account = acc,
            taken = renameTaken,
            error = renameError,
            busy = actionBusy,
            onClearError = { renameError = null },
            onDismiss = { if (!actionBusy) renameTarget = null },
            onSubmit = { normalized -> submitRename(acc, normalized) },
        )
    }

    deleteTarget?.let { acc ->
        ConfirmDialog(
            icon = Icons.Rounded.Delete,
            title = strings.deleteAccountsTitle(1, acc.name),
            body = strings.deleteAccountsBody,
            confirmText = strings.deleteAccountsConfirm(1),
            cancelText = strings.cancel,
            destructive = true,
            pending = actionBusy,
            onCancel = { if (!actionBusy) deleteTarget = null },
            onConfirm = { confirmDelete(acc) },
        )
    }
}

@Composable
private fun HomeHeader(title: String, onSearch: () -> Unit) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 24.dp, end = 14.dp, top = 10.dp, bottom = 4.dp)
            .heightIn(min = 52.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            color = p.ink,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
            modifier = Modifier.weight(1f),
        )
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(CircleShape)
                .clickable(onClick = onSearch),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Search, contentDescription = strings.searchTitle, tint = p.ink, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun HomeList(
    m: HomeModel,
    lang: Lang,
    callbacks: HomeCallbacks,
    onMenu: () -> Unit,
    onAccountLongPress: (AccountEntity) -> Unit,
) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val container = LocalAppContainer.current
    val now = container.clock.now()
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 120.dp),
    ) {
        if (m.showCircles) {
            item(key = "circles") {
                CirclesRow(items = m.allItems, lang = lang, callbacks = callbacks, onAccountLongPress = onAccountLongPress)
                Spacer(Modifier.height(10.dp))
            }
        }
        item(key = "section") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 24.dp, end = 14.dp, top = 10.dp, bottom = 4.dp)
                    .heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = strings.section,
                    color = p.ink,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.2).sp,
                )
                if (m.unreadTotal > 0) {
                    Spacer(Modifier.width(10.dp))
                    CountPill(strings.newCount(m.unreadTotal))
                }
                Spacer(Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onMenu),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.MoreHoriz, contentDescription = strings.markTitle, tint = p.ink, modifier = Modifier.size(24.dp))
                }
            }
        }
        itemsIndexed(
            items = m.items,
            key = { _, item ->
                when (item) {
                    is HomeItem.Account -> "a:${item.account.id}"
                    is HomeItem.Group -> "g:${item.summary.id}"
                }
            },
        ) { index, item ->
            when (item) {
                is HomeItem.Account -> AccountListRow(
                    account = item.account,
                    pinned = item.pinned,
                    permission = item.permission,
                    lang = lang,
                    now = now,
                    onClick = { callbacks.onOpenAccount(item.account) },
                    onLongClick = { onAccountLongPress(item.account) },
                )
                is HomeItem.Group -> GroupListRow(
                    summary = item.summary,
                    lang = lang,
                    onClick = { callbacks.onOpenGroup(item.summary) },
                )
            }
            if (index < m.items.lastIndex) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 86.dp, end = 24.dp)
                        .height(1.dp)
                        .background(p.line2),
                )
            }
        }
    }
}

@Composable
private fun CirclesRow(
    items: List<HomeItem>,
    lang: Lang,
    callbacks: HomeCallbacks,
    onAccountLongPress: (AccountEntity) -> Unit,
) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    LazyRow(
        contentPadding = PaddingValues(horizontal = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "add") {
            Column(
                modifier = Modifier.width(68.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(CircleShape)
                        .background(p.soft2)
                        .border(1.5.dp, p.dash, CircleShape)
                        .clickable(onClick = callbacks.onAdd),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = strings.add, tint = p.ink, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.height(6.dp))
                Text(strings.add, color = p.ink2, fontSize = 11.5.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            }
        }
        items(
            items = items,
            key = { item ->
                when (item) {
                    is HomeItem.Account -> "ca:${item.account.id}"
                    is HomeItem.Group -> "cg:${item.summary.id}"
                }
            },
        ) { item ->
            when (item) {
                is HomeItem.Account -> {
                    val a = item.account
                    val session = a.session()
                    val hasPermission = item.permission != null
                    CircleItem(
                        name = a.name,
                        sub = if (hasPermission) strings.permission else null,
                        badgeCount = if (session == SessionState.ACTIVE) a.unreadCount else 0,
                        alert = hasPermission,
                        ring = when {
                            hasPermission -> AvatarRing.PERMISSION
                            session != SessionState.ACTIVE -> AvatarRing.EXPIRED
                            else -> AvatarRing.NONE
                        },
                        onClick = { callbacks.onOpenAccount(a) },
                        onLongClick = { onAccountLongPress(a) },
                    ) {
                        AccountAvatar(
                            name = a.name,
                            avatarKey = a.avatarKey,
                            size = 64.dp,
                            ring = when {
                                hasPermission -> AvatarRing.PERMISSION
                                session != SessionState.ACTIVE -> AvatarRing.EXPIRED
                                else -> AvatarRing.NONE
                            },
                            pinned = item.pinned,
                            unread = if (session == SessionState.ACTIVE) a.unreadCount else 0,
                            alertBadge = hasPermission,
                        )
                    }
                }
                is HomeItem.Group -> {
                    val g = item.summary
                    CircleItem(
                        name = g.name,
                        sub = if (g.hasPendingPermission) strings.permission else null,
                        badgeCount = g.unreadTotal,
                        alert = g.hasPendingPermission,
                        ring = if (g.hasPendingPermission) AvatarRing.PERMISSION else AvatarRing.NONE,
                        onClick = { callbacks.onOpenGroup(g) },
                    ) {
                        GroupAvatar(
                            members = g.members,
                            size = 64.dp,
                            ring = if (g.hasPendingPermission) AvatarRing.PERMISSION else AvatarRing.NONE,
                            unread = g.unreadTotal,
                            alertBadge = g.hasPendingPermission,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun CircleItem(
    name: String,
    sub: String?,
    badgeCount: Int,
    alert: Boolean,
    ring: AvatarRing,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    avatar: @Composable () -> Unit,
) {
    val p = LocalMusePalette.current
    val clickModifier = if (onLongClick != null) {
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    } else {
        Modifier.clickable(onClick = onClick)
    }
    Column(
        modifier = Modifier
            .width(70.dp)
            .clip(RoundedCornerShape(16.dp))
            .then(clickModifier)
            .padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        avatar()
        Spacer(Modifier.height(6.dp))
        Text(
            text = name,
            color = p.ink,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
        if (sub != null) {
            Text(
                text = sub,
                color = if (alert) p.amberRow else p.sub,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AccountListRow(
    account: AccountEntity,
    pinned: Boolean,
    permission: id.musemulti.app.data.db.PendingPermissionEntity?,
    lang: Lang,
    now: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val hasPermission = permission != null
    val row = Projections.accountRow(account, permission, lang, now)
    val session = account.session()
    val ring = when {
        hasPermission -> AvatarRing.PERMISSION
        session != SessionState.ACTIVE -> AvatarRing.EXPIRED
        else -> AvatarRing.NONE
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        AccountAvatar(
            name = account.name,
            avatarKey = account.avatarKey,
            size = 46.dp,
            ring = ring,
            pinned = pinned,
            unread = row.unread,
            alertBadge = hasPermission,
            modifier = Modifier.padding(top = 1.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = account.name,
                        color = p.ink,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (account.tokens != null) {
                        Spacer(Modifier.width(6.dp))
                        TokenChip(account.tokens, lang)
                    }
                    if (pinned) {
                        Spacer(Modifier.width(6.dp))
                        Tag(strings.pinned, icon = Icons.Rounded.PushPin)
                    }
                    if (account.isNew) {
                        Spacer(Modifier.width(6.dp))
                        Tag(strings.isNew, bg = p.blueSoft, fg = p.blueDeep)
                    }
                }
                if (row.timeText.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = row.timeText,
                        color = p.sub,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.End,
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (row.kind == PreviewKind.PERMISSION && hasPermission) {
                    AlertDot()
                    Spacer(Modifier.width(5.dp))
                }
                Text(
                    text = row.text,
                    color = when {
                        row.kind == PreviewKind.PERMISSION && hasPermission -> p.amberRow
                        row.expired -> p.redRow
                        else -> p.sub
                    },
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (row.unread > 0) {
                    Spacer(Modifier.width(8.dp))
                    UnreadBadge(row.unread)
                }
            }
        }
    }
}

@Composable
private fun GroupListRow(summary: GroupSummary, lang: Lang, onClick: () -> Unit) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        GroupAvatar(
            members = summary.members,
            size = 46.dp,
            ring = if (summary.hasPendingPermission) AvatarRing.PERMISSION else AvatarRing.NONE,
            unread = summary.unreadTotal,
            alertBadge = summary.hasPendingPermission,
            modifier = Modifier.padding(top = 1.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = summary.name,
                        color = p.ink,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    Spacer(Modifier.width(8.dp))
                    Tag(strings.nAccounts(summary.memberCount), icon = Icons.Rounded.Groups)
                }
                if (summary.timeText.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = summary.timeText,
                        color = p.sub,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        softWrap = false,
                        textAlign = TextAlign.End,
                    )
                }
            }
            Spacer(Modifier.height(3.dp))
            if (summary.previewKind == PreviewKind.PERMISSION) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AlertDot()
                    Spacer(Modifier.width(5.dp))
                    Text(
                        text = summary.previewText,
                        color = p.amberRow,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                }
            } else {
                Text(
                    text = summary.previewText,
                    color = p.sub,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (summary.totalTokens != null || summary.unreadTotal > 0) {
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TokenChip(summary.totalTokens, lang)
                    Spacer(Modifier.weight(1f))
                    if (summary.unreadTotal > 0) UnreadBadge(summary.unreadTotal)
                }
            }
        }
    }
}

@Composable
fun AlertDot(modifier: Modifier = Modifier) {
    val p = LocalMusePalette.current
    Box(
        modifier = modifier
            .size(15.dp)
            .background(p.amber, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text("!", color = Color.White, fontWeight = FontWeight.Black, fontSize = 10.sp, lineHeight = 10.sp)
    }
}

@Composable
fun UnreadBadge(count: Int, modifier: Modifier = Modifier) {
    val p = LocalMusePalette.current
    Box(
        modifier = modifier
            .heightIn(min = 22.dp)
            .widthIn(min = 22.dp)
            .clip(CircleShape)
            .background(p.blue)
            .padding(horizontal = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (count > 99) "99+" else count.toString(),
            color = Color.White,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun RenameAccountDialog(
    account: AccountEntity,
    taken: Set<String>,
    error: String?,
    busy: Boolean,
    onClearError: () -> Unit,
    onDismiss: () -> Unit,
    onSubmit: (String) -> Unit,
) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    var value by remember(account.id) { mutableStateOf(account.name) }
    var localError by remember(account.id) { mutableStateOf<String?>(null) }
    val shownError = localError ?: error

    fun submit() {
        if (busy) return
        when (val v = AccountValidator.validateName(value, taken)) {
            is NameValidation.Invalid -> {
                localError = when (v.code) {
                    ValidationCode.EMPTY -> strings.errNameEmpty
                    ValidationCode.TOO_LONG -> strings.errNameTooLong
                    ValidationCode.TAKEN -> strings.errNameTaken
                    else -> strings.errNameInvalid
                }
            }
            is NameValidation.Valid -> {
                if (v.value == account.name) {
                    onDismiss()
                    return
                }
                localError = null
                onSubmit(v.value)
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .systemBarsPadding()
                .imePadding()
                .padding(26.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp))
                    .background(p.card)
                    .padding(24.dp),
            ) {
                Text(
                    text = strings.renameTitle,
                    color = p.ink,
                    fontWeight = FontWeight.Bold,
                    fontSize = 20.sp,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = strings.renameSub,
                    color = p.sub,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
                Spacer(Modifier.height(16.dp))
                MuseTextField(
                    value = value,
                    onValueChange = {
                        value = it
                        localError = null
                        onClearError()
                    },
                    placeholder = strings.renamePlaceholder,
                    isError = shownError != null,
                    enabled = !busy,
                    imeAction = ImeAction.Done,
                    imeDone = { submit() },
                )
                if (shownError != null) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = shownError,
                        color = p.red,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(start = 4.dp),
                    )
                }
                Spacer(Modifier.height(20.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    OutlinePillButton(
                        text = strings.cancel,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        enabled = !busy,
                        height = 52.dp,
                    )
                    PillButton(
                        text = strings.save,
                        onClick = { submit() },
                        modifier = Modifier.weight(1f),
                        height = 52.dp,
                        enabled = !busy,
                        loading = busy,
                        fontSize = 14,
                    )
                }
            }
        }
    }
}
