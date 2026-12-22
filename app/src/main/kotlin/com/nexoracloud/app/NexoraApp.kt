package com.nexoracloud.app

import android.Manifest
import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import android.content.pm.PackageManager
import com.nexoracloud.app.transfer.UploadRequest
import com.nexoracloud.app.ui.components.CosmicDestinationSheet
import com.nexoracloud.app.ui.components.CosmicTransferMode
import com.nexoracloud.app.ui.components.GlassSurface
import com.nexoracloud.app.ui.components.pressable
import com.nexoracloud.app.data.backup.AutoBackup
import com.nexoracloud.app.ui.screens.ActivityScreen
import com.nexoracloud.app.ui.screens.BackupScreen
import com.nexoracloud.app.ui.screens.DuplicatesScreen
import com.nexoracloud.app.ui.screens.GeneralScreen
import com.nexoracloud.app.ui.screens.SourcesScreen
import com.nexoracloud.app.ui.screens.StorageScreen
import com.nexoracloud.app.ui.screens.TrashScreen
import com.nexoracloud.app.ui.components.EmptyState
import com.nexoracloud.app.ui.components.MeshBackground as LockBackdrop
import com.nexoracloud.app.util.authenticate
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import android.provider.MediaStore
import androidx.activity.result.IntentSenderRequest
import kotlinx.coroutines.launch
import com.nexoracloud.app.ui.screens.ChannelsScreen
import com.nexoracloud.app.ui.screens.CloudScreen
import com.nexoracloud.app.ui.screens.TelegramLoginScreen
import com.nexoracloud.app.ui.screens.TransfersScreen
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nexoracloud.app.data.CloudGalleryStore
import com.nexoracloud.app.data.CloudMediaItem
import com.nexoracloud.app.data.FeatureSwitches
import com.nexoracloud.app.data.GallerySource
import com.nexoracloud.app.data.MediaItem
import com.nexoracloud.app.data.NexoraViewModel
import com.nexoracloud.app.data.SettingsStore
import com.nexoracloud.app.data.hasMediaAccess
import com.nexoracloud.app.data.index.SmartGalleryIndexer
import com.nexoracloud.app.data.mediaPermissions
import com.nexoracloud.app.data.sync.CrossCloudSyncEngine
import com.nexoracloud.app.data.sync.SyncedFileEntry
import com.nexoracloud.app.ui.components.FloatingNav
import com.nexoracloud.app.ui.components.GlassTopBar
import com.nexoracloud.app.ui.components.MeshBackground
import com.nexoracloud.app.ui.components.SafeDeleteSheet
import com.nexoracloud.app.ui.components.Tab
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.draw.blur
import com.nexoracloud.app.ui.orbit.CosmicOrbitOverlay
import com.nexoracloud.app.ui.orbit.StorageDestination
import com.nexoracloud.app.ui.orbit.cosmicThemeFromTokens
import com.nexoracloud.app.ui.orbit.rememberCosmicOrbitController
import com.nexoracloud.app.share.QuickShareBus
import com.nexoracloud.app.ui.components.PrimaryButton
import com.nexoracloud.app.ui.components.QuickShareSheet
import com.nexoracloud.app.ui.screens.AboutScreen
import com.nexoracloud.app.ui.screens.AlbumsScreen
import com.nexoracloud.app.ui.screens.ApiScopesScreen
import com.nexoracloud.app.ui.screens.AppIdentityScreen
import com.nexoracloud.app.ui.screens.AppearanceScreen
import com.nexoracloud.app.ui.screens.CloudMediaViewer
import com.nexoracloud.app.ui.screens.CosmicOrbitSettingsScreen
import com.nexoracloud.app.ui.screens.DebugScreen
import com.nexoracloud.app.ui.screens.DropboxScreen
import com.nexoracloud.app.ui.screens.FtpSftpScreen
import com.nexoracloud.app.ui.screens.GitHubStorageScreen
import com.nexoracloud.app.ui.screens.GoogleDriveScreen
import com.nexoracloud.app.ui.screens.IndexedDbScreen
import com.nexoracloud.app.ui.screens.LocalStorageScreen
import com.nexoracloud.app.ui.screens.MediaViewer
import com.nexoracloud.app.ui.screens.OnlineAlbumsView
import com.nexoracloud.app.ui.screens.OnlinePhotosView
import com.nexoracloud.app.ui.screens.OnlineSafeView
import com.nexoracloud.app.ui.screens.OnlineSearchView
import com.nexoracloud.app.ui.screens.PhotosScreen
import com.nexoracloud.app.ui.screens.S3StorageScreen
import com.nexoracloud.app.ui.screens.SafeScreen
import com.nexoracloud.app.ui.screens.ScreenHeader
import com.nexoracloud.app.ui.screens.SearchScreen
import com.nexoracloud.app.ui.screens.SettingsScreen
import com.nexoracloud.app.ui.screens.SyncSafeDeleteScreen
import com.nexoracloud.app.ui.screens.UnifiedAlbumsView
import com.nexoracloud.app.ui.screens.UnifiedCloudScreen
import com.nexoracloud.app.ui.screens.UnifiedPhotosView
import com.nexoracloud.app.ui.screens.UnifiedSafeView
import com.nexoracloud.app.ui.screens.UnifiedSearchView
import com.nexoracloud.app.ui.screens.WebDavScreen
import com.nexoracloud.app.ui.theme.MotionLevel
import com.nexoracloud.app.ui.theme.Nx
import com.nexoracloud.app.util.AppIdentityManager
import com.nexoracloud.app.util.DisguisedArchiveGuard
import com.nexoracloud.app.util.DownloadLocationBus
import com.nexoracloud.app.util.DownloadStorageManager
import com.nexoracloud.app.util.PickedSafFile
import com.nexoracloud.app.util.ShortcutNavigationBus
import com.nexoracloud.app.util.humanSize
import com.nexoracloud.app.util.readSafFileMeta

private data class ViewerState(val items: List<MediaItem>, val index: Int)
private data class CloudViewerState(val items: List<CloudMediaItem>, val index: Int)

private val orbitRoutes = setOf(
    "orbit_cloud", "orbit_local", "orbit_telegram", "orbit_drive",
    "orbit_github", "orbit_cache", "orbit_vault",
    "orbit_webdav", "orbit_ftp", "orbit_s3", "orbit_dropbox",
)

/** Kedalaman layar: menentukan arah transisi (maju = geser dari kanan). */
private val subRoutes = setOf(
    "appearance", "app_identity", "cloud", "transfers", "sources", "api_scopes", "duplicates", "trash", "activity", "storage",
    "sync_scan", "backup", "general", "behavior", "privacy", "memory", "about", "debug", "orbit_settings",
)

private fun depth(key: String) = when {
    key == "settings" || key in orbitRoutes -> 1
    key == "app_identity" -> 3
    key in subRoutes -> 2
    key == "login" || key == "channels" -> 3
    else -> 0
}

private fun parentOf(route: String, returnToUnified: Boolean, telegramParent: String, syncScanParent: String) = when {
    route == "orbit_cloud" -> ""
    route in orbitRoutes -> if (returnToUnified) "orbit_cloud" else ""
    route == "app_identity" -> "appearance"
    route == "sync_scan" -> syncScanParent
    route in subRoutes -> "settings"
    route == "login" || route == "channels" -> telegramParent
    else -> ""
}

@Composable
fun NexoraApp(settings: SettingsStore) {
    val ctx = LocalContext.current
    val vm: NexoraViewModel = viewModel()
    val t = Nx.tokens
    val off = t.motion == MotionLevel.OFF

    var activeSource by rememberSaveable { mutableStateOf(GallerySource.LOCAL) }
    var unifiedCloudMode by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf(Tab.PHOTOS) }
    var route by rememberSaveable { mutableStateOf("") }
    var returnToUnified by rememberSaveable { mutableStateOf(false) }
    var providerSettingsFromGallery by rememberSaveable { mutableStateOf(false) }
    var telegramParent by rememberSaveable { mutableStateOf("cloud") }
    var syncScanParent by rememberSaveable { mutableStateOf("settings") }
    var viewer by remember { mutableStateOf<ViewerState?>(null) }
    var lastViewer by remember { mutableStateOf<ViewerState?>(null) }
    var cloudViewer by remember { mutableStateOf<CloudViewerState?>(null) }
    var lastCloudViewer by remember { mutableStateOf<CloudViewerState?>(null) }
    var hasAccess by remember { mutableStateOf(hasMediaAccess(ctx)) }
    val orbitConfig = settings.cosmicOrbitConfig
    val orbitTheme = cosmicThemeFromTokens(t, orbitConfig.useAppTheme)
    val orbitController = rememberCosmicOrbitController()
    LaunchedEffect(orbitConfig.enabled) {
        if (!orbitConfig.enabled && orbitController.isVisible) orbitController.forceSnapClosed()
    }
    val photosGrid = rememberLazyGridState()
    var selection by remember { mutableStateOf(setOf<Long>()) }
    val scope = rememberCoroutineScope()
    var locked by rememberSaveable { mutableStateOf(settings.bool("app_lock")) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, e -> if (e == Lifecycle.Event.ON_STOP && settings.bool("app_lock")) locked = true }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }
    LaunchedEffect(route) {
        AppIdentityManager.applyWindowSecurity(ctx as? Activity, settings.bool(SettingsStore.KEY_PRIVACY_FLAG_SECURE, false))
    }
    val pendingShortcut by ShortcutNavigationBus.pendingAction.collectAsState()
    LaunchedEffect(pendingShortcut) {
        when (pendingShortcut) {
            ShortcutNavigationBus.ACTION_SYNC_SCAN -> {
                syncScanParent = ""
                route = "sync_scan"
                ShortcutNavigationBus.consume()
            }
            ShortcutNavigationBus.ACTION_SEARCH -> {
                route = ""
                tab = Tab.SEARCH
                ShortcutNavigationBus.consume()
            }
            ShortcutNavigationBus.ACTION_TRANSFERS -> {
                route = "transfers"
                ShortcutNavigationBus.consume()
            }
        }
    }
    DisposableEffect(ctx, lifecycleOwner) {
        val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        var faceDownSince = 0L
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (event == null) return
                val enabled = settings.bool("app_lock") && settings.bool(SettingsStore.KEY_PRIVACY_FLIP_TO_LOCK, false)
                if (!enabled || locked) {
                    faceDownSince = 0L
                    return
                }
                val z = event.values.getOrNull(2) ?: return
                if (z < -8.0f) {
                    val now = System.currentTimeMillis()
                    if (faceDownSince == 0L) faceDownSince = now
                    else if (now - faceDownSince >= 650L) {
                        locked = true
                        faceDownSince = 0L
                    }
                } else {
                    faceDownSince = 0L
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        if (sm != null && accel != null) {
            sm.registerListener(listener, accel, SensorManager.SENSOR_DELAY_NORMAL)
        }
        onDispose { sm?.unregisterListener(listener) }
    }
    var pendingSafeDeleteEntries by remember { mutableStateOf<List<SyncedFileEntry>?>(null) }
    var pendingSafeDeleteIds by remember { mutableStateOf<Set<Long>>(emptySet()) }
    var closeViewerOnDelete by remember { mutableStateOf(false) }
    var resolvingSafeDelete by remember { mutableStateOf(false) }

    val deleteOriginals = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { vm.refresh() }
    val deleteSafeLocalLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { res ->
        if (res.resultCode == android.app.Activity.RESULT_OK) {
            vm.removeLocalIds(pendingSafeDeleteIds)
            selection = emptySet()
            if (closeViewerOnDelete) viewer = null
            vm.refresh()
            Toast.makeText(ctx, "${pendingSafeDeleteIds.size} media lokal dihapus permanen", Toast.LENGTH_SHORT).show()
        }
        pendingSafeDeleteIds = emptySet()
        closeViewerOnDelete = false
    }
    val auth by Graph.td.auth.collectAsState()
    val safeEntries by Graph.safeRegistry.entries.collectAsState()
    val visibleLocalMedia = remember(vm.media, safeEntries) {
        val hidden = Graph.safeRegistry.hiddenLocalIds()
        vm.media.filter { it.id !in hidden }
    }

    var pendingUploadItems by remember { mutableStateOf<List<MediaItem>?>(null) }
    var pendingSafUploads by remember { mutableStateOf<List<PickedSafFile>>(emptyList()) }
    val incomingQuickShare by QuickShareBus.pending.collectAsState()
    val pendingDownloadPrompt by DownloadLocationBus.pending.collectAsState()
    val disguisedAlert by DisguisedArchiveGuard.pending.collectAsState()

    val pickLocalSafFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        if (uris.isNotEmpty()) {
            val picked = uris.mapNotNull { readSafFileMeta(ctx, it) }
            if (picked.isNotEmpty()) {
                pendingSafUploads = picked
            } else {
                Toast.makeText(ctx, "Tidak ada berkas valid terpilih", Toast.LENGTH_SHORT).show()
            }
        }
    }

    val pickPerDownloadTree = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        val req = pendingDownloadPrompt
        if (uri != null && req != null) {
            DownloadStorageManager.persistTreePermission(ctx, uri)
            DownloadLocationBus.dismiss()
            req.onConfirmTreeUri(uri.toString())
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        AutoBackup.apply(ctx, settings)
        // Lanjutkan sesi Telegram HANYA jika pengguna telah menyelesaikan OTP/login hingga Ready
        if (settings.hasTelegramCreds && settings.tgSessionVerified) {
            runCatching { Graph.td.start(settings.apiId.toInt(), settings.apiHash, proxy = settings.proxyConfig()) }
        }
    }
    LaunchedEffect(auth.step) {
        if (auth.step == "Ready") {
            settings.markTelegramSessionVerified(true)
        }
    }

    fun unlockWithBiometric() {
        val appName = AppIdentityManager.effectiveAppName(settings)
        (ctx as? FragmentActivity)?.let { act ->
            authenticate(act, "Buka $appName") { ok, err ->
                if (ok) locked = false
                else if (err != null && err.contains("belum diatur")) { settings.put("app_lock", false); locked = false }
            }
        }
    }
    LaunchedEffect(locked) { if (locked) unlockWithBiometric() }

    val toVault: (List<MediaItem>) -> Unit = { items ->
        scope.launch {
            var ok = 0
            items.forEach { m ->
                try {
                    Graph.safeRegistry.protectLocalMedia(m)
                    ok++
                } catch (e: Exception) {
                    Toast.makeText(ctx, "${m.name}: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
            Graph.log.ok("$ok berkas dipindah ke brankas Aman Lokal")
            Toast.makeText(ctx, "$ok berkas diamankan & disembunyikan dari galeri", Toast.LENGTH_SHORT).show()
            selection = emptySet()
            if (ok > 0 && settings.bool("vault_delete_original") && Build.VERSION.SDK_INT >= 30) {
                runCatching {
                    val sender = MediaStore.createDeleteRequest(ctx.contentResolver, items.map { it.uri }).intentSender
                    deleteOriginals.launch(IntentSenderRequest.Builder(sender).build())
                }
            }
        }
    }

    val upload: (List<MediaItem>) -> Unit = { items ->
        if (items.isNotEmpty()) {
            pendingUploadItems = items
        }
    }

    fun requestLocalSafeDelete(items: List<MediaItem>, closeViewerAfter: Boolean) {
        if (items.isEmpty() || resolvingSafeDelete) return
        resolvingSafeDelete = true
        scope.launch {
            val resolved = runCatching {
                CrossCloudSyncEngine.resolveForLocalItems(ctx, items)
            }.getOrDefault(emptyList())
            resolvingSafeDelete = false
            if (resolved.isNotEmpty()) {
                closeViewerOnDelete = closeViewerAfter
                pendingSafeDeleteEntries = resolved
            }
        }
    }

    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        hasAccess = hasMediaAccess(ctx)
        if (!hasAccess) Toast.makeText(ctx, "Izin media ditolak", Toast.LENGTH_SHORT).show()
    }
    LaunchedEffect(hasAccess) {
        if (hasAccess) {
            vm.refresh()
            if (settings.featureEnabled(FeatureSwitches.SMART_GALLERY_AI_INDEXING)) {
                SmartGalleryIndexer.schedule(ctx, settings)
            }
        }
    }
    LaunchedEffect(activeSource, unifiedCloudMode, auth.ready) {
        if (unifiedCloudMode) {
            CrossCloudSyncEngine.triggerMissingCloudLoads(settings)
        } else if (activeSource != GallerySource.LOCAL) {
            CloudGalleryStore.load(activeSource, settings)
        }
    }
    LaunchedEffect(viewer) { if (viewer != null) lastViewer = viewer }
    LaunchedEffect(cloudViewer) { if (cloudViewer != null) lastCloudViewer = cloudViewer }

    BackHandler(enabled = route.isEmpty() && tab != Tab.PHOTOS && !orbitController.isVisible) { tab = Tab.PHOTOS }
    BackHandler(enabled = route.isEmpty() && tab == Tab.PHOTOS && (unifiedCloudMode || activeSource != GallerySource.LOCAL) && !orbitController.isVisible) {
        unifiedCloudMode = false
        activeSource = GallerySource.LOCAL
    }
    BackHandler(enabled = route.isNotEmpty() && !orbitController.isVisible) {
        if (providerSettingsFromGallery && route in orbitRoutes) {
            providerSettingsFromGallery = false
            route = ""
        } else {
            val next = parentOf(route, returnToUnified, telegramParent, syncScanParent)
            if (next.isEmpty()) {
                returnToUnified = false
                providerSettingsFromGallery = false
            }
            route = next
        }
    }
    BackHandler(enabled = selection.isNotEmpty() && route.isEmpty() && !orbitController.isVisible) { selection = emptySet() }
    BackHandler(enabled = viewer != null) { viewer = null }
    BackHandler(enabled = cloudViewer != null) { cloudViewer = null }

    val bars = WindowInsets.systemBars.asPaddingValues()
    val contentPadding = PaddingValues(
        start = 6.dp, end = 6.dp,
        top = bars.calculateTopPadding() + 76.dp,
        bottom = bars.calculateBottomPadding() + 104.dp,
    )
    val searchPadding = PaddingValues(start = 6.dp, end = 6.dp, top = 8.dp, bottom = bars.calculateBottomPadding() + 104.dp)
    val subPadding = PaddingValues(bottom = bars.calculateBottomPadding() + 24.dp)
    val open: (List<MediaItem>, Int) -> Unit = { list, i -> viewer = ViewerState(list, i) }
    val openCloud: (List<CloudMediaItem>, Int) -> Unit = { list, i -> cloudViewer = CloudViewerState(list, i) }

    val blurDp = if (Build.VERSION.SDK_INT >= 31 && orbitController.isVisible && !orbitConfig.reduceMotion) {
        (orbitConfig.backgroundBlur * orbitController.distortProgress.value).coerceAtLeast(0f).dp
    } else {
        0.dp
    }

    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().then(if (blurDp > 0.dp) Modifier.blur(blurDp) else Modifier)) {
            MeshBackground()

        val key = if (route.isEmpty()) {
            if (unifiedCloudMode) "UNIFIED:${tab.name}" else "${activeSource.name}:${tab.name}"
        } else route
        AnimatedContent(
            targetState = key,
            modifier = Modifier.fillMaxSize(),
            label = "screens",
            transitionSpec = {
                if (off) {
                    EnterTransition.None togetherWith ExitTransition.None
                } else {
                    val from = depth(initialState)
                    val to = depth(targetState)
                    val ease = tween<androidx.compose.ui.unit.IntOffset>(460, easing = FastOutSlowInEasing)
                    when {
                        to > from -> (slideInHorizontally(ease) { it / 3 } + fadeIn(tween(320))) togetherWith
                            (slideOutHorizontally(ease) { -it / 5 } + fadeOut(tween(220)))
                        to < from -> (slideInHorizontally(ease) { -it / 5 } + fadeIn(tween(320))) togetherWith
                            (slideOutHorizontally(ease) { it / 3 } + fadeOut(tween(220)))
                        else -> (fadeIn(tween(380, delayMillis = 60)) + scaleIn(tween(380, delayMillis = 60), initialScale = 0.94f)) togetherWith
                            (fadeOut(tween(160)) + scaleOut(tween(160), targetScale = 1.03f))
                    }
                }
            },
        ) { k ->
            when (k) {
                "settings" -> SettingsScreen(
                    settings,
                    subPadding,
                    onBack = { route = "" },
                    onRoute = { r ->
                        if (r == "sync_scan") syncScanParent = "settings"
                        route = r
                    },
                )
                "appearance" -> AppearanceScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "settings" },
                    onOpenOrbitSettings = { route = "orbit_settings" },
                    onOpenAppIdentity = { route = "app_identity" },
                )
                "app_identity" -> AppIdentityScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "appearance" },
                )
                "orbit_settings" -> CosmicOrbitSettingsScreen(settings, subPadding, onBack = { route = "settings" })
                "cloud" -> CloudScreen(settings, subPadding, onBack = { route = "settings" }, onRoute = { telegramParent = "cloud"; route = it })
                "login" -> TelegramLoginScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = telegramParent },
                    onDone = {
                        route = telegramParent
                        if (activeSource == GallerySource.TELEGRAM) {
                            CloudGalleryStore.load(GallerySource.TELEGRAM, settings, force = true)
                        }
                    },
                )
                "channels" -> ChannelsScreen(settings, subPadding, onBack = { route = telegramParent })
                "transfers" -> TransfersScreen(settings, subPadding, onBack = { route = "settings" })
                "sources" -> SourcesScreen(settings, subPadding, onBack = { route = "settings" })
                "api_scopes" -> ApiScopesScreen(settings, subPadding, onBack = { route = "settings" })
                "duplicates" -> DuplicatesScreen(settings, subPadding, onBack = { route = "settings" })
                "trash" -> TrashScreen(subPadding, onBack = { route = "settings" })
                "activity" -> ActivityScreen(subPadding, onBack = { route = "settings" })
                "storage" -> StorageScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = "settings" },
                    onOpenSyncScan = { syncScanParent = "storage"; route = "sync_scan" },
                )
                "sync_scan" -> SyncSafeDeleteScreen(
                    settings = settings,
                    localMedia = visibleLocalMedia,
                    onLocalDeleted = { ids ->
                        vm.removeLocalIds(ids)
                        vm.refresh()
                    },
                    padding = subPadding,
                    onBack = { route = syncScanParent },
                )
                "backup" -> BackupScreen(settings, subPadding, onBack = { route = "settings" })
                "about" -> AboutScreen(settings, subPadding, onBack = { route = "settings" })
                "debug" -> DebugScreen(settings, subPadding, onBack = { route = "settings" })
                "general", "behavior", "privacy", "memory" -> GeneralScreen(k, settings, subPadding, onBack = { route = "settings" })
                StorageDestination.UnifiedCloud.route -> UnifiedCloudScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        returnToUnified = false
                        providerSettingsFromGallery = false
                        route = ""
                    },
                    onNavigate = { dest ->
                        selection = emptySet()
                        returnToUnified = false
                        providerSettingsFromGallery = false
                        when (dest) {
                            StorageDestination.UnifiedCloud -> {
                                unifiedCloudMode = true
                                route = ""
                            }
                            StorageDestination.Local -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.LOCAL
                                route = ""
                            }
                            StorageDestination.Telegram -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.TELEGRAM
                                route = ""
                            }
                            StorageDestination.GoogleDrive -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.GOOGLE_DRIVE
                                route = ""
                            }
                            StorageDestination.GitHub -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.GITHUB
                                route = ""
                            }
                            StorageDestination.WebDav -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.WEBDAV
                                route = ""
                            }
                            StorageDestination.FtpSftp -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.FTP_SFTP
                                route = ""
                            }
                            StorageDestination.S3 -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.S3
                                route = ""
                            }
                            StorageDestination.Dropbox -> {
                                unifiedCloudMode = false
                                activeSource = GallerySource.DROPBOX
                                route = ""
                            }
                            else -> {
                                returnToUnified = true
                                route = dest.route
                            }
                        }
                    },
                )
                StorageDestination.Local.route -> LocalStorageScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                    onRequestAccess = { permLauncher.launch(mediaPermissions()) },
                    onOpenLogin = { telegramParent = StorageDestination.Local.route; route = "login" },
                )
                StorageDestination.Telegram.route -> CloudScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                    onRoute = { telegramParent = StorageDestination.Telegram.route; route = it },
                )
                StorageDestination.GoogleDrive.route -> GoogleDriveScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                )
                StorageDestination.GitHub.route -> GitHubStorageScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                )
                StorageDestination.WebDav.route -> WebDavScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                    onOpenGallery = { unifiedCloudMode = false; activeSource = GallerySource.WEBDAV; returnToUnified = false; providerSettingsFromGallery = false; route = "" },
                )
                StorageDestination.FtpSftp.route -> FtpSftpScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                    onOpenGallery = { unifiedCloudMode = false; activeSource = GallerySource.FTP_SFTP; returnToUnified = false; providerSettingsFromGallery = false; route = "" },
                )
                StorageDestination.S3.route -> S3StorageScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                    onOpenGallery = { unifiedCloudMode = false; activeSource = GallerySource.S3; returnToUnified = false; providerSettingsFromGallery = false; route = "" },
                )
                StorageDestination.Dropbox.route -> DropboxScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = {
                        if (providerSettingsFromGallery) {
                            providerSettingsFromGallery = false
                            route = ""
                        } else {
                            route = if (returnToUnified) StorageDestination.UnifiedCloud.route else ""
                        }
                    },
                    onOpenGallery = { unifiedCloudMode = false; activeSource = GallerySource.DROPBOX; returnToUnified = false; providerSettingsFromGallery = false; route = "" },
                )
                StorageDestination.IndexedDB.route -> IndexedDbScreen(
                    settings = settings,
                    padding = subPadding,
                    onBack = { route = if (returnToUnified) StorageDestination.UnifiedCloud.route else "" },
                )
                StorageDestination.Vault.route -> Column(Modifier.fillMaxSize()) {
                    ScreenHeader("Brankas Pribadi", onBack = { route = if (returnToUnified) StorageDestination.UnifiedCloud.route else "" })
                    SafeScreen(settings, subPadding)
                }
                else -> when {
                    unifiedCloudMode -> {
                        val openHub = {
                            providerSettingsFromGallery = true
                            route = StorageDestination.UnifiedCloud.route
                        }
                        when (tab) {
                            Tab.SAFE -> UnifiedSafeView(
                                settings = settings,
                                padding = contentPadding,
                                onOpen = openCloud,
                            )
                            Tab.ALBUMS -> UnifiedAlbumsView(
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = contentPadding,
                                onOpen = openCloud,
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                                onOpenHubOverview = openHub,
                            )
                            Tab.SEARCH -> UnifiedSearchView(
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = searchPadding,
                                onOpen = openCloud,
                                onOpenOrbit = { orbitController.open(orbitConfig) },
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                            )
                            Tab.PHOTOS -> UnifiedPhotosView(
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = contentPadding,
                                gridState = photosGrid,
                                onOpen = openCloud,
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                                onOpenHubOverview = openHub,
                            )
                        }
                    }
                    activeSource != GallerySource.LOCAL -> {
                        val openProvider: (GallerySource) -> Unit = { src ->
                            providerSettingsFromGallery = true
                            route = when (src) {
                                GallerySource.WEBDAV -> StorageDestination.WebDav.route
                                GallerySource.FTP_SFTP -> StorageDestination.FtpSftp.route
                                GallerySource.S3 -> StorageDestination.S3.route
                                GallerySource.DROPBOX -> StorageDestination.Dropbox.route
                                GallerySource.GOOGLE_DRIVE -> StorageDestination.GoogleDrive.route
                                GallerySource.GITHUB -> StorageDestination.GitHub.route
                                GallerySource.TELEGRAM -> StorageDestination.Telegram.route
                                GallerySource.LOCAL -> ""
                            }
                        }
                        when (tab) {
                            Tab.SAFE -> OnlineSafeView(
                                source = activeSource,
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = contentPadding,
                                onOpen = openCloud,
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                            )
                            Tab.ALBUMS -> OnlineAlbumsView(
                                source = activeSource,
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = contentPadding,
                                onOpen = openCloud,
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                                onOpenProviderSettings = openProvider,
                            )
                            Tab.SEARCH -> OnlineSearchView(
                                source = activeSource,
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = searchPadding,
                                onOpen = openCloud,
                                onOpenOrbit = { orbitController.open(orbitConfig) },
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                                onOpenProviderSettings = openProvider,
                            )
                            Tab.PHOTOS -> OnlinePhotosView(
                                source = activeSource,
                                settings = settings,
                                columns = settings.gridColumns,
                                padding = contentPadding,
                                gridState = photosGrid,
                                onOpen = openCloud,
                                onOpenTelegramLogin = { telegramParent = ""; route = "login" },
                                onOpenProviderSettings = openProvider,
                            )
                        }
                    }
                    tab == Tab.SAFE -> SafeScreen(settings, contentPadding)
                    tab == Tab.ALBUMS -> AlbumsScreen(
                        media = visibleLocalMedia,
                        columns = settings.gridColumns,
                        padding = contentPadding,
                        onOpen = open,
                        selected = selection,
                        onLongPress = { m -> selection = selection + m.id },
                        onToggle = { m -> selection = if (m.id in selection) selection - m.id else selection + m.id },
                        settings = settings,
                        onOpenSyncScan = { syncScanParent = ""; route = "sync_scan" },
                    )
                    tab == Tab.SEARCH -> SearchScreen(
                        media = visibleLocalMedia,
                        columns = settings.gridColumns,
                        padding = searchPadding,
                        onOpen = open,
                        selected = selection,
                        onLongPress = { m -> selection = selection + m.id },
                        onToggle = { m -> selection = if (m.id in selection) selection - m.id else selection + m.id },
                        onOpenOrbit = { orbitController.open(orbitConfig) },
                        settings = settings,
                        onOpenCloud = openCloud,
                    )
                    else -> PhotosScreen(
                        media = visibleLocalMedia, hasAccess = hasAccess, loading = vm.loading,
                        columns = settings.gridColumns, gridState = photosGrid, padding = contentPadding,
                        onRequestAccess = { permLauncher.launch(mediaPermissions()) },
                        onOpen = open,
                        selected = selection,
                        onLongPress = { m -> selection = selection + m.id },
                        onToggle = { m -> selection = if (m.id in selection) selection - m.id else selection + m.id },
                        onUploadSafFiles = { pickLocalSafFiles.launch(arrayOf("*/*")) },
                        onOpenLocalVolumes = {
                            providerSettingsFromGallery = true
                            route = StorageDestination.Local.route
                        },
                    )
                }
            }
        }

        // Bar atas ala Google Foto + bilah seleksi batch (Aman / Unggah / Hapus)
        AnimatedVisibility(
            visible = route.isEmpty() && (tab != Tab.SEARCH || selection.isNotEmpty()),
            modifier = Modifier.align(Alignment.TopCenter),
            enter = fadeIn() + slideInVertically { -it },
            exit = fadeOut() + slideOutVertically { -it },
        ) {
            if (selection.isNotEmpty() && !unifiedCloudMode && activeSource == GallerySource.LOCAL && tab != Tab.SAFE) {
                val selectedItems = visibleLocalMedia.filter { it.id in selection }
                GlassSurface(
                    Modifier.padding(top = bars.calculateTopPadding() + 8.dp).padding(horizontal = 10.dp)
                        .fillMaxWidth().height(58.dp),
                    shape = CircleShape, strong = true,
                ) {
                    Row(
                        Modifier.fillMaxWidth().height(58.dp).padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Box(
                            Modifier.size(44.dp).pressable { selection = emptySet() },
                            contentAlignment = Alignment.Center,
                        ) { Icon(Icons.Rounded.Close, "Batal", tint = t.palette.text) }
                        Text(
                            "${selection.size}",
                            color = t.palette.text,
                            fontWeight = FontWeight.ExtraBold,
                            fontSize = 16.sp,
                            modifier = Modifier.weight(1f),
                        )
                        Row(
                            Modifier.height(42.dp).clip(CircleShape).background(t.accent.copy(alpha = 0.18f))
                                .pressable { toVault(selectedItems) }
                                .testTag("local_batch_safe")
                                .padding(horizontal = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.Lock, "Aman", tint = t.accent, modifier = Modifier.size(17.dp))
                            Text("Aman", color = t.accent, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                        Row(
                            Modifier.height(42.dp).clip(CircleShape).background(t.accent)
                                .pressable { upload(selectedItems) }
                                .testTag("local_batch_upload")
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.Upload, "Unggah", tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(17.dp))
                            Text("Unggah", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                        Row(
                            Modifier.height(42.dp).clip(CircleShape).background(androidx.compose.ui.graphics.Color(0xFFEF4444))
                                .pressable { requestLocalSafeDelete(selectedItems, closeViewerAfter = false) }
                                .testTag("local_batch_delete")
                                .padding(horizontal = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Icon(Icons.Rounded.Delete, "Hapus", tint = androidx.compose.ui.graphics.Color.White, modifier = Modifier.size(17.dp))
                            Text("Hapus", color = androidx.compose.ui.graphics.Color.White, fontWeight = FontWeight.Bold, fontSize = 12.5.sp)
                        }
                    }
                }
            } else {
                GlassTopBar(
                    onSearch = { tab = Tab.SEARCH },
                    onProfile = { route = "settings" },
                    modifier = Modifier.padding(top = bars.calculateTopPadding() + 8.dp).padding(horizontal = 12.dp),
                    placeholder = when {
                        unifiedCloudMode -> "Cari di semua Cloud"
                        activeSource == GallerySource.LOCAL -> "Cari di ${AppIdentityManager.effectiveAppName(settings)}"
                        else -> activeSource.searchPlaceholder
                    },
                    activeSource = activeSource,
                    sourceIconOverride = if (unifiedCloudMode) Icons.Rounded.Cloud else null,
                    sourceLabelOverride = if (unifiedCloudMode) "Unified Cloud" else null,
                    onOpenOrbit = { orbitController.open(orbitConfig) },
                    showProviderSettings = tab == Tab.PHOTOS && (unifiedCloudMode || activeSource != GallerySource.LOCAL),
                    onProviderSettings = {
                        providerSettingsFromGallery = true
                        route = if (unifiedCloudMode) {
                            StorageDestination.UnifiedCloud.route
                        } else {
                            when (activeSource) {
                                GallerySource.WEBDAV -> StorageDestination.WebDav.route
                                GallerySource.FTP_SFTP -> StorageDestination.FtpSftp.route
                                GallerySource.S3 -> StorageDestination.S3.route
                                GallerySource.DROPBOX -> StorageDestination.Dropbox.route
                                GallerySource.GOOGLE_DRIVE -> StorageDestination.GoogleDrive.route
                                GallerySource.GITHUB -> StorageDestination.GitHub.route
                                GallerySource.TELEGRAM -> StorageDestination.Telegram.route
                                GallerySource.LOCAL -> ""
                            }
                        }
                    },
                )
            }
        }

        // Kapsul navigasi kaca melayang
        AnimatedVisibility(
            visible = route.isEmpty(),
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn() + slideInVertically(spring(dampingRatio = 0.7f, stiffness = 300f)) { it },
            exit = fadeOut() + slideOutVertically { it },
        ) {
            FloatingNav(
                current = tab,
                showLabels = settings.navLabels,
                onSelect = { tab = it },
                modifier = Modifier.padding(bottom = bars.calculateBottomPadding() + 12.dp).padding(horizontal = 16.dp),
                cosmicOrbitEnabled = orbitConfig.enabled,
                longPressDurationMs = orbitConfig.longPressDuration,
                hapticEnabled = orbitConfig.hapticEnabled,
                orbitActive = orbitController.isVisible,
                orbitAccent = orbitTheme.secondaryGlow,
                onOpenCosmicOrbit = { orbitController.open(orbitConfig) },
            )
        }
        } // end blurred content wrapper

        // Cosmic Storage Orbit radial overlay (Cincin Ganda + titik status real-time)
        val connectedOrbitProviders = remember(orbitController.isVisible, route, auth.ready, hasAccess) {
            buildSet {
                if (hasAccess) add("local")
                if (auth.ready) add(SettingsStore.PROVIDER_TELEGRAM)
                if (settings.isProviderConnected(SettingsStore.PROVIDER_GDRIVE)) add(SettingsStore.PROVIDER_GDRIVE)
                if (settings.isProviderConnected(SettingsStore.PROVIDER_GITHUB)) add(SettingsStore.PROVIDER_GITHUB)
                if (settings.isProviderConnected(SettingsStore.PROVIDER_WEBDAV)) add(SettingsStore.PROVIDER_WEBDAV)
                if (settings.isProviderConnected(SettingsStore.PROVIDER_FTP)) add(SettingsStore.PROVIDER_FTP)
                if (settings.isProviderConnected(SettingsStore.PROVIDER_S3)) add(SettingsStore.PROVIDER_S3)
                if (settings.isProviderConnected(SettingsStore.PROVIDER_DROPBOX)) add(SettingsStore.PROVIDER_DROPBOX)
            }
        }
        CosmicOrbitOverlay(
            controller = orbitController,
            config = orbitConfig,
            theme = orbitTheme,
            connectedProviders = connectedOrbitProviders,
            onNavigate = { dest ->
                returnToUnified = false
                providerSettingsFromGallery = false
                selection = emptySet()
                when (dest) {
                    StorageDestination.UnifiedCloud -> {
                        unifiedCloudMode = true
                        route = ""
                    }
                    StorageDestination.Local -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.LOCAL
                        route = ""
                    }
                    StorageDestination.Telegram -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.TELEGRAM
                        route = ""
                    }
                    StorageDestination.GoogleDrive -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.GOOGLE_DRIVE
                        route = ""
                    }
                    StorageDestination.GitHub -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.GITHUB
                        route = ""
                    }
                    StorageDestination.WebDav -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.WEBDAV
                        route = ""
                    }
                    StorageDestination.FtpSftp -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.FTP_SFTP
                        route = ""
                    }
                    StorageDestination.S3 -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.S3
                        route = ""
                    }
                    StorageDestination.Dropbox -> {
                        unifiedCloudMode = false
                        activeSource = GallerySource.DROPBOX
                        route = ""
                    }
                    else -> route = dest.route
                }
            },
        )

        // Penampil media lokal layar penuh (foto & pemutar video ExoPlayer + dock 4 aksi)
        AnimatedVisibility(
            visible = viewer != null,
            enter = fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = 350f), initialScale = 0.9f),
            exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.95f),
        ) {
            (viewer ?: lastViewer)?.let { v ->
                MediaViewer(
                    items = v.items,
                    startIndex = v.index,
                    onClose = { viewer = null },
                    onUpload = { m -> upload(listOf(m)) },
                    onMoveToVault = { m -> toVault(listOf(m)) },
                    onDelete = { m -> requestLocalSafeDelete(listOf(m), closeViewerAfter = true) },
                    settings = settings,
                )
            }
        }

        // Penampil media cloud layar penuh (Drive / GitHub / Telegram + dock 6 aksi lengkap)
        AnimatedVisibility(
            visible = cloudViewer != null,
            enter = fadeIn(tween(220)) + scaleIn(spring(dampingRatio = 0.8f, stiffness = 350f), initialScale = 0.9f),
            exit = fadeOut(tween(180)) + scaleOut(tween(180), targetScale = 0.95f),
        ) {
            (cloudViewer ?: lastCloudViewer)?.let { v ->
                CloudMediaViewer(
                    items = v.items,
                    startIndex = v.index,
                    settings = settings,
                    onClose = { cloudViewer = null },
                )
            }
        }

        // Sheet Pilihan Tujuan Unggah Multi-Cloud (Telegram / Google Drive / GitHub / WebDAV / FTP / S3 / Dropbox)
        pendingUploadItems?.let { items ->
            CosmicDestinationSheet(
                title = "Pilih Tujuan Unggahan Cloud",
                itemCount = items.size,
                mode = CosmicTransferMode.UPLOAD,
                settings = settings,
                defaultFolder = items.firstOrNull()?.bucket?.let { "Cadangan/$it" } ?: "Cadangan",
                onRequestTelegramLogin = {
                    pendingUploadItems = null
                    viewer = null
                    telegramParent = ""
                    route = "login"
                },
                onDismiss = { pendingUploadItems = null },
                onConfirm = { dest ->
                    pendingUploadItems = null
                    Graph.transfers.enqueueUploads(
                        items.map { m ->
                            UploadRequest(
                                uri = m.uri,
                                name = m.name,
                                folder = dest.folder.ifBlank { "Cadangan/${m.bucket}" },
                                chatId = dest.chatId,
                                size = m.size,
                                target = dest.provider,
                                mime = m.mime,
                            )
                        },
                    )
                    Toast.makeText(ctx, "${items.size} berkas masuk antrean unggah", Toast.LENGTH_SHORT).show()
                    selection = emptySet()
                },
            )
        }

        // Sheet Pilihan Tujuan Unggah untuk berkas SAF / SD Card / USB OTG
        if (pendingSafUploads.isNotEmpty()) {
            val batch = pendingSafUploads
            CosmicDestinationSheet(
                title = "Unggah ${batch.size} Berkas (SD Card / USB OTG)",
                itemCount = batch.size,
                mode = CosmicTransferMode.UPLOAD,
                settings = settings,
                defaultFolder = "Dokumen",
                onRequestTelegramLogin = {
                    pendingSafUploads = emptyList()
                    telegramParent = ""
                    route = "login"
                },
                onDismiss = { pendingSafUploads = emptyList() },
                onConfirm = { dest ->
                    pendingSafUploads = emptyList()
                    Graph.transfers.enqueueUploads(
                        batch.map { f ->
                            UploadRequest(
                                uri = f.uri,
                                name = f.name,
                                folder = dest.folder.ifBlank { "Dokumen" },
                                chatId = dest.chatId,
                                size = f.sizeBytes,
                                target = dest.provider,
                                mime = f.mime,
                            )
                        },
                    )
                    Toast.makeText(ctx, "${batch.size} berkas masuk antrean unggah", Toast.LENGTH_SHORT).show()
                },
            )
        }

        // Dialog Konfirmasi Tujuan Unduhan (Internal / SD Card / USB OTG) jika Ask Mode aktif
        pendingDownloadPrompt?.let { req ->
            androidx.compose.ui.window.Dialog(onDismissRequest = { DownloadLocationBus.dismiss() }) {
                GlassSurface(strong = true, shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp)) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.SdStorage, "Tujuan unduhan", tint = t.accent, modifier = Modifier.size(26.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Simpan Unduhan Ke…", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                                Text("${req.title} (${req.itemCount} berkas)", color = t.palette.muted, fontSize = 12.sp)
                            }
                        }
                        PrimaryButton(
                            text = "Default (Download/Nexora Cloud)",
                            onClick = {
                                DownloadLocationBus.dismiss()
                                req.onConfirmTreeUri(null)
                            },
                            modifier = Modifier.fillMaxWidth().testTag("ask_dl_default"),
                        )
                        if (settings.downloadTreeUri.isNotBlank()) {
                            PrimaryButton(
                                text = "Tersimpan: ${DownloadStorageManager.currentLocationLabel(settings)}",
                                onClick = {
                                    val savedUri = settings.downloadTreeUri
                                    DownloadLocationBus.dismiss()
                                    req.onConfirmTreeUri(savedUri)
                                },
                                tonal = true,
                                modifier = Modifier.fillMaxWidth().testTag("ask_dl_saved"),
                            )
                        }
                        PrimaryButton(
                            text = "Pilih Folder (SD Card / USB OTG)…",
                            onClick = { pickPerDownloadTree.launch(null) },
                            tonal = true,
                            icon = Icons.Rounded.FolderOpen,
                            modifier = Modifier.fillMaxWidth().testTag("ask_dl_pick_new"),
                        )
                    }
                }
            }
        }

        // Penjaga Konfirmasi Arsip Tersamar (TIDAK pernah membuka/ekstrak otomatis setelah unduh)
        disguisedAlert?.let { alert ->
            androidx.compose.ui.window.Dialog(onDismissRequest = { DisguisedArchiveGuard.dismiss() }) {
                GlassSurface(
                    strong = true,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                    modifier = Modifier.testTag("disguised_archive_confirm_dialog"),
                ) {
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Icon(Icons.Rounded.WarningAmber, "Arsip tersamar", tint = androidx.compose.ui.graphics.Color(0xFFF59E0B), modifier = Modifier.size(28.dp))
                            Column(Modifier.weight(1f)) {
                                Text("Arsip Tersamar Diunduh", color = t.palette.text, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
                                Text(alert.detectedLabel, color = androidx.compose.ui.graphics.Color(0xFFF59E0B), fontWeight = FontWeight.Bold, fontSize = 12.sp)
                            }
                        }
                        Text(
                            "Berkas \"${alert.fileName}\" (${humanSize(alert.sizeBytes)}) telah disimpan dengan aman dan TIDAK dibuka atau diekstrak secara otomatis. Silakan konfirmasi apakah ingin membukanya di Pengelola Arsip Pintar sekarang.",
                            color = t.palette.muted,
                            fontSize = 13.sp,
                        )
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            PrimaryButton(
                                text = "Biarkan Tersimpan",
                                onClick = { DisguisedArchiveGuard.dismiss() },
                                tonal = true,
                                modifier = Modifier.weight(1f).testTag("disguised_archive_keep"),
                            )
                            PrimaryButton(
                                text = "Buka Pengelola Arsip",
                                onClick = {
                                    DisguisedArchiveGuard.dismiss()
                                    route = "transfers"
                                },
                                modifier = Modifier.weight(1.2f).testTag("disguised_archive_open_mgr"),
                            )
                        }
                    }
                }
            }
        }

        // Dialog Quick NexoraCloud Share Receiver (Konfirmasi nama, ekstensi, kode txt/xml/html & tujuan)
        incomingQuickShare?.let { payload ->
            QuickShareSheet(
                payload = payload,
                settings = settings,
                onRequestTelegramLogin = {
                    QuickShareBus.dismiss()
                    telegramParent = ""
                    route = "login"
                },
                onDismiss = { QuickShareBus.dismiss() },
            )
        }

        // Dialog "Aman Dihapus" interaktif (Preview + Deteksi Lintas Cloud + Multi-target)
        pendingSafeDeleteEntries?.let { entries ->
            SafeDeleteSheet(
                entries = entries,
                settings = settings,
                onDismiss = {
                    pendingSafeDeleteEntries = null
                    closeViewerOnDelete = false
                },
                onExecute = { target ->
                    val snapshot = entries
                    pendingSafeDeleteEntries = null
                    scope.launch {
                        val res = CrossCloudSyncEngine.executeCloudAndPrepareLocal(ctx, settings, snapshot, target)
                        if (res.cloudDeletedCount > 0 || res.cloudFailedCount > 0) {
                            val msg = buildString {
                                if (res.cloudDeletedCount > 0) append("${res.cloudDeletedCount} berkas cloud dihapus")
                                if (res.cloudFailedCount > 0) {
                                    if (isNotEmpty()) append(", ")
                                    append("${res.cloudFailedCount} gagal di cloud")
                                }
                            }
                            Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show()
                        }
                        if (res.pendingLocalItems.isNotEmpty()) {
                            val ids = res.pendingLocalItems.map { it.id }.toSet()
                            if (Build.VERSION.SDK_INT >= 30) {
                                runCatching {
                                    pendingSafeDeleteIds = ids
                                    val sender = MediaStore.createDeleteRequest(
                                        ctx.contentResolver,
                                        res.pendingLocalItems.map { it.uri },
                                    ).intentSender
                                    deleteSafeLocalLauncher.launch(IntentSenderRequest.Builder(sender).build())
                                }.onFailure {
                                    pendingSafeDeleteIds = emptySet()
                                    closeViewerOnDelete = false
                                    Toast.makeText(ctx, "Gagal meminta izin hapus: ${it.message}", Toast.LENGTH_SHORT).show()
                                }
                            } else {
                                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                    res.pendingLocalItems.forEach { m -> runCatching { ctx.contentResolver.delete(m.uri, null, null) } }
                                }
                                vm.removeLocalIds(ids)
                                selection = emptySet()
                                if (closeViewerOnDelete) viewer = null
                                closeViewerOnDelete = false
                                vm.refresh()
                                Toast.makeText(ctx, "${ids.size} media lokal dihapus", Toast.LENGTH_SHORT).show()
                            }
                        } else {
                            selection = emptySet()
                            closeViewerOnDelete = false
                        }
                    }
                },
            )
        }

        // Mini HUD RAM Melayang opsional (dikendalikan sakelar debug_ram_hud)
        if (settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.DEBUG_RAM_HUD)) {
            var hudSnap by remember { mutableStateOf(com.nexoracloud.app.util.RamMonitor.capture(ctx)) }
            LaunchedEffect(Unit) {
                while (true) {
                    hudSnap = com.nexoracloud.app.util.RamMonitor.capture(ctx)
                    kotlinx.coroutines.delay(1500L)
                }
            }
            val pssMb = hudSnap.appPssKb / 1024
            val jvmMb = hudSnap.jvmUsedBytes / (1024 * 1024)
            GlassSurface(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = bars.calculateTopPadding() + 8.dp, end = 12.dp)
                    .pressable { route = "debug" }
                    .testTag("mini_ram_hud"),
                shape = CircleShape,
                strong = true,
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(if (hudSnap.lowMemory) androidx.compose.ui.graphics.Color(0xFFEF4444) else androidx.compose.ui.graphics.Color(0xFF10B981)),
                    )
                    Text(
                        "RAM ${pssMb}M • JVM ${jvmMb}M",
                        color = t.palette.text,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.sp,
                    )
                }
            }
        }

        // Tombol Debug Melayang (Draggable) opsional (dikendalikan sakelar floating_debug_button)
        if (settings.featureEnabled(com.nexoracloud.app.data.FeatureSwitches.FLOATING_DEBUG_BUTTON) && route != "debug") {
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val density = LocalDensity.current
                val maxW = with(density) { maxWidth.toPx() }
                val maxH = with(density) { maxHeight.toPx() }
                val fabSizePx = with(density) { 52.dp.toPx() }
                var offsetX by remember { mutableFloatStateOf((maxW - fabSizePx - with(density) { 16.dp.toPx() }).coerceAtLeast(0f)) }
                var offsetY by remember { mutableFloatStateOf((maxH * 0.62f).coerceAtLeast(0f)) }

                GlassSurface(
                    modifier = Modifier
                        .offset { IntOffset(offsetX.roundToInt(), offsetY.roundToInt()) }
                        .defaultMinSize(minWidth = 52.dp, minHeight = 52.dp)
                        .pointerInput(maxW, maxH) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                offsetX = (offsetX + drag.x).coerceIn(0f, (maxW - fabSizePx).coerceAtLeast(0f))
                                offsetY = (offsetY + drag.y).coerceIn(0f, (maxH - fabSizePx).coerceAtLeast(0f))
                            }
                        }
                        .pressable { route = "debug" }
                        .testTag("floating_debug_button"),
                    shape = CircleShape,
                    strong = true,
                ) {
                    Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Rounded.BugReport,
                            contentDescription = "Buka Debug Center",
                            tint = t.accent,
                            modifier = Modifier.size(24.dp),
                        )
                    }
                }
            }
        }

        // Kunci aplikasi
        AnimatedVisibility(visible = locked, enter = fadeIn(), exit = fadeOut()) {
            Box(Modifier.fillMaxSize()) {
                LockBackdrop()
                val appName = AppIdentityManager.effectiveAppName(settings)
                EmptyState(Icons.Rounded.Lock, "$appName terkunci", "Verifikasi dengan sidik jari, wajah, atau kunci layar untuk melanjutkan.", "Buka kunci", onAction = { unlockWithBiometric() })
            }
        }
    }
}
