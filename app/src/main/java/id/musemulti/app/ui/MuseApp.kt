package id.musemulti.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.view.WindowCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import id.musemulti.app.core.AppResult
import id.musemulti.app.domain.LoginMode
import id.musemulti.app.domain.LoginTarget
import id.musemulti.app.domain.SessionState
import id.musemulti.app.domain.lock.LockState
import id.musemulti.app.domain.session
import id.musemulti.app.ui.chat.ChatScreen
import id.musemulti.app.ui.components.PillButton
import id.musemulti.app.ui.components.UndoToastHost
import id.musemulti.app.ui.group.CreateGroupScreen
import id.musemulti.app.ui.group.GroupDetailScreen
import id.musemulti.app.ui.group.PickAccountsScreen
import id.musemulti.app.ui.home.HomeCallbacks
import id.musemulti.app.ui.home.HomeScreen
import id.musemulti.app.ui.lock.LockScreen
import id.musemulti.app.ui.login.LoginScreen
import id.musemulti.app.ui.lock.PinFlow
import id.musemulti.app.ui.mark.MarkScreen
import id.musemulti.app.ui.misc.AboutScreen
import id.musemulti.app.ui.misc.GuideScreen
import id.musemulti.app.ui.misc.SearchScreen
import id.musemulti.app.ui.profile.CreateProfileScreen
import id.musemulti.app.ui.settings.SettingsScreen
import id.musemulti.app.ui.theme.LocalMusePalette
import id.musemulti.app.ui.theme.LocalStrings
import id.musemulti.app.ui.theme.MuseTheme
import id.musemulti.app.ui.theme.avatarGradient
import id.musemulti.app.update.UpdateState
import kotlinx.coroutines.launch

object Routes {
    const val HOME = "home"
    const val SETTINGS = "settings"
    const val SEARCH = "search"
    const val MARK = "mark"
    const val ABOUT = "about"
    const val GUIDE = "guide"
    const val CREATE_GROUP = "createGroup"
    const val CREATE_PROFILE = "createProfile/{target}"
    const val LOGIN = "login/{accountId}"
    const val CHAT = "chat/{accountId}"
    const val GROUP = "group/{groupId}"
    const val PICK_ACCOUNTS = "pickAccounts/{target}"

    fun createProfile(target: String) = "createProfile/$target"
    fun login(accountId: String) = "login/$accountId"
    fun chat(accountId: String) = "chat/$accountId"
    fun group(groupId: String) = "group/$groupId"
    fun pickAccounts(target: String) = "pickAccounts/$target"
}

@Composable
fun MuseApp(vm: AppViewModel, activity: FragmentActivity) {
    val container = vm.container
    val prefs by vm.prefs.collectAsStateWithLifecycle()
    val ready by vm.ready.collectAsStateWithLifecycle()
    val lockState by vm.lockState.collectAsStateWithLifecycle()
    val undoOffer by vm.undoOffer.collectAsStateWithLifecycle()
    val toast by vm.toast.collectAsStateWithLifecycle()
    val updateState by vm.updateState.collectAsStateWithLifecycle()
    val strings = remember(prefs.language) { MuseStrings(prefs.language) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    MuseTheme(darkTheme = prefs.darkTheme, strings = strings) {
        CompositionLocalProvider(LocalAppContainer provides container) {
            val p = LocalMusePalette.current
            val view = LocalView.current
            SideEffect {
                val controller = WindowCompat.getInsetsController(activity.window, view)
                controller.isAppearanceLightStatusBars = !prefs.darkTheme
                controller.isAppearanceLightNavigationBars = !prefs.darkTheme
            }

            val navController = rememberNavController()
            val backStack by navController.currentBackStackEntryAsState()
            val currentRoute = backStack?.destination?.route
            val showBottomBar = ready && (currentRoute == Routes.HOME || currentRoute == Routes.SETTINGS)
            var showAddSheet by remember { mutableStateOf(false) }
            val pendingChatAccountId by container.pendingChatAccountId.collectAsStateWithLifecycle()

            // Opens an account's full-screen Muse session; accounts that need a sign-in go through
            // the existing official login flow instead.
            fun openAccountById(accountId: String) {
                scope.launch {
                    val acc = runCatching { container.db.accountDao().getById(accountId) }.getOrNull() ?: return@launch
                    val route = if (acc.session() == SessionState.ACTIVE) Routes.chat(accountId) else Routes.login(accountId)
                    navController.navigate(route) { launchSingleTop = true }
                }
            }

            // Notification tap deep link (delivered through MainActivity's intent). The pending id
            // is cleared only after the lookup/navigation so this effect isn't cancelled mid-flight
            // by its own state change.
            LaunchedEffect(ready, pendingChatAccountId) {
                val id = pendingChatAccountId ?: return@LaunchedEffect
                if (!ready) return@LaunchedEffect
                val acc = runCatching { container.db.accountDao().getById(id) }.getOrNull()
                container.pendingChatAccountId.value = null
                if (acc == null) return@LaunchedEffect
                val route = if (acc.session() == SessionState.ACTIVE) Routes.chat(id) else Routes.login(id)
                navController.navigate(route) { launchSingleTop = true }
            }
            val biometricAvailable = remember {
                try {
                    androidx.biometric.BiometricManager.from(context)
                        .canAuthenticate(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
                        androidx.biometric.BiometricManager.BIOMETRIC_SUCCESS
                } catch (e: Exception) {
                    false
                }
            }

            // Mandatory update tracking (UpdateState.Available carries the mandatory flag).
            var mandatoryVersion by remember { mutableStateOf<String?>(null) }
            LaunchedEffect(updateState) {
                when (val st = updateState) {
                    is UpdateState.Available -> if (st.mandatory) mandatoryVersion = st.info.versionName
                    is UpdateState.Idle, is UpdateState.UpToDate -> mandatoryVersion = null
                    else -> Unit
                }
            }

            Box(Modifier.fillMaxSize().background(p.bg)) {
                if (!ready) {
                    SplashScreen()
                } else {
                    NavHost(navController = navController, startDestination = Routes.HOME) {
                        composable(Routes.HOME) {
                            HomeScreen(
                                HomeCallbacks(
                                    onOpenAccount = { openAccountById(it.id) },
                                    onOpenGroup = { navController.navigate(Routes.group(it.id)) },
                                    onAdd = { showAddSheet = true },
                                    onSearch = { navController.navigate(Routes.SEARCH) },
                                    onCreateGroup = {
                                        container.groupDraft.clear()
                                        navController.navigate(Routes.CREATE_GROUP)
                                    },
                                    onMark = { navController.navigate(Routes.MARK) },
                                    onToast = { vm.showToast(it) },
                                ),
                            )
                        }
                        composable(Routes.SETTINGS) {
                            SettingsScreen(
                                vm = vm,
                                onManage = { navController.navigate(Routes.MARK) },
                                onAbout = { navController.navigate(Routes.ABOUT) },
                            )
                        }
                        composable(Routes.SEARCH) {
                            SearchScreen(
                                onBack = { navController.popBackStack() },
                                onOpenAccount = { openAccountById(it.id) },
                                onOpenGroup = { navController.navigate(Routes.group(it.id)) },
                            )
                        }
                        composable(Routes.MARK) {
                            MarkScreen(
                                onBack = { navController.popBackStack() },
                                onExitToHome = { navController.popBackStack(Routes.HOME, false) },
                                onCreateGroup = {
                                    container.groupDraft.clear()
                                    navController.navigate(Routes.CREATE_GROUP)
                                },
                                showToast = { vm.showToast(it) },
                            )
                        }
                        composable(Routes.ABOUT) {
                            AboutScreen(onBack = { navController.popBackStack() })
                        }
                        composable(Routes.GUIDE) {
                            GuideScreen(onBack = { navController.popBackStack() })
                        }
                        composable(Routes.CREATE_GROUP) {
                            CreateGroupScreen(
                                onBack = { navController.popBackStack() },
                                onOpenPick = { navController.navigate(Routes.pickAccounts("draft")) },
                                onOpenCreateProfile = { navController.navigate(Routes.createProfile("draft")) },
                                onOpenLogin = {
                                    scope.launch {
                                        when (val res = container.beginQuickLogin.invoke()) {
                                            is AppResult.Success -> navController.navigate(Routes.login(res.value.accountId))
                                            is AppResult.Failure -> vm.showToast(strings.errStartLoginFailed)
                                        }
                                    }
                                },
                                onCreated = { navController.popBackStack(Routes.HOME, false) },
                            )
                        }
                        composable(Routes.PICK_ACCOUNTS) { entry ->
                            val target = entry.arguments?.getString("target").orEmpty()
                            PickAccountsScreen(
                                target = target,
                                appStrings = strings,
                                onBack = { navController.popBackStack() },
                                onDone = { navController.popBackStack() },
                                showToast = { vm.showToast(it) },
                            )
                        }
                        composable(Routes.CREATE_PROFILE) { entry ->
                            val target = entry.arguments?.getString("target").orEmpty()
                            CreateProfileScreen(
                                target = target,
                                onBack = { navController.popBackStack() },
                                onCreated = { id -> navController.navigate(Routes.login(id)) },
                            )
                        }
                        composable(Routes.GROUP) { entry ->
                            val groupId = entry.arguments?.getString("groupId").orEmpty()
                            GroupDetailScreen(
                                groupId = groupId,
                                onBack = { navController.popBackStack() },
                                onOpenAccount = { openAccountById(it.id) },
                                onPickExisting = { gid -> navController.navigate(Routes.pickAccounts("g:$gid")) },
                                onCreateNew = { gid -> navController.navigate(Routes.createProfile("g:$gid")) },
                                showToast = { vm.showToast(it) },
                            )
                        }
                        composable(Routes.LOGIN) { entry ->
                            val accountId = entry.arguments?.getString("accountId").orEmpty()
                            LoginScreen(
                                accountId = accountId,
                                onClosed = {
                                    if (!navController.popBackStack()) {
                                        navController.popBackStack(Routes.HOME, false)
                                    }
                                },
                                onCompleted = { result, target, mode ->
                                    when {
                                        mode == LoginMode.RELOGIN -> {
                                            if (!navController.popBackStack()) navController.popBackStack(Routes.HOME, false)
                                        }
                                        target is LoginTarget.GroupDraft -> {
                                            container.groupDraft.add(accountId)
                                            if (!navController.popBackStack(Routes.CREATE_GROUP, false)) {
                                                navController.popBackStack(Routes.HOME, false)
                                            }
                                        }
                                        target is LoginTarget.ExistingGroup -> {
                                            if (!navController.popBackStack(Routes.group(target.groupId), false)) {
                                                navController.popBackStack(Routes.HOME, false)
                                            }
                                        }
                                        else -> {
                                            navController.popBackStack(Routes.HOME, false)
                                        }
                                    }
                                },
                            )
                        }
                        composable(Routes.CHAT) { entry ->
                            val accountId = entry.arguments?.getString("accountId").orEmpty()
                            ChatScreen(
                                accountId = accountId,
                                onBack = { navController.popBackStack() },
                            )
                        }
                    }
                }

                // Bottom navigation (Home + Add Account + Settings) for main tabs.
                if (showBottomBar) {
                    MuseBottomBar(
                        activeRoute = currentRoute,
                        onHome = {
                            if (currentRoute != Routes.HOME) {
                                navController.navigate(Routes.HOME) {
                                    popUpTo(Routes.HOME) { inclusive = false }
                                    launchSingleTop = true
                                }
                            }
                        },
                        onAdd = { showAddSheet = true },
                        onSettings = {
                            if (currentRoute != Routes.SETTINGS) {
                                navController.navigate(Routes.SETTINGS) { launchSingleTop = true }
                            }
                        },
                        modifier = Modifier.align(Alignment.BottomCenter),
                    )
                }

                // Global feedback: Undo pill (5 s) takes priority over transient toasts.
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(bottom = if (showBottomBar) 88.dp else 16.dp),
                ) {
                    val offer = undoOffer
                    if (offer != null) {
                        UndoToastHost(
                            offer = offer,
                            lang = prefs.language,
                            onUndo = { id -> vm.undo(id) },
                        )
                    } else {
                        val t = toast
                        if (t != null) {
                            TransientToast(text = t.text)
                        }
                    }
                }
            }

            if (showAddSheet) {
                AddAccountSheet(
                    onDismiss = { showAddSheet = false },
                    onQuickLogin = {
                        showAddSheet = false
                        scope.launch {
                            when (val res = container.beginQuickLogin.invoke()) {
                                is AppResult.Success -> navController.navigate(Routes.login(res.value.accountId))
                                is AppResult.Failure -> vm.showToast(strings.errStartLoginFailed)
                            }
                        }
                    },
                    onCreateProfile = {
                        showAddSheet = false
                        navController.navigate(Routes.createProfile("home"))
                    },
                    onCreateGroup = {
                        showAddSheet = false
                        container.groupDraft.clear()
                        navController.navigate(Routes.CREATE_GROUP)
                    },
                    onGuide = {
                        showAddSheet = false
                        navController.navigate(Routes.GUIDE)
                    },
                )
            }

            // Mandatory update sheet (not dismissible).
            val mv = mandatoryVersion
            if (mv != null) {
                val st = updateState
                // The required-update sheet is hidden while a download/verification/installer launch
                // is in progress (progress stays on the Settings card) and returns if it fails or
                // once the verified APK is ready to install.
                val active = when (st) {
                    is UpdateState.Available -> st.mandatory
                    is UpdateState.ReadyToInstall, is UpdateState.AwaitingInstallPermission, is UpdateState.Failed -> true
                    else -> false
                }
                if (active) {
                    MandatoryUpdateDialog(
                        versionName = mv,
                        state = st,
                        strings = strings,
                        onUpdate = {
                            when (st) {
                                is UpdateState.Available -> vm.downloadUpdate()
                                is UpdateState.ReadyToInstall, is UpdateState.AwaitingInstallPermission -> vm.installUpdate()
                                is UpdateState.Failed -> vm.retryUpdate()
                                else -> Unit
                            }
                        },
                        onDismissError = { vm.resetUpdateError() },
                    )
                }
            }

            // Lock overlay: composed last so its dialog window sits above every other dialog/sheet.
            if (lockState == LockState.Locked) {
                Dialog(
                    onDismissRequest = {},
                    properties = DialogProperties(
                        usePlatformDefaultWidth = false,
                        dismissOnBackPress = false,
                        dismissOnClickOutside = false,
                        decorFitsSystemWindows = false,
                    ),
                ) {
                    Box(Modifier.fillMaxSize().background(p.bg)) {
                        LockScreen(
                            strings = strings,
                            verifyPin = { pin -> vm.verifyPin(pin) },
                            biometricAvailable = biometricAvailable,
                            onBiometricClick = {
                                showBiometricPrompt(
                                    activity = activity,
                                    title = strings.biometricTitle,
                                    subtitle = strings.biometricSubtitle,
                                    cancelText = strings.cancel,
                                ) { ok -> vm.onBiometricResult(ok) }
                            },
                            onUnlocked = {},
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SplashScreen() {
    val p = LocalMusePalette.current
    Column(
        modifier = Modifier.fillMaxSize().background(p.bg),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            modifier = Modifier
                .size(76.dp)
                .clip(RoundedCornerShape(24.dp))
                .background(Brush.linearGradient(avatarGradient(id.musemulti.app.core.AvatarKey.INDIGO))),
            contentAlignment = Alignment.Center,
        ) {
            Text("M", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(18.dp))
        CircularProgressIndicator(color = p.ink, strokeWidth = 2.5.dp, modifier = Modifier.size(24.dp))
    }
}

@Composable
private fun MuseBottomBar(
    activeRoute: String?,
    onHome: () -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val p = LocalMusePalette.current
    val strings = LocalStrings.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(p.bg)
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onHome),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (activeRoute == Routes.HOME) Icons.Rounded.Home else Icons.Outlined.Home,
                    contentDescription = strings.homeTitle,
                    tint = if (activeRoute == Routes.HOME) p.ink else p.sub,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
        PillButton(
            text = strings.addAccount,
            onClick = onAdd,
            leadingIcon = Icons.Rounded.Add,
            height = 56.dp,
            modifier = Modifier.widthIn(min = 196.dp),
        )
        Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onSettings),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Tune,
                    contentDescription = strings.settingsTitle,
                    tint = if (activeRoute == Routes.SETTINGS) p.ink else p.sub,
                    modifier = Modifier.size(26.dp),
                )
            }
        }
    }
}

@Composable
private fun TransientToast(text: String) {
    val p = LocalMusePalette.current
    Box(Modifier.fillMaxWidth().padding(horizontal = 20.dp), contentAlignment = Alignment.Center) {
        Text(
            text = text,
            color = p.toastFg,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            modifier = Modifier
                .clip(RoundedCornerShape(999.dp))
                .background(p.toastBg)
                .padding(horizontal = 18.dp, vertical = 13.dp),
        )
    }
}

@Composable
private fun MandatoryUpdateDialog(
    versionName: String,
    state: UpdateState,
    strings: MuseStrings,
    onUpdate: () -> Unit,
    onDismissError: () -> Unit,
) {
    val p = LocalMusePalette.current
    Dialog(
        onDismissRequest = {},
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().background(p.overlay).systemBarsPadding().padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(30.dp))
                    .background(p.card)
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(
                    Modifier.size(56.dp).clip(CircleShape).background(p.blueSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, tint = p.blue, modifier = Modifier.size(26.dp))
                }
                Spacer(Modifier.height(14.dp))
                Text(strings.mandatoryUpdateTitle, color = p.ink, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
                Spacer(Modifier.height(8.dp))
                Text(strings.mandatoryUpdateBody(versionName), color = p.sub, fontSize = 13.5.sp, lineHeight = 19.sp, textAlign = TextAlign.Center)
                Spacer(Modifier.height(12.dp))
                val status: String? = when (state) {
                    is UpdateState.Downloading -> strings.updateDownloading(state.percent)
                    is UpdateState.Verifying -> strings.updateVerifying
                    is UpdateState.ReadyToInstall -> strings.updateReady(id.musemulti.app.core.FileSizeFormatter.format(state.info.sizeBytes, strings.lang))
                    is UpdateState.AwaitingInstallPermission -> strings.updateAwaitingPermission
                    is UpdateState.Installing -> strings.updateInstalling
                    is UpdateState.Failed -> strings.updateError(state.stage.name, state.code.name)
                    else -> null
                }
                if (status != null) {
                    Text(status, color = p.ink2, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center)
                    Spacer(Modifier.height(8.dp))
                }
                if (state is UpdateState.Downloading) {
                    val prog = (state.percent / 100f).coerceIn(0f, 1f)
                    Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(3.dp)).background(p.soft)) {
                        Box(Modifier.fillMaxWidth(prog).height(5.dp).clip(RoundedCornerShape(3.dp)).background(p.ink))
                    }
                    Spacer(Modifier.height(14.dp))
                }
                when (state) {
                    is UpdateState.Installing, is UpdateState.Verifying -> {
                        CircularProgressIndicator(color = p.ink, strokeWidth = 2.5.dp, modifier = Modifier.size(24.dp))
                    }
                    is UpdateState.Downloading -> Unit
                    else -> {
                        // A non-retryable failure (e.g. no installer activity) has no meaningful
                        // retry; let the user close the required-update sheet instead of looping.
                        val nonRetryableFailure = state is UpdateState.Failed && !state.retryable
                        PillButton(
                            text = when (state) {
                                is UpdateState.Failed -> if (state.retryable) strings.retry else strings.close
                                is UpdateState.ReadyToInstall -> if (state.needsPermission) strings.openPermission else strings.updateInstall
                                is UpdateState.AwaitingInstallPermission -> strings.openPermission
                                else -> strings.updateNow
                            },
                            onClick = if (nonRetryableFailure) onDismissError else onUpdate,
                            modifier = Modifier.fillMaxWidth(),
                            height = 52.dp,
                        )
                    }
                }
            }
        }
    }
}

private fun showBiometricPrompt(
    activity: FragmentActivity,
    title: String,
    subtitle: String,
    cancelText: String,
    onResult: (Boolean) -> Unit,
) {
    try {
        val executor = androidx.core.content.ContextCompat.getMainExecutor(activity)
        val prompt = androidx.biometric.BiometricPrompt(
            activity,
            executor,
            object : androidx.biometric.BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: androidx.biometric.BiometricPrompt.AuthenticationResult) {
                    onResult(true)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onResult(false)
                }

                override fun onAuthenticationFailed() {
                    // A single non-matching attempt: the prompt stays open for another try.
                }
            },
        )
        val info = androidx.biometric.BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK)
            .setNegativeButtonText(cancelText)
            .setConfirmationRequired(false)
            .build()
        prompt.authenticate(info)
    } catch (e: Exception) {
        onResult(false)
    }
}

@Suppress("unused")
private fun unusedPinFlow(): PinFlow = PinFlow.ENABLE

@Suppress("unused")
private fun unusedNav(nav: NavHostController): NavHostController = nav
