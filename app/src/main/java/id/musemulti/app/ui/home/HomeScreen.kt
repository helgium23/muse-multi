package id.musemulti.app.ui.home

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import id.musemulti.app.core.Lang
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
import id.musemulti.app.ui.components.CountPill
import id.musemulti.app.ui.components.EmptyState
import id.musemulti.app.ui.components.GroupAvatar
import id.musemulti.app.ui.components.LoadingBox
import id.musemulti.app.ui.components.SheetOption
import id.musemulti.app.ui.components.Tag
import id.musemulti.app.ui.components.TokenChip
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings

data class HomeCallbacks(
    val onOpenAccount: (AccountEntity) -> Unit,
    val onOpenGroup: (GroupSummary) -> Unit,
    val onAdd: () -> Unit,
    val onSearch: () -> Unit,
    val onCreateGroup: () -> Unit,
    val onMark: () -> Unit,
)

@Composable
fun HomeScreen(callbacks: HomeCallbacks) {
    val container = LocalAppContainer.current
    val vm: HomeViewModel = viewModel(factory = HomeViewModel.Factory(container))
    val model by vm.model.collectAsStateWithLifecycle()
    val strings = LocalStrings.current
    val p = LocalMusePalette.current
    val lang = strings.lang
    var menuOpen by remember { mutableStateOf(false) }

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
                                id.musemulti.app.ui.components.PillButton(
                                    text = strings.homeEmptyCta,
                                    onClick = callbacks.onAdd,
                                    leadingIcon = Icons.Rounded.Add,
                                )
                            },
                        )
                    } else {
                        HomeList(m = m, lang = lang, callbacks = callbacks, onMenu = { menuOpen = true })
                    }
                }
            }
        }
        if (menuOpen) {
            id.musemulti.app.ui.components.MuseSheet(onDismiss = { menuOpen = false }) {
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
                id.musemulti.app.ui.components.OutlinePillButton(
                    text = strings.cancel,
                    onClick = { menuOpen = false },
                    modifier = Modifier.fillMaxWidth(),
                    height = 52.dp,
                )
            }
        }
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
private fun HomeList(m: HomeModel, lang: Lang, callbacks: HomeCallbacks, onMenu: () -> Unit) {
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
                CirclesRow(items = m.allItems, lang = lang, callbacks = callbacks)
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
        items(
            items = m.items,
            key = { item ->
                when (item) {
                    is HomeItem.Account -> "a:${item.account.id}"
                    is HomeItem.Group -> "g:${item.summary.id}"
                }
            },
        ) { item ->
            when (item) {
                is HomeItem.Account -> AccountListRow(
                    account = item.account,
                    pinned = item.pinned,
                    permission = item.permission,
                    lang = lang,
                    now = now,
                    onClick = { callbacks.onOpenAccount(item.account) },
                )
                is HomeItem.Group -> GroupListRow(
                    summary = item.summary,
                    lang = lang,
                    onClick = { callbacks.onOpenGroup(item.summary) },
                )
            }
        }
    }
}

@Composable
private fun CirclesRow(items: List<HomeItem>, lang: Lang, callbacks: HomeCallbacks) {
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

@Composable
private fun CircleItem(
    name: String,
    sub: String?,
    badgeCount: Int,
    alert: Boolean,
    ring: AvatarRing,
    onClick: () -> Unit,
    avatar: @Composable () -> Unit,
) {
    val p = LocalMusePalette.current
    Column(
        modifier = Modifier
            .width(70.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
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

@Composable
private fun AccountListRow(
    account: AccountEntity,
    pinned: Boolean,
    permission: id.musemulti.app.data.db.PendingPermissionEntity?,
    lang: Lang,
    now: Long,
    onClick: () -> Unit,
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
            .heightIn(min = 80.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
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
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = account.name,
                    color = p.ink,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (pinned) {
                    Spacer(Modifier.width(8.dp))
                    Tag(strings.pinned, icon = Icons.Rounded.PushPin)
                }
                if (account.isNew) {
                    Spacer(Modifier.width(6.dp))
                    Tag(strings.isNew, bg = p.blueSoft, fg = p.blueDeep)
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(row.timeText, color = p.sub, fontSize = 11.5.sp, maxLines = 1)
            }
            Spacer(Modifier.height(3.dp))
            when {
                row.kind == PreviewKind.PERMISSION && hasPermission -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AlertDot()
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = row.text,
                            color = p.amberRow,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                    }
                }
                row.expired -> {
                    Text(
                        text = row.text,
                        color = p.redRow,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                else -> {
                    Text(
                        text = row.text,
                        color = p.sub,
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (account.tokens != null || row.unread > 0) {
                Spacer(Modifier.height(5.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TokenChip(account.tokens, lang)
                    Spacer(Modifier.weight(1f))
                    if (row.unread > 0) UnreadBadge(row.unread)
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
            .heightIn(min = 80.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        GroupAvatar(
            members = summary.members,
            size = 46.dp,
            ring = if (summary.hasPendingPermission) AvatarRing.PERMISSION else AvatarRing.NONE,
            unread = summary.unreadTotal,
            alertBadge = summary.hasPendingPermission,
            modifier = Modifier.padding(top = 2.dp),
        )
        Spacer(Modifier.width(16.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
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
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(summary.timeText, color = p.sub, fontSize = 11.5.sp, maxLines = 1)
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
