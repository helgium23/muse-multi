package id.musemulti.app.ui.misc

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import id.musemulti.app.core.Monogram
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.domain.GroupSummary
import id.musemulti.app.domain.HomeItem
import id.musemulti.app.domain.PreviewKind
import id.musemulti.app.domain.Projections
import id.musemulti.app.domain.SessionState
import id.musemulti.app.domain.session
import id.musemulti.app.session.EngineSupport
import id.musemulti.app.ui.LocalAppContainer
import id.musemulti.app.ui.components.AccountAvatar
import id.musemulti.app.ui.components.AvatarRing
import id.musemulti.app.ui.components.BackCircleButton
import id.musemulti.app.ui.components.EmptyState
import id.musemulti.app.ui.components.GroupAvatar
import id.musemulti.app.ui.components.LoadingBox
import id.musemulti.app.ui.components.MuseCard
import id.musemulti.app.ui.components.MuseTextField
import id.musemulti.app.ui.components.PillButton
import id.musemulti.app.ui.components.SectionLabel
import id.musemulti.app.ui.components.TokenChip
import id.musemulti.app.ui.home.AlertDot
import id.musemulti.app.ui.home.HomeViewModel
import id.musemulti.app.ui.home.UnreadBadge
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings
import id.musemulti.app.ui.theme.avatarGradient

// ---------------------------------------------------------------------------
// Search
// ---------------------------------------------------------------------------
@Composable
fun SearchScreen(
    onBack: () -> Unit,
    onOpenAccount: (AccountEntity) -> Unit,
    onOpenGroup: (GroupSummary) -> Unit,
) {
    val container = LocalAppContainer.current
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val vm: HomeViewModel = viewModel(factory = HomeViewModel.Factory(container))
    val query by vm.query.collectAsStateWithLifecycle()
    val model by vm.model.collectAsStateWithLifecycle()
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) {
        runCatching { focus.requestFocus() }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .imePadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            BackCircleButton(onClick = onBack, contentDescription = strings.back)
            MuseTextField(
                value = query,
                onValueChange = { vm.setQuery(it) },
                placeholder = strings.searchPlaceholder,
                modifier = Modifier.weight(1f).focusRequester(focus),
                leadingIcon = Icons.Rounded.Search,
                imeAction = androidx.compose.ui.text.input.ImeAction.Search,
                imeDone = { focusManager.clearFocus() },
                trailing = {
                    if (query.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(30.dp)
                                .clip(CircleShape)
                                .clickable { vm.setQuery("") },
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = strings.clearSearch, tint = p.sub, modifier = Modifier.size(17.dp))
                        }
                    }
                },
            )
        }

        val m = model
        val q = query.trim()
        when {
            q.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 36.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(72.dp))
                    Box(Modifier.size(72.dp).clip(CircleShape).background(p.soft), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = p.ink2, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(strings.searchHint, color = p.sub, fontSize = 13.5.sp, textAlign = TextAlign.Center, lineHeight = 19.sp)
                }
            }
            m == null -> LoadingBox(Modifier.weight(1f))
            m.items.isEmpty() -> {
                Column(
                    modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Spacer(Modifier.height(72.dp))
                    Box(Modifier.size(72.dp).clip(CircleShape).background(p.soft), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Search, contentDescription = null, tint = p.ink2, modifier = Modifier.size(30.dp))
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(strings.noResults(q), color = p.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                }
            }
            else -> {
                val now = container.clock.now()
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp),
                ) {
                    items(
                        items = m.items,
                        key = { item ->
                            when (item) {
                                is HomeItem.Account -> "sa:${item.account.id}"
                                is HomeItem.Group -> "sg:${item.summary.id}"
                            }
                        },
                    ) { item ->
                        when (item) {
                            is HomeItem.Account -> SearchAccountRow(item.account, item.pinned, item.permission, now, onOpenAccount)
                            is HomeItem.Group -> SearchGroupRow(item.summary, onOpenGroup)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchAccountRow(
    account: AccountEntity,
    pinned: Boolean,
    permission: id.musemulti.app.data.db.PendingPermissionEntity?,
    now: Long,
    onOpen: (AccountEntity) -> Unit,
) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val row = Projections.accountRow(account, permission, strings.lang, now)
    val hasPermission = permission != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen(account) }
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        AccountAvatar(
            name = account.name,
            avatarKey = account.avatarKey,
            size = 44.dp,
            ring = when {
                hasPermission -> AvatarRing.PERMISSION
                account.session() != SessionState.ACTIVE -> AvatarRing.EXPIRED
                else -> AvatarRing.NONE
            },
            pinned = pinned,
            unread = row.unread,
            alertBadge = hasPermission,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(account.name, color = p.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                account.label?.takeIf { it.isNotBlank() }?.let {
                    Spacer(Modifier.width(6.dp))
                    Text(it, color = p.faint, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.weight(1f))
                Text(row.timeText, color = p.sub, fontSize = 11.5.sp)
            }
            Spacer(Modifier.height(2.dp))
            Text(
                row.text,
                color = when {
                    hasPermission && row.kind == PreviewKind.PERMISSION -> p.amberRow
                    row.expired -> p.redRow
                    else -> p.sub
                },
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun SearchGroupRow(summary: GroupSummary, onOpen: (GroupSummary) -> Unit) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onOpen(summary) }
            .padding(horizontal = 24.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GroupAvatar(
            members = summary.members,
            size = 44.dp,
            ring = if (summary.hasPendingPermission) AvatarRing.PERMISSION else AvatarRing.NONE,
            alertBadge = summary.hasPendingPermission,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(summary.name, color = p.ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(6.dp))
                Text(strings.nAccounts(summary.memberCount), color = p.faint, fontSize = 11.5.sp)
                Spacer(Modifier.weight(1f))
                Text(summary.timeText, color = p.sub, fontSize = 11.5.sp)
            }
            Spacer(Modifier.height(2.dp))
            if (summary.previewKind == PreviewKind.PERMISSION) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AlertDot()
                    Spacer(Modifier.width(5.dp))
                    Text(summary.previewText, color = p.amberRow, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(summary.previewText, color = p.sub, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// About
// ---------------------------------------------------------------------------
@Composable
fun AboutScreen(onBack: () -> Unit) {
    val container = LocalAppContainer.current
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val info = remember { container.appInfoProvider.get() }
    val engineSupported = remember { container.engine.support() is EngineSupport.Supported }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(10.dp))
        BackCircleButton(onClick = onBack, contentDescription = strings.back)
        Spacer(Modifier.height(18.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(26.dp))
                    .background(androidx.compose.ui.graphics.Brush.linearGradient(avatarGradient(id.musemulti.app.core.AvatarKey.INDIGO))),
                contentAlignment = Alignment.Center,
            ) {
                Text(Monogram.from("Muse"), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(strings.aboutTitle, color = p.ink, fontSize = 24.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(4.dp))
        Text(strings.aboutTagline, color = p.sub, fontSize = 13.5.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(16.dp))
        Text(strings.aboutBody, color = p.ink2, fontSize = 13.5.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        Spacer(Modifier.height(20.dp))
        MuseCard {
            AboutRow(strings.aboutVersion, "${info.versionName} (${info.versionCode})")
            Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(p.line))
            AboutRow(strings.aboutPackage, info.packageName)
            Box(Modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(p.line))
            AboutRow(
                strings.aboutEngine,
                if (engineSupported) strings.aboutEngineOk else strings.aboutEngineNo,
                valueColor = if (engineSupported) p.green else p.redRow,
            )
        }
        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(p.soft2)
                .padding(14.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = p.sub, modifier = Modifier.size(17.dp))
            Spacer(Modifier.width(8.dp))
            Text(strings.aboutDisclaimer, color = p.sub, fontSize = 12.sp, lineHeight = 17.sp)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun AboutRow(label: String, value: String, valueColor: Color? = null) {
    val p = LocalMusePalette.current
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = p.sub, fontSize = 13.sp, modifier = Modifier.weight(1f))
        Text(value, color = valueColor ?: p.ink, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.End)
    }
}

// ---------------------------------------------------------------------------
// Sign-in guide
// ---------------------------------------------------------------------------
@Composable
fun GuideScreen(onBack: () -> Unit) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackCircleButton(onClick = onBack, contentDescription = strings.back)
            Spacer(Modifier.width(12.dp))
            Text(
                text = strings.guideTitle,
                color = p.ink,
                fontSize = 21.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.3).sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(8.dp))
            Text(strings.guideIntro, color = p.sub, fontSize = 13.5.sp, lineHeight = 19.sp)
            Spacer(Modifier.height(16.dp))
            strings.guideSteps.forEachIndexed { index, step ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .background(p.card)
                        .border(1.dp, p.line, RoundedCornerShape(22.dp))
                        .padding(14.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(p.soft),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text((index + 1).toString(), color = p.ink, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(strings.guideStepTitle(index), color = p.ink, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(2.dp))
                        Text(step, color = p.ink2, fontSize = 13.sp, lineHeight = 19.sp)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }
    }
}

// ---------------------------------------------------------------------------
// WebView unsupported
// ---------------------------------------------------------------------------
@Composable
fun UnsupportedScreen(onClose: () -> Unit, detail: String? = null) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val context = LocalContext.current

    fun openPlayStore() {
        try {
            val intent = android.content.Intent(
                android.content.Intent.ACTION_VIEW,
                android.net.Uri.parse("market://details?id=com.google.android.webview"),
            )
            context.startActivity(intent)
        } catch (e: Exception) {
            try {
                context.startActivity(
                    android.content.Intent(
                        android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse("https://play.google.com/store/apps/details?id=com.google.android.webview"),
                    ),
                )
            } catch (_: Exception) {
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(12.dp))
        BackCircleButton(onClick = onClose, contentDescription = strings.close)
        Spacer(Modifier.height(28.dp))
        Box(
            Modifier.size(76.dp).clip(CircleShape).background(p.amberSoft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, tint = p.amberInk, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(strings.unsupportedTitle, color = p.ink, fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
        Spacer(Modifier.height(10.dp))
        Text(strings.unsupportedBody, color = p.sub, fontSize = 14.sp, lineHeight = 20.sp)
        if (!detail.isNullOrBlank()) {
            Spacer(Modifier.height(16.dp))
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(p.soft2)
                    .padding(14.dp),
            ) {
                Text(strings.unsupportedDetail, color = p.sub, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(detail, color = p.ink2, fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(22.dp))
        PillButton(
            text = strings.openPlayStore,
            onClick = { openPlayStore() },
            modifier = Modifier.fillMaxWidth(),
            leadingIcon = Icons.Rounded.OpenInNew,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = strings.close,
            color = p.sub,
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(999.dp))
                .clickable(onClick = onClose)
                .padding(vertical = 12.dp),
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
    }
}

