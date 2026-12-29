package id.musemulti.app.ui.group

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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import id.musemulti.app.core.AccountValidator
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.GroupNameValidator
import id.musemulti.app.core.NameValidation
import id.musemulti.app.core.ToastTemplates
import id.musemulti.app.core.TokenFormatter
import id.musemulti.app.core.ValidationCode
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.domain.GroupDetailModel
import id.musemulti.app.domain.PreviewKind
import id.musemulti.app.domain.Projections
import id.musemulti.app.domain.SessionState
import id.musemulti.app.domain.session
import id.musemulti.app.ui.LocalAppContainer
import id.musemulti.app.ui.MuseStrings
import id.musemulti.app.ui.components.AccountAvatar
import id.musemulti.app.ui.components.AvatarRing
import id.musemulti.app.ui.components.BackCircleButton
import id.musemulti.app.ui.components.ConfirmDialog
import id.musemulti.app.ui.components.CountPill
import id.musemulti.app.ui.components.EmptyState
import id.musemulti.app.ui.components.GroupAvatar
import id.musemulti.app.ui.components.LoadingBox
import id.musemulti.app.ui.components.MuseCard
import id.musemulti.app.ui.components.MuseSheet
import id.musemulti.app.ui.components.MuseTextField
import id.musemulti.app.ui.components.OutlinePillButton
import id.musemulti.app.ui.components.PillButton
import id.musemulti.app.ui.components.SelectCircle
import id.musemulti.app.ui.components.SheetOption
import id.musemulti.app.ui.components.Tag
import id.musemulti.app.ui.components.TokenChip
import id.musemulti.app.ui.home.AlertDot
import id.musemulti.app.ui.home.UnreadBadge
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings
import id.musemulti.app.domain.GroupSummary
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------------
// Add member sheet (from Group page or Create Group)
// ---------------------------------------------------------------------------
@Composable
fun AddMemberSheet(
    onDismiss: () -> Unit,
    onPickExisting: () -> Unit,
    onCreateNew: () -> Unit,
) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    MuseSheet(onDismiss = onDismiss) {
        Text(
            strings.addMember,
            color = p.ink,
            fontSize = 19.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 12.dp),
        )
        SheetOption(
            title = strings.chooseExistingAccount,
            subtitle = strings.chooseExistingAccountSub,
            onClick = onPickExisting,
        )
        Spacer(Modifier.height(8.dp))
        SheetOption(
            title = strings.createNewAccountTitle,
            subtitle = strings.createNewAccountSub,
            onClick = onCreateNew,
        )
        Spacer(Modifier.height(14.dp))
        OutlinePillButton(text = strings.cancel, onClick = onDismiss, modifier = Modifier.fillMaxWidth(), height = 52.dp)
    }
}

// ---------------------------------------------------------------------------
// Group detail ("Halaman Grup", design screen 06)
// ---------------------------------------------------------------------------
@Composable
fun GroupDetailScreen(
    groupId: String,
    onBack: () -> Unit,
    onOpenAccount: (AccountEntity) -> Unit,
    onPickExisting: (groupId: String) -> Unit,
    onCreateNew: (groupId: String) -> Unit,
    showToast: (String) -> Unit,
) {
    val container = LocalAppContainer.current
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val lang = strings.lang
    val scope = rememberCoroutineScope()

    val model by remember(groupId, lang) { container.observeGroupDetail.invoke(groupId, lang) }
        .collectAsStateWithLifecycle(initialValue = null)
    var modelLoaded by remember { mutableStateOf(false) }
    LaunchedEffect(model) {
        if (model != null) modelLoaded = true
    }
    var menuOpen by remember { mutableStateOf(false) }
    var addSheet by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    LaunchedEffect(modelLoaded, model) {
        if (modelLoaded && model == null) onBack()
    }
    BackHandler(enabled = true) { if (!deleting) onBack() }

    val m: GroupDetailModel? = model
    if (m == null) {
        Box(Modifier.fillMaxSize().background(p.bg)) { LoadingBox() }
        return
    }
    val now = container.clock.now()
    val summary = m.summary

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding(),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            BackCircleButton(onClick = onBack, contentDescription = strings.back, enabled = !deleting)
            Spacer(Modifier.width(12.dp))
            GroupAvatar(
                members = summary.members,
                size = 46.dp,
                ring = if (summary.hasPendingPermission) AvatarRing.PERMISSION else AvatarRing.NONE,
                unread = 0,
                alertBadge = summary.hasPendingPermission,
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    summary.name,
                    color = p.ink,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    strings.groupInfo(summary.memberCount, summary.totalTokens, lang),
                    color = p.sub,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                Box(
                    modifier = Modifier
                        .size(42.dp)
                        .clip(CircleShape)
                        .clickable(enabled = !deleting) { menuOpen = true },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.MoreHoriz, contentDescription = strings.groupOptions, tint = p.ink, modifier = Modifier.size(24.dp))
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }, containerColor = p.card) {
                    DropdownMenuItem(
                        text = { Text(strings.addMember, color = p.ink, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) },
                        onClick = {
                            menuOpen = false
                            addSheet = true
                        },
                    )
                    DropdownMenuItem(
                        text = { Text(strings.deleteGroup, color = p.redDeep, fontSize = 14.sp, fontWeight = FontWeight.Bold) },
                        onClick = {
                            menuOpen = false
                            confirmDelete = true
                        },
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 24.dp, end = 24.dp, top = 6.dp, bottom = 40.dp),
        ) {
            item(key = "note") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(p.soft2)
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Rounded.Groups, contentDescription = null, tint = p.sub, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(strings.groupInfoNote, color = p.sub, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                }
                Spacer(Modifier.height(14.dp))
            }
            item(key = "members-header") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(strings.groupMembersLabel, color = p.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(8.dp))
                    Tag(strings.nAccounts(summary.memberCount), icon = Icons.Rounded.Groups)
                    Spacer(Modifier.weight(1f))
                    PillButton(
                        text = strings.addMember,
                        onClick = { addSheet = true },
                        height = 42.dp,
                        fontSize = 13,
                        leadingIcon = Icons.Rounded.PersonAdd,
                    )
                }
                Spacer(Modifier.height(8.dp))
            }
            if (summary.members.isEmpty()) {
                item(key = "no-members") {
                    Text(
                        strings.groupMembersEmpty,
                        color = p.sub,
                        fontSize = 13.5.sp,
                        modifier = Modifier.padding(vertical = 18.dp),
                    )
                }
            }
            items(summary.members, key = { it.id }) { account ->
                val permission = m.permissionsByAccount[account.id]?.minByOrNull { it.requestedAt }
                GroupMemberRow(
                    account = account,
                    permission = permission,
                    lang = lang,
                    now = now,
                    onClick = { onOpenAccount(account) },
                )
            }
            val total = summary.totalTokens
            if (total != null) {
                item(key = "tokens-card") {
                    Spacer(Modifier.height(8.dp))
                    MuseCard {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                Modifier.size(46.dp).clip(CircleShape).background(p.soft),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Rounded.Bolt, contentDescription = null, tint = p.ink, modifier = Modifier.size(22.dp))
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(strings.totalTokensTitle, color = p.sub, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                                Text(
                                    TokenFormatter.format(total, lang).orEmpty(),
                                    color = p.ink,
                                    fontSize = 23.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.3).sp,
                                )
                            }
                            Text(
                                strings.tokensFrom(summary.tokenAccountCount.coerceAtLeast(1)),
                                color = p.faint,
                                fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
        }
    }

    if (addSheet) {
        AddMemberSheet(
            onDismiss = { addSheet = false },
            onPickExisting = {
                addSheet = false
                onPickExisting(groupId)
            },
            onCreateNew = {
                addSheet = false
                onCreateNew(groupId)
            },
        )
    }
    if (confirmDelete) {
        ConfirmDialog(
            icon = Icons.Rounded.Delete,
            title = strings.deleteGroupTitle(summary.name),
            body = strings.deleteGroupBody(summary.memberCount),
            confirmText = strings.deleteGroupConfirm,
            cancelText = strings.cancel,
            destructive = true,
            pending = deleting,
            onCancel = { confirmDelete = false },
            onConfirm = {
                if (deleting) return@ConfirmDialog
                deleting = true
                scope.launch {
                    val res = container.deleteGroup.invoke(groupId)
                    deleting = false
                    confirmDelete = false
                    if (res is AppResult.Success) {
                        onBack()
                    } else {
                        showToast(strings.errDeleteGroupFailed)
                    }
                }
            },
        )
    }
}

@Composable
private fun GroupMemberRow(
    account: AccountEntity,
    permission: id.musemulti.app.data.db.PendingPermissionEntity?,
    lang: id.musemulti.app.core.Lang,
    now: Long,
    onClick: () -> Unit,
) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val row = Projections.accountRow(account, permission, lang, now)
    val hasPermission = permission != null
    val ring = when {
        hasPermission -> AvatarRing.PERMISSION
        account.session() != SessionState.ACTIVE -> AvatarRing.EXPIRED
        else -> AvatarRing.NONE
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 74.dp)
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.Top,
    ) {
        AccountAvatar(
            name = account.name,
            avatarKey = account.avatarKey,
            size = 44.dp,
            ring = ring,
            unread = row.unread,
            alertBadge = hasPermission,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    account.name,
                    color = p.ink,
                    fontSize = 15.5.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (account.isNew) {
                    Spacer(Modifier.width(6.dp))
                    Tag(strings.isNew, bg = p.blueSoft, fg = p.blueDeep)
                }
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Text(row.timeText, color = p.sub, fontSize = 11.5.sp, maxLines = 1)
            }
            Spacer(Modifier.height(3.dp))
            if (hasPermission && row.kind == PreviewKind.PERMISSION) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    AlertDot()
                    Spacer(Modifier.width(5.dp))
                    Text(row.text, color = p.amberRow, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            } else {
                Text(
                    row.text,
                    color = if (row.expired) p.redRow else p.sub,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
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

// ---------------------------------------------------------------------------
// Create group ("Buat Grup", design screen 07)
// ---------------------------------------------------------------------------
@Composable
fun CreateGroupScreen(
    onBack: () -> Unit,
    onOpenPick: () -> Unit,
    onOpenCreateProfile: () -> Unit,
    onOpenLogin: () -> Unit,
    onCreated: () -> Unit,
) {
    val container = LocalAppContainer.current
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()

    val draftIds by container.groupDraft.members.collectAsStateWithLifecycle()
    val accounts by remember { container.db.accountDao().observeAll() }.collectAsStateWithLifecycle(initialValue = emptyList())
    val groups by remember { container.db.groupDao().observeAll() }.collectAsStateWithLifecycle(initialValue = emptyList())

    var name by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var errorOnField by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var addSheet by remember { mutableStateOf(false) }

    val taken = remember(accounts, groups) {
        accounts.map { AccountValidator.nameKey(it.name) }.toSet() +
            groups.map { it.nameKey }.toSet() +
            groups.map { AccountValidator.nameKey(it.name) }.toSet()
    }
    val members = remember(draftIds, accounts) {
        draftIds.mapNotNull { id -> accounts.firstOrNull { it.id == id } }
    }

    fun messageFor(code: ValidationCode): String = when (code) {
        ValidationCode.EMPTY -> strings.errNameEmpty
        ValidationCode.TOO_LONG -> strings.errNameTooLong
        ValidationCode.TAKEN -> strings.errNameTaken
        ValidationCode.NO_MEMBERS -> strings.errNoMembers
        else -> strings.errNameInvalid
    }

    fun submit() {
        if (busy) return
        error = null
        errorOnField = false
        when (val v = GroupNameValidator.validate(name, taken)) {
            is NameValidation.Invalid -> {
                errorOnField = true
                error = messageFor(v.code)
                return
            }
            is NameValidation.Valid -> Unit
        }
        if (members.isEmpty()) {
            error = strings.errNoMembers
            return
        }
        busy = true
        scope.launch {
            val res = container.createGroup.invoke(name, members.map { it.id })
            busy = false
            when (res) {
                is AppResult.Success -> {
                    container.groupDraft.clear()
                    onCreated()
                }
                is AppResult.Failure -> {
                    val e = res.error
                    error = when (e) {
                        is AppError.Validation -> {
                            errorOnField = e.code != ValidationCode.NO_MEMBERS
                            messageFor(e.code)
                        }
                        is AppError.Conflict -> when (e.reason) {
                            id.musemulti.app.core.ConflictReason.MEMBER_IN_GROUP -> strings.errMemberAlreadyGrouped
                            id.musemulti.app.core.ConflictReason.ALREADY_IN_GROUP -> strings.errAlreadyInGroup
                            else -> {
                                errorOnField = true
                                strings.errNameTaken
                            }
                        }
                        else -> strings.errGroupCreateFailed
                    }
                }
            }
        }
    }

    fun leave() {
        container.groupDraft.clear()
        onBack()
    }
    BackHandler(enabled = true) { if (!busy) leave() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackCircleButton(onClick = { leave() }, contentDescription = strings.back, enabled = !busy)
        }
        Spacer(Modifier.height(14.dp))
        Text(strings.createGroupTitle, color = p.ink, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            GroupAvatar(members = members, size = 76.dp)
        }
        Spacer(Modifier.height(18.dp))
        MuseTextField(
            value = name,
            onValueChange = {
                name = it
                error = null
                errorOnField = false
            },
            placeholder = strings.groupNamePlaceholder,
            isError = error != null && errorOnField,
            enabled = !busy,
            imeAction = androidx.compose.ui.text.input.ImeAction.Done,
            imeDone = { submit() },
        )
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(strings.groupMembersLabel, color = p.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            if (members.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                CountPill(strings.nAccounts(members.size))
            }
        }
        Spacer(Modifier.height(8.dp))
        if (members.isEmpty()) {
            Text(
                strings.groupMembersEmpty,
                color = p.sub,
                fontSize = 13.sp,
                lineHeight = 18.sp,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        } else {
            members.forEach { acc ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp)
                        .clip(RoundedCornerShape(20.dp))
                        .background(p.card)
                        .border(1.dp, p.line, RoundedCornerShape(20.dp))
                        .padding(start = 10.dp, end = 8.dp, top = 8.dp, bottom = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AccountAvatar(name = acc.name, avatarKey = acc.avatarKey, size = 40.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(acc.name, color = p.ink, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        acc.label?.let { label ->
                            if (label.isNotBlank()) Text(label, color = p.sub, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                    TokenChip(acc.tokens, strings.lang)
                    Spacer(Modifier.width(6.dp))
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .clickable(enabled = !busy) {
                                error = null
                                errorOnField = false
                                container.groupDraft.remove(acc.id)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = strings.removeMember(acc.name), tint = p.ink2, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(p.soft2)
                .border(1.5.dp, p.dash, RoundedCornerShape(999.dp))
                .clickable(enabled = !busy) { addSheet = true },
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(Icons.Rounded.Add, contentDescription = null, tint = p.ink, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
            Text(strings.addMember, color = p.ink, fontSize = 14.5.sp, fontWeight = FontWeight.Bold)
        }
        if (error != null) {
            Spacer(Modifier.height(10.dp))
            Text(error!!, color = p.red, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
        }
        Spacer(Modifier.height(18.dp))
        PillButton(
            text = strings.createGroupCta(members.size),
            onClick = { submit() },
            modifier = Modifier.fillMaxWidth(),
            height = 56.dp,
            enabled = members.isNotEmpty() && !busy,
            loading = busy,
        )
        Spacer(Modifier.height(22.dp))
    }

    if (addSheet) {
        AddMemberSheet(
            onDismiss = { addSheet = false },
            onPickExisting = {
                addSheet = false
                onOpenPick()
            },
            onCreateNew = {
                addSheet = false
                onOpenCreateProfile()
            },
        )
    }
}

// ---------------------------------------------------------------------------
// Pick accounts ("Pilih Akun")
// ---------------------------------------------------------------------------
@Composable
fun PickAccountsScreen(
    target: String,
    appStrings: MuseStrings,
    onBack: () -> Unit,
    onDone: () -> Unit,
    showToast: (String) -> Unit,
) {
    val container = LocalAppContainer.current
    val p = LocalMusePalette.current
    val strings = appStrings
    val scope = rememberCoroutineScope()
    val isDraft = target == "draft"
    val groupId = if (target.startsWith("g:")) target.removePrefix("g:") else null

    val candidates by remember { container.observePickCandidates.invoke() }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    var selected by remember { mutableStateOf(setOf<String>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    fun confirm() {
        if (busy || selected.isEmpty()) return
        if (isDraft) {
            selected.forEach { container.groupDraft.add(it) }
            onDone()
            return
        }
        val gid = groupId ?: return
        busy = true
        error = null
        scope.launch {
            val res = container.addMembers.invoke(gid, selected)
            busy = false
            when (res) {
                is AppResult.Success -> onDone()
                is AppResult.Failure -> error = when (val e = (res as AppResult.Failure).error) {
                    is AppError.Conflict -> when (e.reason) {
                        id.musemulti.app.core.ConflictReason.ALREADY_IN_GROUP -> strings.errAlreadyInGroup
                        else -> strings.errAddMembersFailed
                    }
                    else -> strings.errAddMembersFailed
                }
            }
        }
    }

    BackHandler(enabled = true) { if (!busy) onBack() }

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
            BackCircleButton(onClick = onBack, contentDescription = strings.back, enabled = !busy)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = strings.pickAccountsTitle,
                        color = p.ink,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (selected.isNotEmpty()) {
                        Spacer(Modifier.width(8.dp))
                        CountPill(ToastTemplates.selected(selected.size, strings.lang))
                    }
                }
                Text(strings.pickHint, color = p.sub, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }

        if (candidates.isEmpty()) {
            EmptyState(
                icon = Icons.Rounded.Groups,
                title = if (isDraft) strings.pickEmptyDraft else strings.pickEmpty,
                body = strings.pickHint,
                modifier = Modifier.padding(top = 48.dp),
            )
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(candidates, key = { it.id }) { acc ->
                    val isSelected = acc.id in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 68.dp)
                            .clip(RoundedCornerShape(22.dp))
                            .background(p.card)
                            .then(if (isSelected) Modifier.border(1.5.dp, p.ink, RoundedCornerShape(22.dp)) else Modifier.border(1.dp, p.line, RoundedCornerShape(22.dp)))
                            .clickable(enabled = !busy) {
                                selected = if (isSelected) selected - acc.id else selected + acc.id
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AccountAvatar(
                            name = acc.name,
                            avatarKey = acc.avatarKey,
                            size = 42.dp,
                            ring = if (acc.session() != SessionState.ACTIVE) AvatarRing.EXPIRED else AvatarRing.NONE,
                            unread = 0,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(acc.name, color = p.ink, fontSize = 14.5.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            val sub = buildString {
                                acc.label?.takeIf { it.isNotBlank() }?.let { append(it) }
                                if (acc.session() != SessionState.ACTIVE) {
                                    if (isNotEmpty()) append(" · ")
                                    append(if (strings.en) "Session expired" else "Sesi berakhir")
                                }
                            }
                            if (sub.isNotBlank()) {
                                Text(sub, color = if (acc.session() != SessionState.ACTIVE) p.redRow else p.sub, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (acc.tokens != null) {
                                Spacer(Modifier.height(3.dp))
                                TokenChip(acc.tokens, strings.lang)
                            }
                        }
                        Spacer(Modifier.width(8.dp))
                        SelectCircle(selected = isSelected)
                    }
                }
            }
        }

        if (error != null) {
            Text(error!!, color = p.red, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp))
        }
        PillButton(
            text = if (selected.isEmpty()) strings.addSelected else "${strings.addSelected} · ${selected.size}",
            onClick = { confirm() },
            modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = 8.dp, bottom = 14.dp),
            height = 54.dp,
            enabled = selected.isNotEmpty() && !busy,
            loading = busy,
        )
    }
}

@Suppress("unused")
@Composable
private fun unusedCircularProbe() {
    CircularProgressIndicator()
}

@Suppress("unused")
private fun unusedSummary(s: GroupSummary): Int = s.memberCount
