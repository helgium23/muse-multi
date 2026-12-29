package id.musemulti.app.ui.lock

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import id.musemulti.app.domain.lock.PinResult
import id.musemulti.app.ui.MuseStrings
import id.musemulti.app.ui.components.OutlinePillButton
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun PinDots(length: Int, modifier: Modifier = Modifier, count: Int = 6) {
    val p = LocalMusePalette.current
    Row(modifier = modifier, horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
        repeat(count) { i ->
            val filled = i < length
            Box(
                modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(if (filled) p.ink else Color.Transparent)
                    .border(1.5.dp, if (filled) p.ink else p.dash, CircleShape),
            )
        }
    }
}

/** Numeric keypad used by the lock screen and PIN setup dialogs. */
@Composable
fun PinKeypad(
    enabled: Boolean,
    onDigit: (Char) -> Unit,
    onBackspace: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val rows = listOf(listOf('1', '2', '3'), listOf('4', '5', '6'), listOf('7', '8', '9'), listOf(null, '0', 'B'))
    Column(
        modifier = modifier.alpha(if (enabled) 1f else 0.4f),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for (row in rows) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                for (key in row) {
                    when (key) {
                        null -> Spacer(Modifier.size(64.dp))
                        'B' -> Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .clickable(enabled = enabled, onClick = onBackspace),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Backspace,
                                contentDescription = strings.backspace,
                                tint = p.ink2,
                                modifier = Modifier.size(24.dp),
                            )
                        }
                        else -> Box(
                            modifier = Modifier
                                .size(64.dp)
                                .clip(CircleShape)
                                .background(p.soft2)
                                .clickable(enabled = enabled) { onDigit(key) },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(key.toString(), color = p.ink, fontSize = 23.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
    }
}

enum class PinFlow { ENABLE, DISABLE, CHANGE }

private enum class PinStep { CURRENT, NEW, CONFIRM }

/**
 * Modal PIN flow for enabling (new + confirm), disabling (current PIN) and changing the PIN
 * (current → new → confirm). Verification + hashing go through [submitCurrent], [submitNew].
 */
@Composable
fun PinFlowDialog(
    flow: PinFlow,
    onDismiss: () -> Unit,
    submitCurrent: suspend (String) -> PinResult,
    submitNew: suspend (String, currentPin: String?) -> PinResult,
    onDone: () -> Unit,
) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val scope = rememberCoroutineScope()
    var step by remember {
        mutableStateOf(
            when (flow) {
                PinFlow.ENABLE -> PinStep.NEW
                PinFlow.DISABLE, PinFlow.CHANGE -> PinStep.CURRENT
            },
        )
    }
    var pin by remember { mutableStateOf("") }
    var firstPin by remember { mutableStateOf("") }
    var currentPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var lockoutMs by remember { mutableIntStateOf(0) }

    LaunchedEffect(lockoutMs) {
        if (lockoutMs > 0) {
            delay(1_000)
            lockoutMs = (lockoutMs - 1_000).coerceAtLeast(0)
        }
    }
    fun title(): String = when (step) {
        PinStep.CURRENT -> if (flow == PinFlow.DISABLE) strings.lockDisableTitle else strings.pinCurrentPrompt
        PinStep.NEW -> if (flow == PinFlow.ENABLE) strings.lockSetupTitle else strings.pinCreatePrompt
        PinStep.CONFIRM -> strings.pinConfirmPrompt
    }

    fun subtitle(): String? = when (step) {
        PinStep.CURRENT -> if (flow == PinFlow.DISABLE) strings.lockSetupNeedCurrent else null
        PinStep.NEW -> if (flow == PinFlow.ENABLE) strings.lockSetupSub else null
        PinStep.CONFIRM -> null
    }

    fun handleLockout(r: PinResult): Boolean {
        if (r.lockoutRemainingMs > 0) {
            lockoutMs = r.lockoutRemainingMs.toInt()
            error = null
            return true
        }
        return false
    }

    fun submit(value: String) {
        busy = true
        error = null
        scope.launch {
            when (step) {
                PinStep.CURRENT -> {
                    val r = submitCurrent(value)
                    if (r.success && flow == PinFlow.DISABLE) {
                        val r2 = submitNew(value, value)
                        busy = false
                        pin = ""
                        if (r2.success) onDone()
                        else if (!handleLockout(r2)) error = strings.pinOldWrong
                        return@launch
                    }
                    busy = false
                    pin = ""
                    when {
                        r.success -> {
                            currentPin = value
                            step = PinStep.NEW
                        }
                        handleLockout(r) -> Unit
                        else -> error = strings.pinOldWrong
                    }
                }
                PinStep.NEW -> {
                    firstPin = value
                    pin = ""
                    busy = false
                    step = PinStep.CONFIRM
                }
                PinStep.CONFIRM -> {
                    if (value != firstPin) {
                        busy = false
                        pin = ""
                        firstPin = ""
                        step = PinStep.NEW
                        error = strings.pinMismatch
                        return@launch
                    }
                    val r = submitNew(value, currentPin.takeIf { it.isNotEmpty() })
                    busy = false
                    pin = ""
                    if (r.success) {
                        onDone()
                    } else if (!handleLockout(r)) {
                        error = if (r.validationError) strings.pinInvalid else strings.pinOldWrong
                        if (flow == PinFlow.ENABLE) {
                            firstPin = ""
                            step = PinStep.NEW
                        }
                    }
                }
            }
        }
    }

    fun onDigit(d: Char) {
        if (busy || lockoutMs > 0) return
        if (error != null) error = null
        if (pin.length >= 6) return
        val next = pin + d
        pin = next
        if (next.length == 6) submit(next)
    }

    Dialog(
        onDismissRequest = { if (!busy) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(p.overlay)
                .systemBarsPadding()
                .padding(horizontal = 20.dp, vertical = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp))
                    .background(p.card)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 22.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(52.dp).clip(CircleShape).background(p.soft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, tint = p.ink, modifier = Modifier.size(24.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text(title(), color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                val sub = subtitle()
                if (sub != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(sub, color = p.sub, fontSize = 12.5.sp, lineHeight = 17.sp, textAlign = TextAlign.Center)
                }
                Spacer(Modifier.height(18.dp))
                PinDots(length = pin.length)
                Spacer(Modifier.height(10.dp))
                Box(Modifier.height(34.dp), contentAlignment = Alignment.Center) {
                    val err = when {
                        lockoutMs > 0 -> strings.lockoutText((lockoutMs + 999) / 1000)
                        else -> error
                    }
                    if (err != null) {
                        Text(err, color = if (lockoutMs > 0) p.amberRow else p.red, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    } else if (busy) {
                        Text(strings.responding, color = p.sub, fontSize = 12.5.sp)
                    }
                }
                PinKeypad(
                    enabled = !busy && lockoutMs == 0,
                    onDigit = { onDigit(it) },
                    onBackspace = {
                        if (!busy && lockoutMs == 0) {
                            if (error != null) error = null
                            pin = pin.dropLast(1)
                        }
                    },
                )
                Spacer(Modifier.height(14.dp))
                OutlinePillButton(
                    text = strings.cancel,
                    onClick = onDismiss,
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy,
                    height = 50.dp,
                )
            }
        }
    }
}

/** Full-screen lock overlay shown whenever [id.musemulti.app.domain.lock.LockState.Locked]. */
@Composable
fun LockScreen(
    strings: MuseStrings,
    verifyPin: suspend (String) -> PinResult,
    biometricAvailable: Boolean,
    onBiometricClick: () -> Unit,
    onUnlocked: () -> Unit,
) {
    val p = LocalMusePalette.current
    val scope = rememberCoroutineScope()
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var lockoutMs by remember { mutableIntStateOf(0) }

    LaunchedEffect(lockoutMs) {
        if (lockoutMs > 0) {
            delay(1_000)
            lockoutMs = (lockoutMs - 1_000).coerceAtLeast(0)
        }
    }

    fun submit(value: String) {
        busy = true
        error = null
        scope.launch {
            val r = verifyPin(value)
            busy = false
            pin = ""
            when {
                r.success -> onUnlocked()
                r.lockoutRemainingMs > 0 -> {
                    lockoutMs = r.lockoutRemainingMs.toInt()
                    error = null
                }
                r.validationError -> error = strings.pinInvalid
                else -> error = strings.wrongPin(r.attemptsLeft)
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .systemBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Spacer(Modifier.height(32.dp))
        Box(
            Modifier.size(72.dp).clip(CircleShape).background(p.soft),
            contentAlignment = Alignment.Center,
        ) {
            Icon(Icons.Rounded.Lock, contentDescription = null, tint = p.ink, modifier = Modifier.size(32.dp))
        }
        Spacer(Modifier.height(18.dp))
        Text(strings.lockTitle, color = p.ink, fontSize = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.4).sp)
        Spacer(Modifier.height(6.dp))
        Text(strings.pinPrompt, color = p.sub, fontSize = 13.5.sp)
        Spacer(Modifier.height(26.dp))
        PinDots(length = pin.length)
        Spacer(Modifier.height(12.dp))
        Box(Modifier.height(38.dp), contentAlignment = Alignment.Center) {
            val err = when {
                lockoutMs > 0 -> strings.lockoutText((lockoutMs + 999) / 1000)
                else -> error
            }
            if (err != null) {
                Text(err, color = if (lockoutMs > 0) p.amberRow else p.red, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
            }
        }
        PinKeypad(
            enabled = !busy && lockoutMs == 0,
            onDigit = { d ->
                if (busy || lockoutMs > 0 || pin.length >= 6) return@PinKeypad
                error = null
                val next = pin + d
                pin = next
                if (next.length == 6) submit(next)
            },
            onBackspace = {
                if (!busy && lockoutMs == 0) {
                    error = null
                    pin = pin.dropLast(1)
                }
            },
        )
        if (biometricAvailable) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = strings.useBiometric,
                color = p.blueDeep,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(enabled = !busy, onClick = onBiometricClick)
                    .padding(horizontal = 18.dp, vertical = 12.dp),
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}
