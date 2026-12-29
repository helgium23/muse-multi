package id.musemulti.app.ui.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import id.musemulti.app.core.FileSizeFormatter
import id.musemulti.app.core.Lang
import id.musemulti.app.domain.lock.PinResult
import id.musemulti.app.notifications.NotificationPermission
import id.musemulti.app.ui.AppViewModel
import id.musemulti.app.ui.LocalAppContainer
import id.musemulti.app.ui.MuseStrings
import id.musemulti.app.ui.components.MuseCard
import id.musemulti.app.ui.components.MuseSheet
import id.musemulti.app.ui.components.MuseSwitch
import id.musemulti.app.ui.components.OutlinePillButton
import id.musemulti.app.ui.components.PillButton
import id.musemulti.app.ui.components.RowDivider
import id.musemulti.app.ui.components.SectionLabel
import id.musemulti.app.ui.components.SelectCircle
import id.musemulti.app.ui.components.SettingsRow
import id.musemulti.app.ui.lock.PinFlow
import id.musemulti.app.ui.lock.PinFlowDialog
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings
import id.musemulti.app.update.UpdateState
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(vm: AppViewModel, onManage: () -> Unit, onAbout: () -> Unit) {
    val container = LocalAppContainer.current
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    val context = LocalContext.current
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val updateState by vm.updateState.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val info = remember { container.appInfoProvider.get() }

    var langSheet by remember { mutableStateOf(false) }
    var autoLockSheet by remember { mutableStateOf(false) }
    var pinFlow by remember { mutableStateOf<PinFlow?>(null) }
    var clearingCache by remember { mutableStateOf(false) }
    var notificationsGranted by remember { mutableStateOf(NotificationPermission.isGranted(context)) }
    var batteryUnrestricted by remember { mutableStateOf(isIgnoringBatteryOptimizations(context)) }

    LifecycleResumeEffect(Unit) {
        notificationsGranted = NotificationPermission.isGranted(context)
        batteryUnrestricted = isIgnoringBatteryOptimizations(context)
        onPauseOrDispose { }
    }

    fun toggleNotifications(want: Boolean) {
        if (!want) {
            vm.setNotificationsEnabled(false)
            return
        }
        if (NotificationPermission.requiresRuntimeRequest(context)) {
            val activity = context as? id.musemulti.app.MainActivity
            if (activity != null) {
                activity.requestNotificationPermission { granted ->
                    if (granted) vm.setNotificationsEnabled(true) else vm.showToast(strings.notifPermissionDeniedToast)
                    notificationsGranted = NotificationPermission.isGranted(context)
                }
            } else {
                vm.showToast(strings.notifPermissionDeniedToast)
                notificationsGranted = NotificationPermission.isGranted(context)
            }
        } else if (!NotificationPermission.isGranted(context)) {
            openNotificationSettings(context)
            vm.showToast(strings.notifPermissionDeniedToast)
        } else {
            vm.setNotificationsEnabled(true)
        }
    }

    fun clearCache() {
        if (clearingCache) return
        clearingCache = true
        scope.launch {
            val res = container.clearCache.invoke()
            clearingCache = false
            val size = FileSizeFormatter.format(res.freedBytes, prefs.language)
            vm.showToast(strings.cacheCleared(size, partial = !res.webViewCacheCleared))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(p.bg)
            .statusBarsPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        Spacer(Modifier.height(10.dp))
        Text(
            text = strings.settingsTitle,
            color = p.ink,
            fontSize = 28.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-0.5).sp,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, bottom = 12.dp),
        )
        UpdateCard(
            state = updateState,
            strings = strings,
            lang = prefs.language,
            versionName = info.versionName,
            autoCheck = prefs.autoCheckUpdate,
            onCheck = { vm.checkUpdate() },
            onDownload = { vm.downloadUpdate() },
            onCancel = { vm.cancelDownload() },
            onInstall = { vm.installUpdate() },
            onLater = { vm.laterUpdate() },
            onRetry = { vm.retryUpdate() },
            onDismissError = { vm.resetUpdateError() },
        )

        Spacer(Modifier.height(16.dp))
        SectionLabel(strings.secAppearance, modifier = Modifier.padding(horizontal = 28.dp))
        Spacer(Modifier.height(8.dp))
        MuseCard(Modifier.padding(horizontal = 24.dp)) {
            SettingsRow(
                title = strings.rowCircles,
                subtitle = strings.rowCirclesSub,
                onClick = { vm.setShowCircles(!prefs.showCircles) },
                trailing = { MuseSwitch(checked = prefs.showCircles, onCheckedChange = { vm.setShowCircles(it) }) },
            )
            RowDivider()
            SettingsRow(
                title = strings.rowTheme,
                subtitle = strings.rowThemeSub,
                onClick = { vm.setDarkTheme(!prefs.darkTheme) },
                trailing = { MuseSwitch(checked = prefs.darkTheme, onCheckedChange = { vm.setDarkTheme(it) }) },
            )
            RowDivider()
            SettingsRow(
                title = strings.rowLang,
                subtitle = strings.rowLangSub,
                onClick = { langSheet = true },
                trailing = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(strings.langName, color = p.sub, fontSize = 13.sp)
                        Spacer(Modifier.width(4.dp))
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.faint, modifier = Modifier.size(20.dp))
                    }
                },
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionLabel(strings.secSecurity, modifier = Modifier.padding(horizontal = 28.dp))
        Spacer(Modifier.height(8.dp))
        MuseCard(Modifier.padding(horizontal = 24.dp)) {
            SettingsRow(
                title = strings.rowLock,
                subtitle = strings.rowLockSub,
                onClick = { pinFlow = if (prefs.appLockEnabled) PinFlow.DISABLE else PinFlow.ENABLE },
                trailing = {
                    MuseSwitch(
                        checked = prefs.appLockEnabled,
                        onCheckedChange = { want -> pinFlow = if (want) PinFlow.ENABLE else PinFlow.DISABLE },
                    )
                },
            )
            if (prefs.appLockEnabled) {
                RowDivider()
                SettingsRow(
                    title = strings.changePin,
                    subtitle = strings.rowChangePinSub,
                    onClick = { pinFlow = PinFlow.CHANGE },
                    trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.faint, modifier = Modifier.size(20.dp)) },
                )
            }
            RowDivider()
            SettingsRow(
                title = strings.rowAutoLock,
                subtitle = if (prefs.appLockEnabled) strings.autoLockSub(prefs.autoLockTimeoutSec) else strings.autoLockDisabledHint,
                enabled = prefs.appLockEnabled,
                onClick = { autoLockSheet = true },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.faint, modifier = Modifier.size(20.dp)) },
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionLabel(strings.notifSec, modifier = Modifier.padding(horizontal = 28.dp))
        Spacer(Modifier.height(8.dp))
        MuseCard(Modifier.padding(horizontal = 24.dp)) {
            SettingsRow(
                title = strings.notifRowTitle,
                subtitle = strings.notifRowSub,
                onClick = { toggleNotifications(!prefs.notificationsEnabled) },
                trailing = {
                    MuseSwitch(
                        checked = prefs.notificationsEnabled,
                        onCheckedChange = { want -> toggleNotifications(want) },
                    )
                },
            )
            if (!notificationsGranted) {
                RowDivider()
                SettingsRow(
                    title = strings.notifOpenSettings,
                    subtitle = strings.notifOpenSettingsSub,
                    onClick = { openNotificationSettings(context) },
                    trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.faint, modifier = Modifier.size(20.dp)) },
                )
            }
            if (prefs.notificationsEnabled) {
                RowDivider()
                SettingsRow(
                    title = strings.notifBatteryTitle,
                    subtitle = if (batteryUnrestricted) strings.notifBatterySubDone else strings.notifBatterySubLimited,
                    onClick = { openBatteryOptimizationSettings(context) },
                    trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.faint, modifier = Modifier.size(20.dp)) },
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionLabel(strings.secAccount, modifier = Modifier.padding(horizontal = 28.dp))
        Spacer(Modifier.height(8.dp))
        MuseCard(Modifier.padding(horizontal = 24.dp)) {
            SettingsRow(
                title = strings.rowManage,
                subtitle = strings.rowManageSub,
                onClick = onManage,
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.faint, modifier = Modifier.size(20.dp)) },
            )
            RowDivider()
            SettingsRow(
                title = if (clearingCache) strings.cacheClearing() else strings.rowCache,
                subtitle = strings.rowCacheSub,
                enabled = !clearingCache,
                onClick = { clearCache() },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.faint, modifier = Modifier.size(20.dp)) },
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionLabel(strings.secApp, modifier = Modifier.padding(horizontal = 28.dp))
        Spacer(Modifier.height(8.dp))
        MuseCard(Modifier.padding(horizontal = 24.dp)) {
            SettingsRow(
                title = strings.rowAutoCheck,
                subtitle = strings.rowAutoCheckSub,
                onClick = { vm.setAutoCheck(!prefs.autoCheckUpdate) },
                trailing = {
                    MuseSwitch(
                        checked = prefs.autoCheckUpdate,
                        onCheckedChange = { vm.setAutoCheck(it) },
                    )
                },
            )
            RowDivider()
            SettingsRow(
                title = strings.rowCheckUpdate,
                subtitle = when {
                    updateState is UpdateState.Checking -> strings.updateChecking
                    prefs.autoCheckUpdate -> strings.updateCheckSub
                    else -> strings.updateAutoOffSub
                },
                enabled = when (updateState) {
                    is UpdateState.Checking, is UpdateState.Downloading, is UpdateState.Verifying,
                    is UpdateState.ReadyToInstall, is UpdateState.AwaitingInstallPermission, is UpdateState.Installing -> false
                    else -> true
                },
                onClick = { vm.checkUpdate() },
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.faint, modifier = Modifier.size(20.dp)) },
            )
            RowDivider()
            SettingsRow(
                title = strings.rowAbout,
                subtitle = strings.rowAboutSub(info.versionName, info.versionCode),
                onClick = onAbout,
                trailing = { Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = p.faint, modifier = Modifier.size(20.dp)) },
            )
        }
        Spacer(Modifier.height(124.dp))
    }

    if (langSheet) {
        LanguageSheet(
            current = prefs.language,
            strings = strings,
            onSelect = { lang ->
                vm.setLanguage(lang)
                langSheet = false
            },
            onDismiss = { langSheet = false },
        )
    }
    if (autoLockSheet) {
        AutoLockSheet(
            current = prefs.autoLockTimeoutSec,
            strings = strings,
            onSelect = { sec ->
                vm.setAutoLock(sec)
                autoLockSheet = false
            },
            onDismiss = { autoLockSheet = false },
        )
    }
    val flow = pinFlow
    if (flow != null) {
        PinFlowDialog(
            flow = flow,
            onDismiss = { pinFlow = null },
            submitCurrent = { pin ->
                when (flow) {
                    PinFlow.ENABLE -> PinResult(success = true)
                    PinFlow.DISABLE, PinFlow.CHANGE -> container.lockManager.verifyPin(pin)
                }
            },
            submitNew = { newPin, currentPin ->
                when (flow) {
                    PinFlow.ENABLE -> container.lockManager.setEnabled(true, newPin)
                    PinFlow.DISABLE -> container.lockManager.setEnabled(false, null)
                    PinFlow.CHANGE -> container.lockManager.changePin(currentPin.orEmpty(), newPin)
                }
            },
            onDone = {
                pinFlow = null
                vm.showToast(
                    when (flow) {
                        PinFlow.ENABLE -> strings.lockOnToast
                        PinFlow.DISABLE -> strings.lockOffToast
                        PinFlow.CHANGE -> strings.lockChangedToast
                    },
                )
            },
        )
    }
}

@Composable
private fun UpdateCard(
    state: UpdateState,
    strings: MuseStrings,
    lang: Lang,
    versionName: String,
    autoCheck: Boolean,
    onCheck: () -> Unit,
    onDownload: () -> Unit,
    onCancel: () -> Unit,
    onInstall: () -> Unit,
    onLater: () -> Unit,
    onRetry: () -> Unit,
    onDismissError: () -> Unit,
) {
    val p = LocalMusePalette.current
    val visible = when (state) {
        is UpdateState.Available -> !state.hidden || state.mandatory
        else -> true
    }
    if (!visible) return
    val title: String
    var action: (@Composable () -> Unit)? = null
    var bottomLeft: String? = null
    var bottomRight: (@Composable () -> Unit)? = null
    var progress: Float? = null
    when (state) {
        is UpdateState.Idle -> {
            title = "Muse Multi $versionName"
            action = { UpdatePill(strings.rowCheckUpdate, null, onCheck) }
            bottomLeft = if (autoCheck) strings.updateCheckSub else strings.updateAutoCheckOff
        }
        is UpdateState.Checking -> {
            title = strings.updateChecking
            progress = 0f
        }
        is UpdateState.UpToDate -> {
            title = strings.updateUpToDate
        }
        is UpdateState.Available -> {
            title = strings.updateAvailableTitle(state.info.versionName)
            action = { UpdatePill(strings.download, Icons.Rounded.Download, onDownload) }
            val desc = state.info.changelog.firstOrNull()?.takeIf { it.isNotBlank() } ?: state.info.versionName
            val size = FileSizeFormatter.format(state.info.sizeBytes, lang)
            bottomLeft = if (state.mandatory) "$desc · $size · ${strings.updateMandatoryTag}" else "$desc · $size"
            if (!state.mandatory) {
                bottomRight = { UpdateTextButton(strings.later, onLater) }
            }
        }
        is UpdateState.Downloading -> {
            title = strings.updateDownloading(state.percent)
            progress = state.percent / 100f
            bottomLeft = FileSizeFormatter.format(state.bytesRead, lang) + " / " + FileSizeFormatter.format(state.totalBytes, lang)
            bottomRight = { UpdateTextButton(strings.cancel, onCancel) }
        }
        is UpdateState.Verifying -> {
            title = strings.updateVerifying
            progress = 1f
        }
        is UpdateState.ReadyToInstall -> {
            title = strings.updateReady(FileSizeFormatter.format(state.info.sizeBytes, lang))
            action = { UpdatePill(if (state.needsPermission) strings.openPermission else strings.updateInstall, null, onInstall) }
            bottomLeft = if (state.needsPermission) strings.updateAwaitingPermission else state.info.changelog.firstOrNull()
        }
        is UpdateState.AwaitingInstallPermission -> {
            title = strings.updateAwaitingPermission
            bottomLeft = strings.updateReady(FileSizeFormatter.format(state.info.sizeBytes, lang))
            bottomRight = { UpdateTextButton(strings.openPermission, onInstall) }
        }
        is UpdateState.Installing -> {
            title = strings.updateInstalling
        }
        is UpdateState.Failed -> {
            title = strings.updateError(state.stage.name, state.code.name)
            if (state.retryable) {
                action = { UpdatePill(strings.retry, null, onRetry) }
            }
            bottomRight = { UpdateTextButton(strings.close, onDismissError) }
        }
    }
    val cardShape = RoundedCornerShape(26.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .heightIn(min = 90.dp)
            .clip(cardShape)
            .background(Brush.linearGradient(listOf(p.updateGradStart, p.updateGradEnd)))
            .border(1.dp, p.updateEdge, cardShape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(6.dp).background(p.blue, CircleShape))
                    Spacer(Modifier.width(6.dp))
                    Text(
                        strings.updateEyebrow,
                        color = p.updateEyebrow,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.1.sp,
                    )
                }
                Spacer(Modifier.height(3.dp))
                Text(
                    text = title,
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.2).sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (action != null) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.padding(top = 2.dp)) { action!!() }
            }
        }
        val prog = progress
        if (prog != null) {
            Spacer(Modifier.height(8.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(Color.White.copy(alpha = 0.18f)),
            ) {
                Box(
                    Modifier
                        .fillMaxWidth(prog.coerceIn(0f, 1f))
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(p.blue),
                )
            }
        }
        if (bottomLeft != null || bottomRight != null) {
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = bottomLeft.orEmpty(),
                    color = p.updateSub,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (bottomRight != null) {
                    Spacer(Modifier.width(8.dp))
                    bottomRight!!()
                }
            }
        }
    }
}

@Composable
private fun UpdatePill(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(999.dp))
            .background(Color.White)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color(0xFF0A0A0B), modifier = Modifier.size(15.dp))
        }
        Text(text, color = Color(0xFF0A0A0B), fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun UpdateTextButton(text: String, onClick: () -> Unit) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.92f),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(999.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
    )
}

@Composable
private fun LanguageSheet(current: Lang, strings: MuseStrings, onSelect: (Lang) -> Unit, onDismiss: () -> Unit) {
    val p = LocalMusePalette.current
    MuseSheet(onDismiss = onDismiss) {
        Text(strings.langTitle, color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        Spacer(Modifier.height(4.dp))
        Text(strings.langSub, color = p.sub, fontSize = 12.5.sp, modifier = Modifier.padding(start = 4.dp))
        Spacer(Modifier.height(14.dp))
        SheetLanguageOption(strings.langIndonesian, selected = current == Lang.ID) { onSelect(Lang.ID) }
        Spacer(Modifier.height(10.dp))
        SheetLanguageOption(strings.langEnglish, selected = current == Lang.EN) { onSelect(Lang.EN) }
        Spacer(Modifier.height(14.dp))
        PillButton(text = strings.cancel, onClick = onDismiss, modifier = Modifier.fillMaxWidth(), height = 52.dp)
    }
}

@Composable
private fun SheetLanguageOption(label: String, selected: Boolean, onClick: () -> Unit) {
    val p = LocalMusePalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (selected) p.optionSel else p.option)
            .then(if (selected) Modifier.border(1.5.dp, p.optionSelEdge, RoundedCornerShape(18.dp)) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = p.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
        SelectCircle(selected = selected)
    }
}

@Composable
private fun AutoLockSheet(current: Int, strings: MuseStrings, onSelect: (Int) -> Unit, onDismiss: () -> Unit) {
    val p = LocalMusePalette.current
    val options = listOf(0, 60, 300, 900)
    MuseSheet(onDismiss = onDismiss) {
        Text(strings.rowAutoLock, color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 4.dp, top = 4.dp))
        Spacer(Modifier.height(4.dp))
        Text(strings.rowAutoLockSub, color = p.sub, fontSize = 12.5.sp, modifier = Modifier.padding(start = 4.dp))
        Spacer(Modifier.height(14.dp))
        options.forEachIndexed { index, sec ->
            if (index > 0) Spacer(Modifier.height(8.dp))
            SheetLanguageOption(strings.autoLockOption(sec), selected = current == sec) { onSelect(sec) }
        }
        Spacer(Modifier.height(14.dp))
        OutlinePillButton(text = strings.cancel, onClick = onDismiss, modifier = Modifier.fillMaxWidth(), height = 52.dp)
    }
}

@Suppress("unused")
@Composable
private fun SettingsLoading() {
    val p = LocalMusePalette.current
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = p.ink)
    }
}

private fun isIgnoringBatteryOptimizations(context: Context): Boolean = try {
    context.getSystemService(PowerManager::class.java)?.isIgnoringBatteryOptimizations(context.packageName) == true
} catch (_: Exception) {
    false
}

private fun openNotificationSettings(context: Context) {
    runCatching {
        val intent = if (Build.VERSION.SDK_INT >= 26) {
            Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
        } else {
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

private fun openBatteryOptimizationSettings(context: Context) {
    runCatching {
        val intent = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}
