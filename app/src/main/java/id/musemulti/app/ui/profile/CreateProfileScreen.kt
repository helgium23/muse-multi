package id.musemulti.app.ui.profile

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.VerifiedUser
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import id.musemulti.app.core.AccountValidator
import id.musemulti.app.core.AppError
import id.musemulti.app.core.AppResult
import id.musemulti.app.core.AvatarKey
import id.musemulti.app.core.LabelValidation
import id.musemulti.app.core.Monogram
import id.musemulti.app.core.NameValidation
import id.musemulti.app.core.Texts
import id.musemulti.app.core.ValidationCode
import id.musemulti.app.domain.LoginTarget
import id.musemulti.app.domain.ProfileDraft
import id.musemulti.app.ui.LocalAppContainer
import id.musemulti.app.ui.MuseStrings
import id.musemulti.app.ui.components.BackCircleButton
import id.musemulti.app.ui.components.MuseTextField
import id.musemulti.app.ui.components.PillButton
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings
import id.musemulti.app.ui.theme.avatarGradient
import kotlinx.coroutines.launch

/**
 * "Buat Profil" (design screen 03). Validates locally, then [id.musemulti.app.domain.usecase.BeginNewAccountUseCase]
 * inserts the pending account + ticket, and the Login screen takes over with that profile.
 */
@Composable
fun CreateProfileScreen(
    target: String,
    onBack: () -> Unit,
    onCreated: (accountId: String) -> Unit,
) {
    val container = LocalAppContainer.current
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()

    var name by remember { mutableStateOf("") }
    var label by remember { mutableStateOf("") }
    var avatarKey by remember { mutableStateOf("indigo") }
    var taken by remember { mutableStateOf<Set<String>>(emptySet()) }
    var error by remember { mutableStateOf<String?>(null) }
    var errorOnLabel by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val labelFocus = remember { FocusRequester() }

    LaunchedEffect(target) {
        taken = container.db.accountDao().getAll().map { AccountValidator.nameKey(it.name) }.toSet() +
            container.db.groupDao().getAll().map { it.nameKey }.toSet()
    }

    fun messageFor(code: ValidationCode, nameField: Boolean): String = when (code) {
        ValidationCode.EMPTY -> strings.errNameEmpty
        ValidationCode.TOO_LONG -> if (nameField) strings.errNameTooLong else strings.errLabelTooLong
        ValidationCode.TAKEN -> strings.errNameTaken
        else -> strings.errNameInvalid
    }

    fun submit() {
        if (busy) return
        error = null
        errorOnLabel = false
        when (val v = AccountValidator.validateName(name, taken)) {
            is NameValidation.Invalid -> {
                error = messageFor(v.code, nameField = true)
                return
            }
            is NameValidation.Valid -> Unit
        }
        when (val v = AccountValidator.validateLabel(label.ifBlank { null })) {
            is LabelValidation.Invalid -> {
                errorOnLabel = true
                error = messageFor(v.code, nameField = false)
                return
            }
            is LabelValidation.Valid -> Unit
        }
        val loginTarget: LoginTarget = when {
            target == "draft" -> LoginTarget.GroupDraft
            target.startsWith("g:") -> LoginTarget.ExistingGroup(target.removePrefix("g:"))
            else -> LoginTarget.Home
        }
        busy = true
        scope.launch {
            val freshTaken = container.db.accountDao().getAll().map { AccountValidator.nameKey(it.name) }.toSet() +
                container.db.groupDao().getAll().map { it.nameKey }.toSet()
            taken = freshTaken
            val res = container.beginNewAccount.invoke(
                ProfileDraft(name = name, label = label.ifBlank { null }, avatarKey = avatarKey),
                loginTarget,
            )
            busy = false
            when (res) {
                is AppResult.Success -> onCreated(res.value.accountId)
                is AppResult.Failure -> {
                    // The use case validates name before label; re-check locally to point at the right field
                    // instead of guessing from the error code (both can yield TOO_LONG).
                    val nameCheck = AccountValidator.validateName(name, freshTaken)
                    val labelCheck = AccountValidator.validateLabel(label.ifBlank { null })
                    errorOnLabel = nameCheck is NameValidation.Valid && labelCheck is LabelValidation.Invalid
                    error = when {
                        nameCheck is NameValidation.Invalid -> messageFor(nameCheck.code, nameField = true)
                        labelCheck is LabelValidation.Invalid -> messageFor(labelCheck.code, nameField = false)
                        res.error is AppError.Conflict -> strings.errNameTaken
                        res.error is AppError.Validation -> messageFor((res.error as AppError.Validation).code, nameField = true)
                        else -> strings.errCreateProfileFailed
                    }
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
            .imePadding()
            .navigationBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
    ) {
        Spacer(Modifier.height(10.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            BackCircleButton(onClick = onBack, contentDescription = strings.back, enabled = !busy)
            Spacer(Modifier.weight(1f))
            Text(strings.stepOfTwo, color = p.faint, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
        }
        Spacer(Modifier.height(18.dp))
        Text(strings.createProfileHeading, color = p.ink, fontSize = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp)
        Spacer(Modifier.height(8.dp))
        Text(strings.createProfileSub, color = p.sub, fontSize = 13.5.sp, lineHeight = 19.sp)

        Spacer(Modifier.height(18.dp))
        val previewKey = AvatarKey.parse(avatarKey).key
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                modifier = Modifier
                    .size(96.dp)
                    .clip(CircleShape)
                    .background(Brush.linearGradient(avatarGradient(previewKey))),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (name.isBlank()) Monogram.from("?") else Monogram.from(name),
                    color = Color.White,
                    fontSize = 38.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            AvatarKey.ALL.forEach { key ->
                val selected = key.id == avatarKey
                Box(
                    modifier = Modifier
                        .padding(horizontal = 5.dp)
                        .size(40.dp)
                        .then(
                            if (selected) Modifier.border(2.dp, p.ink, CircleShape).padding(3.dp) else Modifier.padding(3.dp),
                        )
                        .clip(CircleShape)
                        .background(Brush.linearGradient(avatarGradient(key)))
                        .clickable(enabled = !busy) {
                            avatarKey = key.id
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        Text(strings.nameLabel, color = p.ink2, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(7.dp))
        MuseTextField(
            value = name,
            onValueChange = {
                name = it
                error = null
                errorOnLabel = false
            },
            placeholder = strings.namePlaceholder,
            isError = error != null && !errorOnLabel,
            enabled = !busy,
            imeAction = ImeAction.Next,
            imeDone = { runCatching { labelFocus.requestFocus() } },
        )
        Spacer(Modifier.height(6.dp))
        Text(strings.nameHint, color = p.faint, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))

        Spacer(Modifier.height(14.dp))
        Text(strings.labelLabel, color = p.ink2, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(7.dp))
        MuseTextField(
            value = label,
            onValueChange = {
                label = it
                error = null
                errorOnLabel = false
            },
            placeholder = strings.labelPlaceholder,
            isError = error != null && errorOnLabel,
            enabled = !busy,
            imeAction = ImeAction.Done,
            imeDone = { submit() },
            modifier = Modifier.focusRequester(labelFocus),
        )
        Spacer(Modifier.height(6.dp))
        Text(strings.labelHint, color = p.faint, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp))

        Spacer(Modifier.height(16.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(22.dp))
                .background(p.card)
                .border(1.dp, p.line, RoundedCornerShape(22.dp))
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(p.blueSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.VerifiedUser, contentDescription = null, tint = p.blue, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(strings.trustTitle, color = p.ink, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(2.dp))
                Text(strings.trustBody, color = p.sub, fontSize = 12.5.sp, lineHeight = 17.sp)
            }
        }

        if (error != null) {
            Spacer(Modifier.height(10.dp))
            Text(error!!, color = p.red, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(start = 4.dp))
        }

        Spacer(Modifier.height(16.dp))
        PillButton(
            text = strings.createProfileCta,
            onClick = { submit() },
            modifier = Modifier.fillMaxWidth(),
            height = 56.dp,
            loading = busy,
            enabled = !busy,
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = strings.canChangeLater,
            color = p.faint,
            fontSize = 11.5.sp,
            modifier = Modifier.fillMaxWidth().padding(bottom = 16.dp),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
        )
    }
}

@Suppress("unused")
private fun cleanName(raw: String): String = Texts.cleanInline(raw)
