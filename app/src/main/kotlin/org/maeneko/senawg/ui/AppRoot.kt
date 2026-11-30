package org.maeneko.senawg.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maeneko.senawg.ImportResult
import org.maeneko.senawg.MainActivity
import org.maeneko.senawg.core.errors.splitErrorCode
import org.maeneko.senawg.core.routing.ANDROID_CAPABILITIES
import org.maeneko.senawg.core.routing.routingChip
import org.maeneko.senawg.ui.RoutingConfigState
import org.maeneko.senawg.ui.chipSummary
import org.maeneko.senawg.ui.screens.RoutingConfigScreen
import org.maeneko.senawg.core.ma7.AppNotice
import org.maeneko.senawg.core.ma7.AppView
import org.maeneko.senawg.core.ma7.Priority
import org.maeneko.senawg.core.ma7.Tone
import org.maeneko.senawg.core.ma7.REPORT_LOGS_WINDOW_MS
import org.maeneko.senawg.core.sen.KeyBindings
import org.maeneko.senawg.core.sen.hasAccessToken
import org.maeneko.senawg.core.update.UpdateState
import org.maeneko.senawg.ui.components.ErrorText
import org.maeneko.senawg.ui.components.LocalLogoScope
import org.maeneko.senawg.ui.components.copyToClipboard
import org.maeneko.senawg.ui.components.hopsOnTaps
import org.maeneko.senawg.ui.components.sharedLogo
import org.maeneko.senawg.ui.screens.ProfileScreen
import org.maeneko.senawg.ui.screens.ReportDialog
import org.maeneko.senawg.ui.components.BAR_MS
import org.maeneko.senawg.R
import org.maeneko.senawg.core.config.Tunnel
import org.maeneko.senawg.ui.components.BtnVariant
import org.maeneko.senawg.ui.components.ImportPreview
import org.maeneko.senawg.ui.components.KeyField
import org.maeneko.senawg.ui.components.SenButton
import org.maeneko.senawg.ui.components.SenDialog
import org.maeneko.senawg.ui.components.SenIcon
import org.maeneko.senawg.ui.components.SenIconButton
import org.maeneko.senawg.ui.components.SenIconImage
import org.maeneko.senawg.ui.components.SenBottomBar
import org.maeneko.senawg.ui.components.LocalNavInset
import org.maeneko.senawg.ui.components.NavHeight
import org.maeneko.senawg.core.settings.InterfaceMode
import org.maeneko.senawg.ui.components.UpdateUi
import org.maeneko.senawg.ui.components.previewOf
import org.maeneko.senawg.ui.screens.AppFacts
import org.maeneko.senawg.ui.screens.KeyScreen
import org.maeneko.senawg.ui.screens.RoutingSheet
import org.maeneko.senawg.ui.screens.ServerSheet
import org.maeneko.senawg.ui.screens.SettingsScreen
import org.maeneko.senawg.ui.screens.SettingsTab
import org.maeneko.senawg.ui.screens.SettingsTabs
import org.maeneko.senawg.ui.components.LocalPageScrolled
import androidx.compose.animation.core.tween
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.togetherWith
import org.maeneko.senawg.ui.components.PageTop
import org.maeneko.senawg.ui.screens.TunnelsScreen
import org.maeneko.senawg.ui.screens.WelcomeScreen
import org.maeneko.senawg.ui.theme.LocalNavSkin
import org.maeneko.senawg.ui.theme.PillShape
import org.maeneko.senawg.ui.theme.SenMotion
import org.maeneko.senawg.ui.theme.SenTheme
import org.maeneko.senawg.ui.theme.screenMargin
import org.maeneko.senawg.ui.theme.sen
import org.maeneko.senawg.ui.wallpaper.WallpaperLayer
import org.maeneko.senawg.ui.wallpaper.rememberWallpaperBitmap
import org.maeneko.senawg.ui.wallpaper.rememberWallpaperPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import androidx.compose.ui.graphics.Color
import java.io.File
import org.maeneko.senawg.mobile.Mobile

private enum class View { Tunnels, Key, Profile, Settings }

@Composable
fun AppRoot(vm: AppViewModel) {
    val app by vm.state.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val ping by vm.ping.collectAsStateWithLifecycle()
    val logs by vm.logs.collectAsStateWithLifecycle()
    val keys by vm.keys.collectAsStateWithLifecycle()
    val notices by vm.notices.collectAsStateWithLifecycle()
    // A key file that did not read is news the app itself brings: without the key the tab is hidden, and a hidden tab
    // explains nothing. The line goes away once the file reads or is written again.
    val keyProblem by vm.storeProblems.collectAsStateWithLifecycle()
    val shownNotices = remember(notices, keyProblem) {
        val lost = keyProblem.firstOrNull { it.what == "ключи" }
        if (lost == null) notices else notices + AppNotice(
            id = "store-${lost.name}",
            tone = Tone.WARN,
            priority = Priority.HIGH,
            title = "Ключ не прочитан — добавьте его заново",
            text = "Файл ${lost.name} не читается; копия сохранена как ${lost.kept ?: lost.name + ".bad"}. Нажмите «+» в шапке.",
        )
    }
    val routingStale by vm.routingStale.collectAsStateWithLifecycle()
    val tunnelLocked by vm.tunnelLocked.collectAsStateWithLifecycle()
    val routingAuto by vm.autoReconnecting.collectAsStateWithLifecycle()
    val routingProfiles by vm.routingProfiles.collectAsStateWithLifecycle()
    val routingUnread by vm.routingUnread.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val keyless by vm.keyless.collectAsStateWithLifecycle()
    val updateState by vm.update.collectAsStateWithLifecycle()
    val logEntries by vm.logs.collectAsStateWithLifecycle()
    val wallpaper by vm.wallpaper.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val wallpaperFile = remember(wallpaper.img) { wallpaper.img?.let { File(ctx.filesDir, "wallpapers/$it") } }
    val wallpaperBitmap = rememberWallpaperBitmap(wallpaperFile)
    val wallpaperPalette = rememberWallpaperPalette(wallpaperBitmap)

    var view by rememberSaveable { mutableStateOf(View.Tunnels) }
    val openRequest by vm.pendingOpen.collectAsStateWithLifecycle()
    // A tapped notification asks for «Профиль». Spent once: the request is cleared even where there is no account to show.
    LaunchedEffect(openRequest, accounts) {
        val target = openRequest ?: return@LaunchedEffect
        if (target == MainActivity.OPEN_PROFILE && accounts.isNotEmpty()) view = View.Profile
        vm.consumeOpen()
    }
    var tab by rememberSaveable { mutableStateOf(SettingsTab.App) }
    var listOpen by rememberSaveable { mutableStateOf(false) }
    var routingOpen by rememberSaveable { mutableStateOf(false) }
    var routingConfigOpen by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var reporting by rememberSaveable { mutableStateOf(false) }
    var removingId by rememberSaveable { mutableStateOf<String?>(null) }
    var welcomeHold by remember { mutableStateOf(false) }
    var updateAnswered by rememberSaveable { mutableStateOf<String?>(null) }
    var notificationsAsked by rememberSaveable { mutableStateOf(false) }
    var pendingConnect by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    // Eight quick taps on «О SenAWG» (a longer pause starts the count over): the bread note; eight more show it again.
    var breadTaps by remember { mutableIntStateOf(0) }
    val aboutTaps = remember { intArrayOf(0) }
    val aboutLastTap = remember { longArrayOf(0L) }
    fun aboutTapped() {
        val now = android.os.SystemClock.uptimeMillis()
        aboutTaps[0] = if (now - aboutLastTap[0] <= BREAD_TAP_GAP_MS) aboutTaps[0] + 1 else 1
        aboutLastTap[0] = now
        if (aboutTaps[0] < BREAD_TAPS) return
        aboutTaps[0] = 0
        breadTaps++
    }
    var breadShown by remember { mutableStateOf(false) }
    LaunchedEffect(breadTaps) { if (breadTaps == 0) return@LaunchedEffect; breadShown = true; delay(BREAD_MS); breadShown = false }
    var notificationsGranted by remember { mutableStateOf(notificationsAllowed(ctx)) }
    var batteryUnrestricted by remember { mutableStateOf(batteryUnrestricted(ctx)) }
    var alwaysOn by remember { mutableStateOf(systemAlwaysOn(ctx)) }
    // The person may change it in the system's own screen and come back.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        batteryUnrestricted = batteryUnrestricted(ctx)
        alwaysOn = systemAlwaysOn(ctx)
        notificationsGranted = notificationsAllowed(ctx)
        vm.poke()
        vm.keysOnResume()
    }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        vm.messages.collect {
            // The code of an error is the snackbar's action: a tap copies it, as on the error lines of the screens.
            val (code, text) = splitErrorCode(it)
            if (snackbar.showSnackbar(text, actionLabel = code?.id) == SnackbarResult.ActionPerformed && code != null) {
                copyToClipboard(ctx, "Код ошибки", code.id)
            }
        }
    }
    // The uptime in «12 мин» only needs a clock while a tunnel is up.
    // The last key unbound (or revoked): nothing left to show on its tab.
    // Only the accounts a key still names keep their cached profile; a new one is fetched in the background.
    LaunchedEffect(accounts) { vm.profile.accounts.sync(accounts); if (accounts.isEmpty() && view == View.Profile) view = View.Tunnels }
    LaunchedEffect(keys.subscriptions.isEmpty()) { if (keys.subscriptions.isEmpty() && view == View.Key) view = View.Tunnels }
    LaunchedEffect(app.activeId) { while (app.activeId != null) { nowMs = System.currentTimeMillis(); delay(1000) } }

    // The system's consent to run a VPN (shown once per install), then the connect it was asked for.
    val vpnConsent = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        val id = pendingConnect
        pendingConnect = null
        if (r.resultCode == Activity.RESULT_OK && id != null) vm.connect(id)
    }
    fun continueConnect() {
        val id = pendingConnect ?: return
        val consent = VpnService.prepare(ctx)
        if (consent == null) { pendingConnect = null; vm.connect(id) } else vpnConsent.launch(consent)
    }
    val notificationPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        notificationsGranted = granted
        continueConnect() // refusing notifications never blocks the VPN: its notice is only hidden
    }
    fun requestConnect(id: String) {
        pendingConnect = id
        if (Build.VERSION.SDK_INT >= 33 && !notificationsGranted && !notificationsAsked) {
            notificationsAsked = true
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            continueConnect()
        }
    }

    val pageScrolled = remember { mutableStateOf(false) }
    // The header gives its height to the page while the finger goes up, and takes it back while the finger comes down: the
    // scroll passes through this connection first, so the page itself does not move while the bar slides away — the same
    // trade a Material collapsing bar makes, one number instead of a behaviour object.
    val barFull = with(LocalDensity.current) { TopBarBody.toPx() }
    val barVisible = remember { mutableFloatStateOf(barFull) }
    val barScroll = remember(barFull) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val dy = available.y
                if (dy == 0f) return Offset.Zero
                val next = (barVisible.floatValue + dy).coerceIn(0f, barFull)
                val consumed = next - barVisible.floatValue
                barVisible.floatValue = next
                return Offset(0f, consumed)
            }
        }
    }
    val hazeState = remember { HazeState() }
    val scope = rememberCoroutineScope()
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { vm.importWallpaper(uri) }
    }
    SenTheme(settings.theme, settings.dynamicColor, wallpaper, wallpaperPalette, settings.interfaceMode) {
        val welcome = app.tunnels.isEmpty() || welcomeHold
        // The strip rides over the pages (as the desktop's does), so they keep its height free at their foot. Below the
        // strip lies the system's bar, which each page would otherwise also have to make room for.
        val systemFoot = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
        val navInset = (if (settings.interfaceMode == InterfaceMode.LEGACY) 80.dp else NavHeight) + systemFoot
        Box(Modifier.fillMaxSize()) {
        // One surface holds the picture and the pages: the bar blurs whatever of it stands behind the strip, not just
        // the wallpaper — a list sliding out from under the bar is what makes the frost read as glass.
        Box(Modifier.fillMaxSize().hazeSource(hazeState)) {
        WallpaperLayer(wallpaper, wallpaperBitmap, online = app.activeId != null)
        CompositionLocalProvider(LocalNavInset provides navInset) {
        SharedTransitionLayout {
            CompositionLocalProvider(LocalLogoScope provides this) {
                // The first key in: the greeting lets go, the logo flies to the header's corner, and the application comes in around it.
                AnimatedContent(
                    welcome,
                    // Both screens are half see-through while they cross: the window's light background must not show between them.
                    // With a wallpaper the layer itself shows through instead, so the second surface does not stack on the scaffold's.
                    Modifier.background(if (wallpaper.hasImage) Color.Transparent else MaterialTheme.colorScheme.surface),
                    transitionSpec = { fadeIn(tween(APP_IN_MS, APP_IN_DELAY_MS)) togetherWith fadeOut(tween(WELCOME_OUT_MS)) using null },
                    label = "app",
                ) { welcomeShown ->
                    if (welcomeShown) {
                        WelcomeScreen(
                            intro = !settings.welcomed, here = welcome, version = appVersion(ctx), onWelcomed = { vm.update { it.copy(welcomed = true) } },
                            onImport = vm::import, onPeek = vm::peek, notices = shownNotices, onDismissNotice = vm::dismissNotice, hold = { welcomeHold = it },
                        )
                        return@AnimatedContent
                    }
                val current = vm.current(app, settings)
                // A report goes from an account that has the access token.
                val reportLogins = accounts.filter(::hasAccessToken)
                BackHandler(enabled = view != View.Tunnels) { view = View.Tunnels }

                Scaffold(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0), // the header takes the status bar itself, so the sheet's dimming can cover it
                    // The navigator is not a bar under the pages but a strip over them (see below): the pages run under
                    // it and keep the last line clear themselves.
                    snackbarHost = {
                        // Above the strip, not behind it.
                        Column(Modifier.padding(bottom = navInset)) {
                        SnackbarHost(snackbar)
                        // Comes up softly a few dp as it fades in, and settles down out of sight the same way.
                        AnimatedVisibility(
                            breadShown,
                            enter = fadeIn(tween(BREAD_IN_MS, easing = SenMotion.EmphasizedDecelerate)) + slideInVertically(tween(BREAD_IN_MS, easing = SenMotion.EmphasizedDecelerate)) { it / 3 } +
                                scaleIn(tween(BREAD_IN_MS, easing = SenMotion.EmphasizedDecelerate), initialScale = 0.94f),
                            exit = fadeOut(tween(BREAD_OUT_MS, easing = SenMotion.EmphasizedAccelerate)) + slideOutVertically(tween(BREAD_OUT_MS, easing = SenMotion.EmphasizedAccelerate)) { it / 4 },
                        ) {
                            Surface(Modifier.padding(bottom = 16.dp), shape = PillShape, color = MaterialTheme.sen.okBg, contentColor = MaterialTheme.sen.okFg, shadowElevation = 4.dp) {
                                Text("Хлебушек старается для вас :З", Modifier.padding(horizontal = 18.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.sen.okFg)
                            }
                        }
                        }
                    },
                ) { padding ->
                    // A page always opens with its header in place.
                    LaunchedEffect(view, tab) { barVisible.floatValue = barFull }
                    androidx.compose.runtime.CompositionLocalProvider(LocalPageScrolled provides pageScrolled) {
                    Column(Modifier.padding(padding).fillMaxSize().nestedScroll(barScroll)) {
                        // One header for every section, so its title can roll from one to the next as the desktop's does.
                        // In «Настройки» the hairline goes under the tabs, which are that page's own (so they come and go with it, and no page jumps when they do).
                        PageTop(line = view != View.Settings) { TopBar(view, appVersion(ctx), logoHere = !welcome, bodyHeight = with(LocalDensity.current) { barVisible.floatValue.toDp() }, onAdd = { adding = true }) }
                        // The page changes in the same beat as the title above it (one goes out, the next comes in), so the two never
                        // disagree on screen: a title of one section over the page of another.
                        androidx.compose.animation.AnimatedContent(
                            view, Modifier.weight(1f).fillMaxWidth(),
                            transitionSpec = {
                                // The sections cut rather than dissolve: the page lands whole on the frame the tap is made,
                                // so nothing washes over the old one and the header and the page never tell two stories.
                                androidx.compose.animation.EnterTransition.None togetherWith
                                    androidx.compose.animation.ExitTransition.None using
                                    SizeTransform(clip = false) { _, _ -> androidx.compose.animation.core.snap() }
                            },
                            label = "page",
                        ) { shown -> Column(Modifier.fillMaxSize()) {
                        when (shown) {
                            View.Tunnels -> if (current != null) TunnelsScreen(
                                tunnel = current, app = app, settings = settings, ping = ping, nowMs = nowMs, listOpen = listOpen,
                                onPower = { if (app.activeId == current.id) vm.disconnect() else requestConnect(current.id) },
                                onOpenList = { listOpen = true },
                                onPing = vm::checkPing,
                                notices = shownNotices, onDismissNotice = vm::dismissNotice,
                                onOpenView = { target ->
                                    when (target) {
                                        AppView.PROFILE -> if (accounts.isNotEmpty()) view = View.Profile
                                        AppView.KEY -> if (keys.subscriptions.isNotEmpty()) view = View.Key
                                        AppView.SETTINGS -> { tab = SettingsTab.App; view = View.Settings }
                                    }
                                },
                                routing = chipSummary(settings.routing, settings.activeRoutingSet, ANDROID_CAPABILITIES).text,
                                routingOn = chipSummary(settings.routing, settings.activeRoutingSet, ANDROID_CAPABILITIES).on,
                                onOpenRouting = { routingOpen = true },
                                routingStale = routingStale, routingAuto = routingAuto, onReconnect = vm::reconnect,
                                update = updateState,
                                onUpdate = {
                                    when (updateState) {
                                        is UpdateState.Ready -> vm.installUpdate()
                                        is UpdateState.Available, is UpdateState.Paused -> vm.downloadUpdate()
                                        else -> { tab = SettingsTab.App; view = View.Settings }
                                    }
                                },
                            )
                            View.Key -> {
                                val runningKey = app.tunnels.find { it.id == app.activeId }?.source?.subId
                                KeyScreen(
                                    subscriptions = keys.subscriptions, runningSubIds = setOfNotNull(runningKey), nowMs = nowMs, units = settings.units,
                                    cached = vm::cachedDevices, load = vm::loadDevices, refresh = vm::refreshKey, unbind = vm::unbindKey,
                                )
                            }
                            View.Profile -> {
                                ProfileScreen(accounts, keyless, vm.profile, nowMs)
                            }
                            View.Settings -> {
                                // In the modern interface the sections ride the bottom navigator (see bottomBar);
                                // the top row of tabs lives in the legacy one alone, as on the desktop.
                                if (settings.interfaceMode == InterfaceMode.LEGACY) {
                                    PageTop { SettingsTabs(tab, { tab = it }, Modifier.padding(start = screenMargin(), end = screenMargin(), bottom = 8.dp)) }
                                }
                                // Another tab cuts, as the sections do: the page lands whole on the tap, so the strip
                                // and the page under it never show two tabs at once. No holder wraps it either — a
                                // holder keeps the leaving tab composed for a frame, and the two pages would ghost
                                // through each other on the cut.
                                // Keyed by the tab: the holder is gone, so without a key the one scroll state would
                                // follow every tab and a section could open halfway down. A new key per tab gives each
                                // its own state again — still no frame of cross-over.
                                androidx.compose.runtime.key(tab) {
                                    SettingsScreen(
                                        tab = tab, settings = settings, keyDns = current?.dns.orEmpty(), logs = logs,
                                        facts = AppFacts(
                                            version = appVersion(ctx), engine = Mobile.version(), notificationsGranted = notificationsGranted,
                                            canAskNotifications = Build.VERSION.SDK_INT >= 33, dynamicColorAvailable = Build.VERSION.SDK_INT >= 31, batteryUnrestricted = batteryUnrestricted,
                                            alwaysOn = alwaysOn.first, lockdown = alwaysOn.second,
                                        ),
                                        onChange = vm::update, onClearLogs = vm::clearLogs,
                                        onOpenVpnSettings = { ctx.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                                        // Asked once in the system's dialog; once refused, only its settings can change it.
                                        onAskNotifications = {
                                            if (!notificationsGranted && !notificationsAsked) { notificationsAsked = true; notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) } else openNotificationSettings(ctx)
                                        },
                                        onAllowBackground = { allowBackground(ctx) },
                                        onReport = if (reportLogins.isNotEmpty()) ({ reporting = true }) else null,
                                        update = UpdateUi(
                                            state = updateState, nowMs = nowMs, auto = settings.autoUpdate, onAuto = { on -> vm.update { it.copy(autoUpdate = on) } },
                                            onCheck = vm::checkUpdate, onDownload = vm::downloadUpdate, onPause = vm::pauseUpdate, onInstall = vm::installUpdate,
                                        ),
                                        onAbout = ::aboutTapped,
                                        wallpaper = wallpaper,
                                        onChangeWallpaper = vm::updateWallpaper,
                                        onPickWallpaper = { wallpaperPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                        onClearWallpaper = vm::clearWallpaper,
                                    )
                                }
                            }
                        }
                        } }
                    }
                    }
                }

                if (listOpen) {
                    ServerSheet(
                        app, keys.subscriptions, current?.id,
                        onPick = { id -> vm.pick(id); if (app.activeId == null) listOpen = false },
                        onAdd = { listOpen = false; adding = true },
                        onRemove = { removingId = it.id },
                        onDismiss = { listOpen = false },
                    )
                }
                if (routingOpen) {
                    val setName = settings.activeRoutingSet
                    RoutingSheet(
                        settings.routing, vm::updateRouting, vm.strictPrivateDns(),
                        locked = tunnelLocked,
                        activeSet = setName,
                        // The set's own rules, read where «Конфигурация» reads them: a set deleted meanwhile has nothing to say.
                        activeSetSummary = setName?.let { name -> routingProfiles.firstOrNull { it.name.equals(name, ignoreCase = true) } }
                            ?.let { defaultRulesSummary(it.routing) },
                        onDismiss = { routingOpen = false },
                        onOpenConfig = { routingConfigOpen = true },
                    )
                }
                if (routingConfigOpen) {
                    RoutingConfigScreen(
                        settings = settings,
                        profiles = routingProfiles,
                        locked = tunnelLocked,
                        rulesUnread = routingUnread,
                        state = vm.routingConfig,
                        onClose = { routingConfigOpen = false },
                        onApplyProfile = vm::applyRoutingSet,
                        onApplyDefault = vm::applyDefaultRouting,
                        onDeleteProfile = vm::deleteRoutingSet,
                        onSaveForm = { form -> vm.saveRoutingSet(form.original, form.name, form.routing(form.name)) },
                        onApplyRouting = { routing -> vm.applyRouting(routing, null) },
                    )
                }
                if (reporting && reportLogins.isNotEmpty()) {
                    val since = System.currentTimeMillis() - REPORT_LOGS_WINDOW_MS
                    ReportDialog(
                        reportLogins, app.tunnels, current?.id, logEntries.count { it.ts >= since }, appVersion(ctx), vm.profile,
                        onClose = { reporting = false },
                    )
                }
                // A downloaded update is asked about once per version and launch; «Позже» leaves it on the card in «Настройки».
                val ready = (updateState as? UpdateState.Ready)?.takeIf { it.message == null }
                if (ready != null && ready.version != updateAnswered) {
                    SenDialog(
                        title = "Обновить SenAWG?",
                        onClose = { updateAnswered = ready.version },
                        actions = {
                            SenButton("Позже", { updateAnswered = ready.version }, variant = BtnVariant.Tonal)
                            SenButton("Обновить", { updateAnswered = ready.version; vm.installUpdate() }, icon = SenIcon.Up)
                        },
                    ) {
                        Text(
                            "Загружена версия ${ready.version}. SenAWG перезапустится, а VPN, если он включён, поднимется сам.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                }
                if (adding) AddServerDialog(onClose = { adding = false }, onAdd = vm::import, onPeek = vm::peek)
                app.tunnels.find { it.id == removingId }?.let { t ->
                    RemoveDialog(t, onClose = { removingId = null }, onRemove = { removingId = null; vm.remove(t.id) })
                }
                }
            }
        }
        }
        }
        // The strip floats over the pages, as the desktop's does, so what slides out from under it is what the frost
        // softens. It comes in with the application rather than with the greeting.
        AnimatedVisibility(
            visible = !welcome,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(APP_IN_MS, APP_IN_DELAY_MS)),
            exit = fadeOut(tween(WELCOME_OUT_MS)),
        ) {
            val frostOn = settings.navBlurOn && settings.navBlur > 0
            if (settings.interfaceMode == InterfaceMode.LEGACY) {
                LegacyNavBar(view, keys.subscriptions.isNotEmpty(), accounts.isNotEmpty()) { target ->
                    if (target == View.Settings) tab = SettingsTab.App
                    view = target
                }
            } else {
                val stops = buildList {
                    add(Triple(View.Tunnels, SenIcon.Home, "Главная"))
                    if (keys.subscriptions.isNotEmpty()) add(Triple(View.Key, SenIcon.Key, "Ключ"))
                    if (accounts.isNotEmpty()) add(Triple(View.Profile, SenIcon.User, "Профиль"))
                }
                val tabIcons = listOf(SenIcon.Settings, SenIcon.Sliders, SenIcon.Globe, SenIcon.Question)
                SenBottomBar(
                    stops = stops.map { it.second to it.third },
                    selectedStop = stops.indexOfFirst { it.first == view },
                    onStop = { view = stops[it].first },
                    // The gear opens the sections from the top: settings are entered afresh each time, not where
                    // the last visit left off, so the same tap always lands on the same page.
                    onSettings = { tab = SettingsTab.App; view = View.Settings },
                    settingsOpen = view == View.Settings,
                    settingsTabs = SettingsTab.entries.mapIndexed { i, t -> tabIcons[i] to t.label },
                    selectedTab = tab.ordinal,
                    onTab = { tab = SettingsTab.entries[it] },
                    onBack = { view = View.Tunnels },
                    haze = hazeState,
                    blurRadius = settings.navBlur,
                    frostOn = frostOn,
                )
            }
        }
        }
    }
}

/** A change of section: the M3 fade-through beat — the old page clears, then the new one settles. */
private const val PAGE_OUT_MS = SenMotion.Short2
private const val PAGE_IN_MS = SenMotion.Medium1

/** Into the application after the first key: the greeting goes quickly, the application gathers while the logo lands. */
private const val WELCOME_OUT_MS = SenMotion.Short4
private const val BREAD_MS = 2500L
private const val BREAD_TAPS = 8
private const val BREAD_TAP_GAP_MS = 700L
private const val BREAD_IN_MS = SenMotion.Medium4
private const val BREAD_OUT_MS = SenMotion.Medium2
private const val APP_IN_DELAY_MS = SenMotion.Short2
private const val APP_IN_MS = SenMotion.Long2

/** The title rolls as one strip: the old line and the new one move together, at the same pace. */
/** The header's own height (56 dp of content and its paddings): what the bar gives back to the page when it goes away. */
private val TopBarBody = 66.dp

private const val TITLE_ROLL_MS = SenMotion.Medium2
private val TitleRoll = SenMotion.Emphasized

/** Logo, the title (the app and its version on «Туннели», the section's name elsewhere) and, there, a plain «+». */
@Composable
private fun TopBar(view: View, version: String, logoHere: Boolean, bodyHeight: Dp, onAdd: () -> Unit) {
    Column(Modifier.fillMaxWidth().statusBarsPadding()) {
    // The body keeps its full height and is anchored to the bottom of a box that shrinks: the title travels up and is cut
    // by the top edge, so it looks like the bar itself going away, not like its insides being squeezed.
    Box(Modifier.fillMaxWidth().height(bodyHeight).clipToBounds()) {
    Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(TopBarBody).padding(start = screenMargin(), end = screenMargin(), top = 2.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.logo), null, Modifier.sharedLogo(logoHere).size(32.dp).hopsOnTaps().clip(RoundedCornerShape(9.dp)))
        Spacer(Modifier.width(12.dp))
        // On a change of section the title rolls: the old one goes up out of its line as the new one comes up into it, like a drum turning,
        // so the two never lie over each other; opening the app just stands there. Both lines of the application's title fit the height, so nothing below moves.
        androidx.compose.animation.AnimatedContent(
            view, Modifier.weight(1f).height(35.dp).clipToBounds(),
            transitionSpec = {
                // The two lines turn like a drum: the old one goes up out of its line as the new one comes up into it, and
                // the box clips them, so they never lie over each other. No fade — the names are short, and a cross-fade
                // of two words reads as a smear instead of a turn. The leaving line also thins out as it goes: the one
                // coming up is already there at full weight, and two equally solid words in a 35 dp box look crowded.
                (androidx.compose.animation.slideInVertically(animationSpec = tween(TITLE_ROLL_MS, easing = TitleRoll)) { h -> h } togetherWith
                    (androidx.compose.animation.slideOutVertically(animationSpec = tween(TITLE_ROLL_MS, easing = TitleRoll)) { h -> -h } +
                        androidx.compose.animation.fadeOut(animationSpec = tween(TITLE_ROLL_MS, easing = TitleRoll)))) using
                    SizeTransform(clip = false) { _, _ -> androidx.compose.animation.core.snap() }
            },
            contentAlignment = Alignment.CenterStart,
            label = "brand",
        ) { shown ->
            // With a picture behind them the title and its version lie bare on it, so they take the backdrop's ink too.
            val skin = LocalNavSkin.current
            val ink = if (skin.bare) skin.strong else Color.Unspecified
            val muted = if (skin.bare) skin.text else MaterialTheme.sen.onSurfaceMuted
            // The whole line, whatever the title: a title box the size of its words is centred in the line while the two swap, and jumps.
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center) {
                Text(when (shown) { View.Settings -> "Настройки"; View.Key -> "Ключ"; View.Profile -> "Профиль"; View.Tunnels -> "SenAWG" }, style = MaterialTheme.typography.titleSmall.copy(lineHeight = 20.sp), color = ink)
                if (shown == View.Tunnels) Text("v$version-android", style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp), color = muted)
            }
        }
        // Its place is kept on every section: were the title's line to widen as it fades, the title would jump sideways mid-roll.
        Box(Modifier.size(48.dp)) {
            androidx.compose.animation.AnimatedVisibility(view == View.Tunnels, enter = androidx.compose.animation.EnterTransition.None, exit = androidx.compose.animation.ExitTransition.None) {
                SenIconButton(SenIcon.Plus, "Добавить сервер", onAdd, tint = MaterialTheme.colorScheme.primary)
            }
        }
    }
    }
    }
}

/** The 0.9.0 bar (the «Легаси» interface): every stop a pill over its own icon, the label under it, all in a row. */
@Composable
private fun LegacyNavBar(view: View, hasKey: Boolean, hasProfile: Boolean, onSelect: (View) -> Unit) {
    // The old bar is solid: with a picture behind, the translucent surface let the cards read through the icons.
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 1f)) {
        val colors = NavigationBarItemDefaults.colors(
            selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer, selectedTextColor = MaterialTheme.colorScheme.onSurface,
            unselectedIconColor = MaterialTheme.sen.navText, unselectedTextColor = MaterialTheme.sen.navText,
            indicatorColor = MaterialTheme.colorScheme.primaryContainer,
        )
        @Composable fun stop(v: View, icon: SenIcon, text: String) {
            NavigationBarItem(
                selected = view == v,
                onClick = { onSelect(v) },
                icon = { SenIconImage(icon, size = 24.dp) },
                label = { Text(text, style = MaterialTheme.typography.labelMedium) },
                colors = colors,
            )
        }
        stop(View.Tunnels, SenIcon.Home, "Главная")
        if (hasKey) stop(View.Key, SenIcon.Key, "Ключ")
        if (hasProfile) stop(View.Profile, SenIcon.User, "Профиль")
        stop(View.Settings, SenIcon.Settings, "Настройки")
    }
}

@Composable
private fun AddServerDialog(onClose: () -> Unit, onAdd: suspend (String, String?) -> ImportResult, onPeek: suspend (String) -> KeyBindings?) {
    val scope = rememberCoroutineScope()
    var link by rememberSaveable { mutableStateOf("") }
    var fileName by rememberSaveable { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var saving by remember { mutableStateOf(false) }
    var registered by remember { mutableStateOf<KeyBindings?>(null) }
    val valid = remember(link, fileName) { previewOf(link, fileName)?.valid == true }
    SenDialog(
        title = "Добавить сервер",
        onClose = onClose,
        actions = {
            SenButton("Отмена", onClose, variant = BtnVariant.Tonal, enabled = !saving)
            SenButton(if (saving) "Добавляю…" else "Добавить", {
                saving = true
                error = null
                scope.launch {
                    when (val r = onAdd(link, fileName)) {
                        is ImportResult.Ok -> {
                            // A master key took a slot: let the bar be seen growing before the window goes.
                            if (r.bindings != null) { registered = r.bindings; delay(BAR_MS) }
                            onClose()
                        }
                        is ImportResult.Failed -> { error = r.error; saving = false }
                    }
                }
            }, icon = SenIcon.Plus, enabled = valid && !saving)
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KeyField(link, { link = it; error = null }, fileName, { fileName = it }, locked = saving, peek = onPeek, registered = registered)
            error?.let { ErrorText(it) }
        }
    }
}

@Composable
private fun RemoveDialog(tunnel: Tunnel, onClose: () -> Unit, onRemove: () -> Unit) {
    SenDialog(
        title = "Удалить сервер?",
        onClose = onClose,
        actions = {
            SenButton("Отмена", onClose, variant = BtnVariant.Tonal)
            SenButton("Удалить", onRemove, variant = BtnVariant.Danger, icon = SenIcon.Trash)
        },
    ) {
        Text("«${tunnel.name}» и его ключи будут удалены с этого телефона. Чтобы вернуть сервер, понадобится ссылка vpn://.", style = MaterialTheme.typography.bodyMedium)
    }
}

private fun notificationsAllowed(ctx: android.content.Context) =
    Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun appVersion(ctx: android.content.Context): String =
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"

/** Whether SenAWG is the system's always-on VPN, and whether the system blocks connections without it; null where the system does not say. */
private fun systemAlwaysOn(ctx: android.content.Context): Pair<Boolean?, Boolean?> = runCatching {
    val cr = ctx.contentResolver
    val app = Settings.Secure.getString(cr, "always_on_vpn_app")
    val lock = Settings.Secure.getInt(cr, "always_on_vpn_lockdown", 0) != 0
    (app == ctx.packageName) to (app == ctx.packageName && lock)
}.getOrDefault(null to null)

private fun batteryUnrestricted(ctx: android.content.Context) =
    ctx.getSystemService(android.os.PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

/** The system's own question «Разрешить работу без ограничений?»; the list of apps when a phone does not have it. */
@android.annotation.SuppressLint("BatteryLife")
private fun allowBackground(ctx: android.content.Context) {
    val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, android.net.Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    try {
        ctx.startActivity(ask)
    } catch (_: Exception) {
        ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

private fun openNotificationSettings(ctx: android.content.Context) {
    ctx.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}
