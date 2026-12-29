package id.musemulti.app.ui.mark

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PushPin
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.musemulti.app.core.ToastTemplates
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.data.db.GroupEntity
import id.musemulti.app.data.db.GroupMemberEntity
import id.musemulti.app.data.db.PendingPermissionEntity
import id.musemulti.app.domain.PinAction
import id.musemulti.app.domain.PreviewKind
import id.musemulti.app.domain.Projections
import id.musemulti.app.domain.SelectionPolicy
import id.musemulti.app.domain.SessionState
import id.musemulti.app.domain.session
import id.musemulti.app.ui.LocalAppContainer
import id.musemulti.app.ui.components.AccountAvatar
import id.musemulti.app.ui.components.AvatarRing
import id.musemulti.app.ui.components.BackCircleButton
import id.musemulti.app.ui.components.ConfirmDialog
import id.musemulti.app.ui.components.CountPill
import id.musemulti.app.ui.components.EmptyState
import id.musemulti.app.ui.components.GroupAvatar
import id.musemulti.app.ui.components.MuseSheet
import id.musemulti.app.ui.components.OutlinePillButton
import id.musemulti.app.ui.components.PillButton
import id.musemulti.app.ui.components.SelectCircle
import id.musemulti.app.ui.components.Tag
import id.musemulti.app.ui.components.TokenChip
import id.musemulti.app.ui.home.AlertDot
import id.musemulti.app.ui.home.UnreadBadge
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings
import kotlinx.coroutines.launch

/**
 * Multi-select mode ("Tandai Akun", design screen 09). Home accounts (not in any group) can be
 * selected; group rows are not selectable. Actions: Delete (confirm → global undo), Pin/Unpin,
 * Move to group (sheet).
 */
@Composable
fun MarkScreen(
    onBack: () -> Unit,
    onExitToHome: () -> Unit,
    onCreateGroup: () -> Unit,
    showToast: (String) -> Unit,
) {
    val container = LocalAppContainer.current
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()

    val accounts by remember { container.db.accountDao().observeAll() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val groups by remember { container.db.groupDao().observeAll() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val members by remember { container.db.groupMemberDao().observeAll() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val permissions by remember { container.db.permissionDao().observeAll() }.collectAsStateWithLifecycle(initialValue = emptyList())

    val homeAccounts = remember(accounts, members) { homeAccountsOf(accounts, members) }
    val permsByAccount = remember(permissions) { permissions.groupBy { it.accountId } }
    val membersByGroup = remember(members) { members.groupBy { it.groupId } }
    val accountsById = remember(accounts) { accounts.associateBy { it.id } }
    val now = container.clock.now()

    var selected by remember { mutableStateOf(setOf<String>()) }
    // Drop ids that disappeared (e.g., removed in another flow).
    val validSelected = remember(selected, homeAccounts) { selected intersect homeAccounts.map { it.id }.toSet() }
    val selection = SelectionPolicy.compute(validSelected, homeAccounts)

    var confirmDelete by remember { mutableStateOf(false) }
    var moveSheet by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var moveError by remember { mutableStateOf<String?>(null) }

    fun exit() {
        if (busy) return
        if (validSelected.isNotEmpty()) selected = emptySet() else onBack()
    }
    BackHandler(enabled = true) { exit() }

    fun doDelete() {
        if (busy || validSelected.isEmpty()) return
        busy = true
        scope.launch {
            val res = container.deleteAccounts.invoke(validSelected)
            busy = false
            confirmDelete = false
            if (res is id.musemulti.app.core.AppResult.Success) {
                selected = emptySet()
                onExitToHome()
            } else {
                showToast(strings.errDeleteFailed)
            }
        }
    }

    fun doPin() {
        if (busy || validSelected.isEmpty()) return
        busy = true
        scope.launch {
            val res = container.togglePin.invoke(validSelected)
            busy = false
            if (res is id.musemulti.app.core.AppResult.Success) {
                selected = emptySet()
                onExitToHome()
            } else {
                showToast(strings.errPinFailed)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(p.bg)) {
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 16.dp, top = 10.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                BackCircleButton(onClick = { exit() }, contentDescription = strings.back, enabled = !busy)
                Spacer(Modifier.width(12.dp))
                Text(
                    text = strings.markHeader,
                    color = p.ink,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (selection.count > 0) {
                    Spacer(Modifier.width(6.dp))
                    CountPill(ToastTemplates.selected(selection.count, strings.lang))
                }
                Spacer(Modifier.width(2.dp))
                Text(
                    text = strings.cancel,
                    color = p.ink,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable(enabled = !busy) { exit() }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                )
            }

            if (homeAccounts.isEmpty()) {
                EmptyState(
                    icon = Icons.Rounded.Groups,
                    title = strings.homeEmptyTitle,
                    body = strings.homeEmptyBody,
                    modifier = Modifier.padding(top = 48.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 6.dp, bottom = 110.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    items(homeAccounts, key = { it.id }) { account ->
                        val isSelected = account.id in validSelected
                        MarkRow(
                            account = account,
                            pinned = account.pinIndex != null,
                            permission = permsByAccount[account.id]?.minByOrNull { it.requestedAt },
                            selected = isSelected,
                            enabled = !busy,
                            now = now,
                            onToggle = {
                                selected = if (isSelected) validSelected - account.id else validSelected + account.id
                            },
                        )
                    }
                }
            }
        }

        // Bottom action bar
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(p.bg)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MarkActionButton(
                text = strings.delete,
                icon = Icons.Rounded.Delete,
                enabled = selection.canDelete && !busy,
                bg = if (selection.canDelete) p.redSoft else p.soft,
                fg = if (selection.canDelete) p.redDeep else p.faint,
                modifier = Modifier.weight(0.95f),
                onClick = { confirmDelete = true },
            )
            MarkActionButton(
                text = if (selection.pinAction == PinAction.UNPIN) strings.unpin else strings.pin,
                icon = Icons.Rounded.PushPin,
                enabled = selection.pinAction != PinAction.NONE && !busy,
                bg = if (selection.pinAction != PinAction.NONE) p.soft else p.soft,
                fg = if (selection.pinAction != PinAction.NONE) p.ink else p.faint,
                modifier = Modifier.weight(1.15f),
                onClick = { doPin() },
            )
            MarkActionButton(
                text = strings.moveToGroup,
                icon = null,
                enabled = selection.canMove && !busy,
                bg = if (selection.canMove) p.navPill else p.soft,
                fg = if (selection.canMove) p.navPillFg else p.faint,
                modifier = Modifier.weight(1.6f),
                onClick = {
                    moveError = null
                    moveSheet = true
                },
            )
        }
    }

    if (confirmDelete) {
        val count = selection.count
        val single = if (count == 1) homeAccounts.firstOrNull { it.id in validSelected } else null
        ConfirmDialog(
            icon = Icons.Rounded.Delete,
            title = strings.deleteAccountsTitle(count, single?.name),
            body = strings.deleteAccountsBody,
            confirmText = strings.deleteAccountsConfirm(count),
            cancelText = strings.cancel,
            destructive = true,
            pending = busy,
            onCancel = { confirmDelete = false },
            onConfirm = { doDelete() },
        )
    }

    if (moveSheet) {
        val groupSummaries = remember(groups, membersByGroup, accountsById) {
            groups.sortedWith(compareBy<GroupEntity> { it.orderIndex }.thenBy { it.id }).map { g ->
                val memberAccounts = (membersByGroup[g.id] ?: emptyList())
                    .sortedBy { it.position }
                    .mapNotNull { accountsById[it.accountId] }
                g to memberAccounts
            }
        }
        MuseSheet(onDismiss = { if (!busy) moveSheet = false }) {
            Text(strings.moveTitle, color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
            Spacer(Modifier.height(4.dp))
            Text(strings.moveHint, color = p.sub, fontSize = 12.5.sp, lineHeight = 17.sp, modifier = Modifier.padding(start = 4.dp))
            Spacer(Modifier.height(14.dp))
            if (groupSummaries.isEmpty()) {
                Text(
                    strings.moveNoGroups,
                    color = p.sub,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 6.dp),
                )
                Spacer(Modifier.height(10.dp))
                PillButton(
                    text = strings.moveCreateGroup,
                    onClick = {
                        moveSheet = false
                        onCreateGroup()
                    },
                    modifier = Modifier.fillMaxWidth(),
                    height = 52.dp,
                )
            } else {
                groupSummaries.forEach { (g, memberAccounts) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp)
                            .clip(RoundedCornerShape(18.dp))
                            .background(p.option)
                            .clickable(enabled = !busy) {
                                if (busy) return@clickable
                                moveError = null
                                busy = true
                                scope.launch {
                                    val res = container.moveAccounts.invoke(validSelected, g.id)
                                    busy = false
                                    if (res is id.musemulti.app.core.AppResult.Success) {
                                        moveSheet = false
                                        selected = emptySet()
                                        onExitToHome()
                                    } else {
                                        moveError = strings.errMoveFailed
                                    }
                                }
                            }
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        GroupAvatar(members = memberAccounts, size = 38.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(g.name, color = p.ink, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(strings.nAccounts(memberAccounts.size), color = p.sub, fontSize = 11.5.sp)
                        }
                    }
                }
                if (moveError != null) {
                    Text(moveError!!, color = p.red, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 4.dp))
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinePillButton(text = strings.cancel, onClick = { moveSheet = false }, modifier = Modifier.fillMaxWidth(), height = 52.dp, enabled = !busy)
        }
    }
}

private fun homeAccountsOf(accounts: List<AccountEntity>, members: List<GroupMemberEntity>): List<AccountEntity> {
    val grouped = members.mapTo(mutableSetOf()) { it.accountId }
    val inHome = accounts.filter { it.id !in grouped }
    val pinned = inHome.filter { it.pinIndex != null }
        .sortedWith(compareBy<AccountEntity> { it.pinIndex ?: Int.MAX_VALUE }.thenBy { it.orderIndex }.thenBy { it.id })
    val others = inHome.filter { it.pinIndex == null }
        .sortedWith(compareBy<AccountEntity> { it.orderIndex }.thenBy { it.id })
    return pinned + others
}

@Composable
private fun MarkRow(
    account: AccountEntity,
    pinned: Boolean,
    permission: PendingPermissionEntity?,
    selected: Boolean,
    enabled: Boolean,
    now: Long,
    onToggle: () -> Unit,
) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val row = Projections.accountRow(account, permission, strings.lang, now)
    val hasPermission = permission != null
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) p.card else p.soft2)
            .then(if (selected) Modifier.border(1.5.dp, p.ink, shape) else Modifier.border(1.dp, p.line, shape))
            .clickable(enabled = enabled, onClick = onToggle)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SelectCircle(selected = selected, size = 22.dp)
        Spacer(Modifier.width(10.dp))
        AccountAvatar(
            name = account.name,
            avatarKey = account.avatarKey,
            size = 42.dp,
            ring = when {
                hasPermission -> AvatarRing.PERMISSION
                account.session() != SessionState.ACTIVE -> AvatarRing.EXPIRED
                else -> AvatarRing.NONE
            },
            pinned = pinned,
            unread = row.unread,
            alertBadge = hasPermission,
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(account.name, color = p.ink, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                if (pinned) {
                    Spacer(Modifier.width(6.dp))
                    Tag(strings.pinned, icon = Icons.Rounded.PushPin)
                }
                if (account.isNew) {
                    Spacer(Modifier.width(6.dp))
                    Tag(strings.isNew, bg = p.blueSoft, fg = p.blueDeep)
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                Text(row.timeText, color = p.sub, fontSize = 11.sp, maxLines = 1)
            }
            Spacer(Modifier.height(2.dp))
            if (hasPermission && row.kind == PreviewKind.PERMISSION) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AlertDot()
                    Spacer(Modifier.width(4.dp))
                    Text(row.text, color = p.amberRow, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(row.text, color = if (row.expired) p.redRow else p.sub, fontSize = 12.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (account.tokens != null || row.unread > 0) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TokenChip(account.tokens, strings.lang)
                    Spacer(Modifier.weight(1f))
                    if (row.unread > 0) UnreadBadge(row.unread)
                }
            }
        }
    }
}

@Composable
private fun MarkActionButton(
    text: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector?,
    enabled: Boolean,
    bg: androidx.compose.ui.graphics.Color,
    fg: androidx.compose.ui.graphics.Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier = modifier
            .height(50.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(4.dp))
        }
        Text(text, color = fg, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
