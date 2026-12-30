package id.musemulti.app.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import id.musemulti.app.core.AvatarKey
import id.musemulti.app.core.Lang
import id.musemulti.app.core.Monogram
import id.musemulti.app.core.TokenFormatter
import id.musemulti.app.core.UiText
import id.musemulti.app.data.db.AccountEntity
import id.musemulti.app.domain.undo.UndoOffer
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.avatarGradient

enum class AvatarRing { NONE, PERMISSION, EXPIRED }

/** Gradient monogram avatar with optional status rings and badges. */
@Composable
fun AccountAvatar(
    name: String,
    avatarKey: String,
    size: Dp,
    modifier: Modifier = Modifier,
    ring: AvatarRing = AvatarRing.NONE,
    pinned: Boolean = false,
    unread: Int = 0,
    alertBadge: Boolean = false,
    dimmed: Boolean = false,
) {
    val p = LocalMusePalette.current
    val key = AvatarKey.parse(avatarKey).key
    val ringColor = when (ring) {
        AvatarRing.PERMISSION -> p.amber
        AvatarRing.EXPIRED -> p.red
        AvatarRing.NONE -> null
    }
    val outer = if (ringColor != null) Modifier.border(2.dp, ringColor, CircleShape).padding(2.dp) else Modifier
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .then(outer)
                .size(size)
                .clip(CircleShape)
                .background(Brush.linearGradient(avatarGradient(key)))
                .then(if (dimmed) Modifier.alpha(0.55f) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = Monogram.from(name),
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = (size.value * 0.38f).sp,
                maxLines = 1,
            )
        }
        if (pinned) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .offset(x = (-1).dp, y = (-1).dp)
                    .size((size.value * 0.40f).coerceAtLeast(18f).dp)
                    .background(p.pinBadgeBg, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.PushPin,
                    contentDescription = null,
                    tint = p.pinBadgeFg,
                    modifier = Modifier.size((size.value * 0.24f).coerceAtLeast(10f).dp),
                )
            }
        }
        if (alertBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp)
                    .size((size.value * 0.40f).coerceAtLeast(18f).dp)
                    .background(p.amber, CircleShape)
                    .border(2.dp, p.bg, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("!", color = Color.White, fontWeight = FontWeight.Black, fontSize = (size.value * 0.25f).coerceAtLeast(10f).sp)
            }
        }
        if (unread > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 3.dp, y = 2.dp)
                    .heightIn(min = (size.value * 0.44f).coerceAtLeast(20f).dp)
                    .widthIn(min = (size.value * 0.44f).coerceAtLeast(20f).dp)
                    .background(p.blue, CircleShape)
                    .border(2.dp, p.bg, CircleShape)
                    .padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (unread > 99) "99+" else unread.toString(),
                    color = Color.White,
                    fontWeight = FontWeight.Bold,
                    fontSize = 11.sp,
                    maxLines = 1,
                )
            }
        } else if (ring == AvatarRing.EXPIRED) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 2.dp, y = 2.dp)
                    .size((size.value * 0.30f).coerceAtLeast(12f).dp)
                    .background(p.red, CircleShape)
                    .border(2.dp, p.bg, CircleShape),
            )
        }
    }
}

/** Group avatar: soft circle with up to three mini gradient avatars (triangle for 3). */
@Composable
fun GroupAvatar(
    members: List<AccountEntity>,
    size: Dp,
    modifier: Modifier = Modifier,
    ring: AvatarRing = AvatarRing.NONE,
    unread: Int = 0,
    alertBadge: Boolean = false,
) {
    val p = LocalMusePalette.current
    val ringColor = when (ring) {
        AvatarRing.PERMISSION -> p.amber
        AvatarRing.EXPIRED -> p.red
        AvatarRing.NONE -> null
    }
    val outer = if (ringColor != null) Modifier.border(2.dp, ringColor, CircleShape).padding(2.dp) else Modifier
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .then(outer)
                .size(size)
                .clip(CircleShape)
                .background(p.avatarGroup),
            contentAlignment = Alignment.Center,
        ) {
            val shown = members.take(3)
            when (shown.size) {
                0 -> Icon(Icons.Rounded.Groups, contentDescription = null, tint = p.faint, modifier = Modifier.size(size * 0.45f))
                1 -> MiniAvatar(shown[0], size * 0.62f)
                2 -> Box(Modifier.size(size * 0.78f)) {
                    MiniAvatar(shown[0], size * 0.48f, Modifier.align(Alignment.CenterStart))
                    MiniAvatar(shown[1], size * 0.48f, Modifier.align(Alignment.CenterEnd).offset(y = 2.dp))
                }
                else -> Box(Modifier.size(size * 0.80f)) {
                    MiniAvatar(shown[1], size * 0.42f, Modifier.align(Alignment.CenterStart).offset(y = 6.dp))
                    MiniAvatar(shown[2], size * 0.42f, Modifier.align(Alignment.CenterEnd).offset(y = 6.dp))
                    MiniAvatar(shown[0], size * 0.44f, Modifier.align(Alignment.TopCenter))
                }
            }
        }
        if (alertBadge) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 2.dp, y = (-2).dp)
                    .size((size.value * 0.40f).coerceAtLeast(18f).dp)
                    .background(p.amber, CircleShape)
                    .border(2.dp, p.bg, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text("!", color = Color.White, fontWeight = FontWeight.Black, fontSize = 11.sp)
            }
        }
        if (unread > 0) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 3.dp, y = 2.dp)
                    .heightIn(min = 20.dp)
                    .widthIn(min = 20.dp)
                    .background(p.blue, CircleShape)
                    .border(2.dp, p.bg, CircleShape)
                    .padding(horizontal = 5.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (unread > 99) "99+" else unread.toString(), color = Color.White, fontWeight = FontWeight.Bold, fontSize = 11.sp)
            }
        } else if (ring == AvatarRing.EXPIRED) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .offset(x = 2.dp, y = 2.dp)
                    .size(12.dp)
                    .background(p.red, CircleShape)
                    .border(2.dp, p.bg, CircleShape),
            )
        }
    }
}

@Composable
private fun MiniAvatar(account: AccountEntity, size: Dp, modifier: Modifier = Modifier) {
    val key = AvatarKey.parse(account.avatarKey).key
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(Brush.linearGradient(avatarGradient(key)))
            .border(1.5.dp, Color.White.copy(alpha = 0.85f), CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Text(Monogram.from(account.name), color = Color.White, fontWeight = FontWeight.Bold, fontSize = (size.value * 0.40f).sp, maxLines = 1)
    }
}

/** Tokens pill (Long: Muse balances reach billions): gray, amber when < 50, red when 0. Hidden when null. */
@Composable
fun TokenChip(tokens: Long?, lang: Lang, modifier: Modifier = Modifier) {
    if (tokens == null) return
    val p = LocalMusePalette.current
    val (bg, fg) = when {
        tokens <= 0L -> p.redSoft to p.redDeep
        tokens < 50L -> p.amberSoft to p.amberInk
        else -> p.chip to p.chipFg
    }
    val full = TokenFormatter.format(tokens, lang) ?: return
    val compact = TokenFormatter.formatCompact(tokens, lang) ?: return
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg)
            .semantics { contentDescription = full }
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Icon(Icons.Rounded.Bolt, contentDescription = null, tint = fg, modifier = Modifier.size(12.dp))
        Text(compact, color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

@Composable
fun Tag(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, bg: Color? = null, fg: Color? = null) {
    val p = LocalMusePalette.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(bg ?: p.tag)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        if (icon != null) Icon(icon, contentDescription = null, tint = fg ?: p.ink2, modifier = Modifier.size(11.dp))
        Text(text, color = fg ?: p.ink2, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun CountPill(text: String, modifier: Modifier = Modifier) {
    val p = LocalMusePalette.current
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(p.blueSoft)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, color = p.blueDeep, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
fun RoundIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 42.dp,
    bg: Color? = null,
    tint: Color? = null,
    border: Color? = null,
    iconSize: Dp = 20.dp,
    enabled: Boolean = true,
) {
    val p = LocalMusePalette.current
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(bg ?: p.card)
            .then(if (border != null) Modifier.border(1.dp, border, CircleShape) else Modifier)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = tint ?: p.ink, modifier = Modifier.size(iconSize))
    }
}

@Composable
fun PillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    bg: Color? = null,
    fg: Color? = null,
    height: Dp = 54.dp,
    loading: Boolean = false,
    leadingIcon: ImageVector? = null,
    fontSize: Int = 15,
) {
    val p = LocalMusePalette.current
    val background = if (enabled) (bg ?: p.navPill) else p.soft
    val foreground = if (enabled) (fg ?: p.navPillFg) else p.faint
    Row(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(999.dp))
            .background(background)
            .clickable(enabled = enabled && !loading, onClick = onClick)
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center,
    ) {
        if (loading) {
            CircularProgressIndicator(color = foreground, strokeWidth = 2.dp, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        } else if (leadingIcon != null) {
            Icon(leadingIcon, contentDescription = null, tint = foreground, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(text, color = foreground, fontWeight = FontWeight.Bold, fontSize = fontSize.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun OutlinePillButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    height: Dp = 54.dp,
    fg: Color? = null,
) {
    val p = LocalMusePalette.current
    Box(
        modifier = modifier
            .height(height)
            .clip(RoundedCornerShape(999.dp))
            .background(p.card)
            .border(1.dp, p.line2, RoundedCornerShape(999.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = fg ?: p.ink, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
    }
}

@Composable
fun MuseSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val p = LocalMusePalette.current
    val knobOffset by animateDpAsState(if (checked) 16.dp else 0.dp, label = "switchKnob")
    Box(
        modifier = modifier
            .width(42.dp)
            .height(26.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(if (checked) p.switchOn else p.switchOff)
            .clickable(enabled = enabled, onClick = { onCheckedChange(!checked) })
            .alpha(if (enabled) 1f else 0.45f)
            .padding(3.dp),
    ) {
        Box(
            modifier = Modifier
                .offset(x = knobOffset)
                .size(20.dp)
                .background(if (checked) p.switchOnKnob else p.switchOffKnob, CircleShape),
        )
    }
}

@Composable
fun SelectCircle(selected: Boolean, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    val p = LocalMusePalette.current
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(if (selected) p.ink else Color.Transparent)
            .border(1.5.dp, if (selected) p.ink else p.selectRing, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        if (selected) Icon(Icons.Rounded.Check, contentDescription = null, tint = p.bg, modifier = Modifier.size(size * 0.62f))
    }
}

/** Rounded 56dp text field with centered vertical padding, matching design inputs. */
@Composable
fun MuseTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    isError: Boolean = false,
    enabled: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    imeAction: ImeAction = ImeAction.Done,
    imeDone: (() -> Unit)? = null,
    singleLine: Boolean = true,
    maxLength: Int? = null,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    minHeight: Dp = 56.dp,
    textStyle: TextStyle? = null,
    textAlign: TextAlign? = null,
) {
    val p = LocalMusePalette.current
    val shape = RoundedCornerShape(18.dp)
    BasicTextField(
        value = value,
        onValueChange = { raw ->
            val limited = if (maxLength != null && raw.length > maxLength) raw.take(maxLength) else raw
            onValueChange(limited)
        },
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = minHeight)
            .clip(shape)
            .background(p.soft2)
            .border(1.5.dp, if (isError) p.red else p.line, shape)
            .padding(horizontal = 18.dp),
        enabled = enabled,
        singleLine = singleLine,
        textStyle = (textStyle ?: TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Medium)).copy(
            color = p.ink,
            textAlign = textAlign ?: TextAlign.Start,
        ),
        cursorBrush = SolidColor(p.ink),
        visualTransformation = visualTransformation,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onDone = { imeDone?.invoke() },
            onGo = { imeDone?.invoke() },
            onNext = { imeDone?.invoke() },
            onSearch = { imeDone?.invoke() },
            onSend = { imeDone?.invoke() },
        ),
        decorationBox = { inner ->
            Row(
                modifier = Modifier.fillMaxWidth().heightIn(min = minHeight),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (leadingIcon != null) Icon(leadingIcon, contentDescription = null, tint = p.faint, modifier = Modifier.size(20.dp))
                Box(Modifier.weight(1f), contentAlignment = if (textAlign == TextAlign.Center) Alignment.Center else Alignment.CenterStart) {
                    if (value.isEmpty()) {
                        Text(placeholder, color = p.faint, fontSize = 14.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
                trailing?.invoke()
            }
        },
    )
}

// ---------------------------------------------------------------------------
// Sheets / dialogs
// ---------------------------------------------------------------------------
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MuseSheet(
    onDismiss: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val p = LocalMusePalette.current
    val state = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = state,
        containerColor = p.sheet,
        contentColor = p.ink,
        shape = RoundedCornerShape(topStart = 30.dp, topEnd = 30.dp),
        tonalElevation = 0.dp,
        scrimColor = p.overlay,
        dragHandle = {
            Box(
                Modifier
                    .padding(top = 12.dp, bottom = 8.dp)
                    .size(width = 36.dp, height = 4.dp)
                    .background(p.line2, RoundedCornerShape(2.dp)),
            )
        },
        contentWindowInsets = { WindowInsets(0) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 4.dp, bottom = 20.dp),
            content = content,
        )
    }
}

@Composable
fun SheetOption(
    title: String,
    subtitle: String? = null,
    badge: (@Composable () -> Unit)? = null,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    destructive: Boolean = false,
) {
    val p = LocalMusePalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(if (destructive) p.redSoft else p.option)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = if (destructive) p.red else p.ink, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (subtitle != null) {
                Text(
                    subtitle,
                    color = if (destructive) p.red.copy(alpha = 0.75f) else p.sub,
                    fontSize = 12.5.sp,
                    modifier = Modifier.padding(top = 1.dp),
                )
            }
        }
        badge?.invoke()
    }
}

@Composable
fun ConfirmDialog(
    icon: ImageVector?,
    title: String,
    body: String,
    confirmText: String,
    cancelText: String,
    onConfirm: () -> Unit,
    onCancel: () -> Unit,
    destructive: Boolean = false,
    pending: Boolean = false,
) {
    val p = LocalMusePalette.current
    Dialog(
        onDismissRequest = { if (!pending) onCancel() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(Modifier.fillMaxSize().systemBarsPadding().padding(26.dp), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp))
                    .background(p.card)
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                if (icon != null) {
                    Box(
                        Modifier
                            .size(56.dp)
                            .background(if (destructive) p.redSoft else p.soft, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(icon, contentDescription = null, tint = if (destructive) p.red else p.ink, modifier = Modifier.size(26.dp))
                    }
                    Spacer(Modifier.height(16.dp))
                }
                Text(title, color = p.ink, fontWeight = FontWeight.Bold, fontSize = 20.sp, textAlign = TextAlign.Center)
                if (body.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(body, color = p.sub, fontSize = 13.5.sp, textAlign = TextAlign.Center, lineHeight = 19.sp)
                }
                Spacer(Modifier.height(20.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinePillButton(cancelText, onClick = onCancel, modifier = Modifier.weight(1f), enabled = !pending, height = 52.dp)
                    PillButton(
                        text = confirmText,
                        onClick = onConfirm,
                        modifier = Modifier.weight(1f),
                        height = 52.dp,
                        enabled = !pending,
                        loading = pending,
                        bg = if (destructive) p.red else p.navPill,
                        fg = if (destructive) Color.White else p.navPillFg,
                        fontSize = 14,
                    )
                }
            }
        }
    }
}

/** Global Undo pill (dark pill with action). Rendered at the Activity level so navigation keeps it. */
@Composable
fun UndoToastHost(offer: UndoOffer?, lang: Lang, onUndo: (Long) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalMusePalette.current
    AnimatedVisibility(
        visible = offer != null,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier,
    ) {
        val current = offer ?: return@AnimatedVisibility
        Row(
            modifier = Modifier
                .padding(horizontal = 20.dp)
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .clip(RoundedCornerShape(999.dp))
                .background(p.toastBg)
                .padding(start = 18.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = current.message.resolve(lang),
                color = p.toastFg,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { onUndo(current.id) }
                    .padding(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(if (lang == Lang.EN) "Undo" else "Urungkan", color = p.toastAction, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// ---------------------------------------------------------------------------
// Layout helpers
// ---------------------------------------------------------------------------
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier, trailing: (@Composable RowScope.() -> Unit)? = null) {
    val p = LocalMusePalette.current
    Row(
        modifier = modifier.fillMaxWidth().padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text.uppercase(),
            color = p.sub,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 0.6.sp,
            modifier = Modifier.weight(1f),
        )
        trailing?.invoke(this)
    }
}

@Composable
fun MuseCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    val p = LocalMusePalette.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(24.dp))
            .background(p.card),
        content = content,
    )
}

@Composable
fun SettingsRow(
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    val p = LocalMusePalette.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .alpha(if (enabled) 1f else 0.45f)
            .padding(horizontal = 18.dp, vertical = 9.dp)
            .heightIn(min = 34.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        leading?.invoke()
        Column(Modifier.weight(1f)) {
            Text(title, color = p.ink, fontWeight = FontWeight.SemiBold, fontSize = 14.5.sp)
            if (subtitle != null) {
                Text(subtitle, color = p.sub, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        trailing?.invoke()
    }
}

@Composable
fun RowDivider(modifier: Modifier = Modifier) {
    val p = LocalMusePalette.current
    Box(modifier.fillMaxWidth().padding(horizontal = 18.dp).height(1.dp).background(p.line))
}

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    body: String,
    modifier: Modifier = Modifier,
    action: (@Composable () -> Unit)? = null,
) {
    val p = LocalMusePalette.current
    Column(
        modifier = modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(72.dp).background(p.soft, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, contentDescription = null, tint = p.ink2, modifier = Modifier.size(30.dp))
        }
        Spacer(Modifier.height(16.dp))
        Text(title, color = p.ink, fontWeight = FontWeight.Bold, fontSize = 18.sp, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(body, color = p.sub, fontSize = 13.5.sp, textAlign = TextAlign.Center, lineHeight = 19.sp)
        if (action != null) {
            Spacer(Modifier.height(18.dp))
            action()
        }
    }
}

@Composable
fun LoadingBox(modifier: Modifier = Modifier) {
    val p = LocalMusePalette.current
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = p.ink, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
    }
}

@Suppress("unused")
@Composable
private fun UiTextPreview(ui: UiText, lang: Lang): String = ui.resolve(lang)

/** Circular back button with card background and hairline border (design header pattern). */
@Composable
fun BackCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    icon: ImageVector = Icons.AutoMirrored.Rounded.ArrowBack,
    enabled: Boolean = true,
) {
    val p = LocalMusePalette.current
    Box(
        modifier = modifier
            .size(42.dp)
            .clip(CircleShape)
            .background(p.card)
            .border(1.dp, p.line, CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .alpha(if (enabled) 1f else 0.4f),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = contentDescription, tint = p.ink, modifier = Modifier.size(20.dp))
    }
}
