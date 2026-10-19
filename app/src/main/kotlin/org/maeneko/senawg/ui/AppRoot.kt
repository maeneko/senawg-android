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
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.maeneko.senawg.ImportResult
import org.maeneko.senawg.core.routing.ANDROID_CAPABILITIES
import org.maeneko.senawg.core.routing.routingSummary
import org.maeneko.senawg.core.ma7.AppView
import org.maeneko.senawg.core.ma7.REPORT_LOGS_WINDOW_MS
import org.maeneko.senawg.core.sen.KeyBindings
import org.maeneko.senawg.core.sen.hasAccessToken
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
import org.maeneko.senawg.ui.components.UpdateUi
import org.maeneko.senawg.ui.components.previewOf
import org.maeneko.senawg.ui.screens.AppFacts
import org.maeneko.senawg.ui.screens.KeyScreen
import org.maeneko.senawg.ui.screens.ServerSheet
import org.maeneko.senawg.ui.screens.SettingsScreen
import org.maeneko.senawg.ui.screens.SettingsTab
import org.maeneko.senawg.ui.screens.SettingsTabs
import org.maeneko.senawg.ui.screens.TunnelsScreen
import org.maeneko.senawg.ui.screens.WelcomeScreen
import org.maeneko.senawg.ui.theme.SenTheme
import org.maeneko.senawg.ui.theme.sen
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
    val routingStale by vm.routingStale.collectAsStateWithLifecycle()
    val accounts by vm.accounts.collectAsStateWithLifecycle()
    val keyless by vm.keyless.collectAsStateWithLifecycle()
    val updateState by vm.update.collectAsStateWithLifecycle()
    val logEntries by vm.logs.collectAsStateWithLifecycle()
    val ctx = LocalContext.current

    var view by rememberSaveable { mutableStateOf(View.Tunnels) }
    var tab by rememberSaveable { mutableStateOf(SettingsTab.App) }
    var listOpen by rememberSaveable { mutableStateOf(false) }
    var adding by rememberSaveable { mutableStateOf(false) }
    var reporting by rememberSaveable { mutableStateOf(false) }
    var removingId by rememberSaveable { mutableStateOf<String?>(null) }
    var welcomeHold by remember { mutableStateOf(false) }
    var notificationsAsked by rememberSaveable { mutableStateOf(false) }
    var pendingConnect by rememberSaveable { mutableStateOf<String?>(null) }
    val snackbar = remember { SnackbarHostState() }
    var notificationsGranted by remember { mutableStateOf(notificationsAllowed(ctx)) }
    var batteryUnrestricted by remember { mutableStateOf(batteryUnrestricted(ctx)) }
    // The person may change it in the system's own screen and come back.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { batteryUnrestricted = batteryUnrestricted(ctx); notificationsGranted = notificationsAllowed(ctx); vm.poke() }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) { vm.messages.collect { snackbar.showSnackbar(it) } }
    // The uptime in «подключено 12 мин» only needs a clock while a tunnel is up.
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

    SenTheme(settings.theme, settings.dynamicColor) {
        if (app.tunnels.isEmpty() || welcomeHold) {
            WelcomeScreen(onImport = vm::import, onPeek = vm::peek, notices = notices, onDismissNotice = vm::dismissNotice, hold = { welcomeHold = it })
            return@SenTheme
        }
        val current = vm.current(app, settings)
        // A report goes from an account that has the access token.
        val reportLogins = accounts.filter(::hasAccessToken)
        BackHandler(enabled = view != View.Tunnels) { view = View.Tunnels }

        Scaffold(
            containerColor = MaterialTheme.colorScheme.surface,
            contentWindowInsets = WindowInsets(0, 0, 0, 0), // the header takes the status bar itself, so the sheet's dimming can cover it
            bottomBar = {
                NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                    val colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer, selectedTextColor = MaterialTheme.colorScheme.onSurface,
                        unselectedIconColor = MaterialTheme.sen.navText, unselectedTextColor = MaterialTheme.sen.navText,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    )
                    @Composable fun label(text: String, on: Boolean) =
                        Text(text, style = MaterialTheme.typography.labelSmall.copy(fontWeight = if (on) FontWeight.Medium else FontWeight.Normal))
                    NavigationBarItem(view == View.Tunnels, { view = View.Tunnels }, { SenIconImage(SenIcon.Tunnel, size = 24.dp) }, label = { label("Туннели", view == View.Tunnels) }, colors = colors)
                    if (keys.subscriptions.isNotEmpty()) {
                        NavigationBarItem(view == View.Key, { view = View.Key }, { SenIconImage(SenIcon.Key, size = 24.dp) }, label = { label("Ключ", view == View.Key) }, colors = colors)
                    }
                    if (accounts.isNotEmpty()) {
                        NavigationBarItem(view == View.Profile, { view = View.Profile }, { SenIconImage(SenIcon.User, size = 24.dp) }, label = { label("Профиль", view == View.Profile) }, colors = colors)
                    }
                    NavigationBarItem(view == View.Settings, { view = View.Settings }, { SenIconImage(SenIcon.Settings, size = 24.dp) }, label = { label("Настройки", view == View.Settings) }, colors = colors)
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
        ) { padding ->
            Column(Modifier.padding(padding).fillMaxSize()) {
                when (view) {
                    View.Tunnels -> if (current != null) TunnelsScreen(
                        tunnel = current, app = app, settings = settings, ping = ping, nowMs = nowMs, listOpen = listOpen,
                        onPower = { if (app.activeId == current.id) vm.disconnect() else requestConnect(current.id) },
                        onOpenList = { listOpen = true },
                        onPing = vm::checkPing,
                        header = { TopBar(view, appVersion(ctx), onAdd = { adding = true }) },
                        notices = notices, onDismissNotice = vm::dismissNotice,
                        onOpenView = { target ->
                            when (target) {
                                AppView.PROFILE -> if (accounts.isNotEmpty()) view = View.Profile
                                AppView.KEY -> if (keys.subscriptions.isNotEmpty()) view = View.Key
                                AppView.SETTINGS -> { tab = SettingsTab.App; view = View.Settings }
                            }
                        },
                        routing = routingSummary(settings.routing, ANDROID_CAPABILITIES).text, routingOn = routingSummary(settings.routing, ANDROID_CAPABILITIES).on,
                        onOpenRouting = { tab = SettingsTab.Network; view = View.Settings },
                        routingStale = routingStale, onReconnect = vm::reconnect,
                    )
                    View.Key -> {
                        TopBar(view, appVersion(ctx), onAdd = {})
                        val runningKey = app.tunnels.find { it.id == app.activeId }?.source?.subId
                        KeyScreen(
                            subscriptions = keys.subscriptions, runningSubIds = setOfNotNull(runningKey), nowMs = nowMs,
                            cached = vm::cachedDevices, load = vm::loadDevices, refresh = vm::refreshKey, unbind = vm::unbindKey,
                        )
                    }
                    View.Profile -> {
                        TopBar(view, appVersion(ctx), onAdd = {})
                        ProfileScreen(accounts, keyless, vm.profile, nowMs)
                    }
                    View.Settings -> {
                        TopBar(view, appVersion(ctx), onAdd = {})
                        SettingsTabs(tab, { tab = it }, Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp))
                        SettingsScreen(
                            tab = tab, settings = settings, keyDns = current?.dns.orEmpty(), logs = logs,
                            facts = AppFacts(
                                version = appVersion(ctx), engine = Mobile.version(), notificationsGranted = notificationsGranted,
                                canAskNotifications = Build.VERSION.SDK_INT >= 33, dynamicColorAvailable = Build.VERSION.SDK_INT >= 31, batteryUnrestricted = batteryUnrestricted,
                                strictPrivateDns = vm.strictPrivateDns(),
                            ),
                            onChange = vm::update, onClearLogs = vm::clearLogs,
                            onOpenVpnSettings = { ctx.startActivity(Intent(Settings.ACTION_VPN_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) },
                            onAskNotifications = { notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS) },
                            onAllowBackground = { allowBackground(ctx) },
                            onReport = if (reportLogins.isNotEmpty()) ({ reporting = true }) else null,
                            update = UpdateUi(
                                state = updateState, nowMs = nowMs, auto = settings.autoUpdate, onAuto = { on -> vm.update { it.copy(autoUpdate = on) } },
                                onCheck = vm::checkUpdate, onDownload = vm::downloadUpdate, onInstall = vm::installUpdate,
                            ),
                        )
                    }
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
        if (reporting && reportLogins.isNotEmpty()) {
            val since = System.currentTimeMillis() - REPORT_LOGS_WINDOW_MS
            ReportDialog(
                reportLogins, app.tunnels, current?.id, logEntries.count { it.ts >= since }, appVersion(ctx), vm.profile,
                onClose = { reporting = false },
            )
        }
        if (adding) AddServerDialog(onClose = { adding = false }, onAdd = vm::import, onPeek = vm::peek)
        app.tunnels.find { it.id == removingId }?.let { t ->
            RemoveDialog(t, onClose = { removingId = null }, onRemove = { removingId = null; vm.remove(t.id) })
        }
    }
}

/** Logo, the title (the app and its version on «Туннели», the section's name elsewhere) and, there, a plain «+». */
@Composable
private fun TopBar(view: View, version: String, onAdd: () -> Unit) {
    Row(Modifier.fillMaxWidth().statusBarsPadding().heightIn(min = 64.dp).padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.logo), null, Modifier.size(32.dp).clip(RoundedCornerShape(9.dp)))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).heightIn(min = 35.dp), verticalArrangement = Arrangement.Center) {
            Text(when (view) { View.Settings -> "Настройки"; View.Key -> "Ключ"; View.Profile -> "Профиль"; View.Tunnels -> "SenAWG" }, style = MaterialTheme.typography.titleSmall.copy(lineHeight = 20.sp))
            if (view == View.Tunnels) Text("v$version", style = MaterialTheme.typography.labelSmall.copy(lineHeight = 15.sp), color = MaterialTheme.sen.onSurfaceMuted)
        }
        if (view == View.Tunnels) SenIconButton(SenIcon.Plus, "Добавить сервер", onAdd, tint = MaterialTheme.colorScheme.primary)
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
            error?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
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
        Text("«${tunnel.name}» и его ключи будут удалены с этого телефона. Чтобы вернуть сервер, понадобится ссылка vpn:// снова.", style = MaterialTheme.typography.bodyMedium)
    }
}

private fun notificationsAllowed(ctx: android.content.Context) =
    Build.VERSION.SDK_INT < 33 || ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

private fun appVersion(ctx: android.content.Context): String =
    runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "?"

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
