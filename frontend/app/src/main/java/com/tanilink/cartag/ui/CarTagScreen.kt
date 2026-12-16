package com.tanilink.cartag.ui

import android.Manifest
import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.ManageSearch
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.ScreenRotation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.tanilink.cartag.R
import com.tanilink.cartag.data.remote.CarTagDto
import com.tanilink.cartag.data.remote.SimilarCarMatchDto
import com.tanilink.cartag.data.remote.VideoJobDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL

private object SnapshotBitmapCache {
    private val maxKb = (Runtime.getRuntime().maxMemory() / 1024L / 8L).toInt().coerceIn(8 * 1024, 32 * 1024)
    private val cache = object : LruCache<String, Bitmap>(maxKb) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }

    private fun diskFile(ctx: android.content.Context, url: String): File {
        val dir = File(ctx.filesDir, "snapshots_cache").apply { mkdirs() }
        val hash = url.hashCode().toUInt().toString(16) + "_" + url.substringAfterLast('/', "snap")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
        return File(dir, "$hash.jpg")
    }

    fun getMemory(url: String?): Bitmap? = if (url.isNullOrBlank()) null else cache.get(url)

    suspend fun getOrLoad(ctx: android.content.Context, url: String?): Bitmap? {
        if (url.isNullOrBlank()) return null
        cache.get(url)?.let { return it }

        return withContext(Dispatchers.IO) {
            val file = diskFile(ctx, url)
            if (file.exists() && file.length() > 0L) {
                val diskBmp = runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
                if (diskBmp != null) {
                    cache.put(url, diskBmp)
                    return@withContext diskBmp
                }
            }
            val bytes = runCatching { URL(url).openStream().use { it.readBytes() } }.getOrNull()
                ?: return@withContext null
            val netBmp = runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }.getOrNull()
                ?: return@withContext null
            runCatching { file.writeBytes(bytes) }
            cache.put(url, netBmp)
            netBmp
        }
    }
}

private enum class NavTab(val label: String) {
    DETECT("Deteksi"),
    RESULTS("Hasil & Re-ID"),
    SIMILAR("Cari Mirip"),
    HISTORY("Riwayat")
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CarTagApp(
    isDarkTheme: Boolean = true,
    onToggleTheme: () -> Unit = {},
    vm: CarTagViewModel = viewModel()
) {
    val state by vm.uiState.collectAsState()
    var currentTab by remember { mutableStateOf(NavTab.DETECT) }
    var showServerDialog by remember { mutableStateOf(false) }
    var fullscreenVideoUrl by rememberSaveable { mutableStateOf<String?>(null) }
    var isFullscreenLandscape by rememberSaveable { mutableStateOf(false) }

    val context = LocalContext.current
    val activity = context as? Activity
    val view = LocalView.current

    DisposableEffect(state.isProcessing) {
        if (state.isProcessing) {
            activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            view.keepScreenOn = true
        } else {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            view.keepScreenOn = false
        }
        onDispose {
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            view.keepScreenOn = false
        }
    }

    fun exitFullscreen() {
        fullscreenVideoUrl = null
        isFullscreenLandscape = false
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    // Track seen counts so badges disappear once the user opens that tab
    var seenResultsJobId by remember { mutableLongStateOf(-1L) }
    var seenResultsCount by remember { mutableIntStateOf(0) }
    var seenHistoryCount by remember { mutableIntStateOf(0) }

    val activeJobId = state.currentJob?.id ?: -1L
    val activeVehicles = state.currentJob?.totalVehicles ?: 0
    val historyCount = state.savedLocalJobs.size

    LaunchedEffect(currentTab, activeJobId, activeVehicles, historyCount) {
        if (currentTab == NavTab.RESULTS) {
            seenResultsJobId = activeJobId
            seenResultsCount = activeVehicles
        }
        if (currentTab == NavTab.HISTORY) {
            seenHistoryCount = historyCount
            vm.syncHistoryWithServer()
        }
        if (currentTab == NavTab.SIMILAR) {
            vm.loadAllHistoryTags()
        }
    }

    val showResultsBadge = currentTab != NavTab.RESULTS &&
        activeVehicles > 0 &&
        (activeJobId != seenResultsJobId || activeVehicles != seenResultsCount)

    val showHistoryBadge = currentTab != NavTab.HISTORY &&
        historyCount > seenHistoryCount

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) vm.onVideoSelected(uri)
    }

    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var pendingCameraName by remember { mutableStateOf<String?>(null) }

    val cameraVideoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CaptureVideo()
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            vm.onVideoSelected(uri, pendingCameraName)
            currentTab = NavTab.DETECT
        }
    }

    fun launchCameraRecorder() {
        val recDir = File(context.cacheDir, "recordings").apply { mkdirs() }
        val fileName = "rekam_${System.currentTimeMillis()}.mp4"
        val outFile = File(recDir, fileName)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", outFile)
        pendingCameraUri = uri
        pendingCameraName = fileName
        cameraVideoLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) launchCameraRecorder()
    }

    fun onRecordCameraClick() {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (granted) {
            launchCameraRecorder()
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    val colors = MaterialTheme.colorScheme

    Scaffold(
        containerColor = colors.background,
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.surface,
                    titleContentColor = colors.onSurface
                ),
                title = {
                    Column {
                        Text("CarTag ID", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(RoundedCornerShape(50))
                                    .background(if (state.isGpuOnline) colors.primary else colors.tertiary)
                            )
                            Text(
                                state.healthText,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                },
                actions = {
                    IconButton(onClick = onToggleTheme) {
                        Icon(
                            imageVector = if (isDarkTheme) Icons.Default.LightMode else Icons.Default.DarkMode,
                            contentDescription = if (isDarkTheme) "Light Mode" else "Dark Mode",
                            tint = colors.onSurface
                        )
                    }
                    IconButton(onClick = { showServerDialog = true }) {
                        Icon(Icons.Default.Settings, contentDescription = "Pengaturan Server", tint = colors.onSurface)
                    }
                }
            )
        },
        bottomBar = {
            val job = state.currentJob
            val rawProgress = if (job != null && job.totalFrames > 0) {
                (job.processedFrames.toFloat() / job.totalFrames.toFloat()).coerceIn(0f, 1f)
            } else 0f
            val animatedProgress by animateFloatAsState(
                targetValue = if (state.isProcessing) rawProgress.coerceAtLeast(0.06f) else 0f,
                label = "rekamRingProgress"
            )

            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.BottomCenter
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    HorizontalDivider(color = colors.outlineVariant, thickness = 1.dp)
                    Surface(color = colors.surfaceVariant) {
                        ContinuousTickerText(
                            text = state.statusText,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(32.dp)
                        )
                    }
                    HorizontalDivider(color = colors.outlineVariant, thickness = 0.5.dp)

                    NavigationBar(
                        containerColor = colors.surface,
                        tonalElevation = 0.dp
                    ) {
                        NavigationBarItem(
                            selected = currentTab == NavTab.DETECT,
                            onClick = { currentTab = NavTab.DETECT },
                            icon = { Icon(Icons.Default.Videocam, contentDescription = null) },
                            label = { Text(NavTab.DETECT.label, maxLines = 1) }
                        )
                        NavigationBarItem(
                            selected = currentTab == NavTab.RESULTS,
                            onClick = { currentTab = NavTab.RESULTS },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (showResultsBadge) {
                                            Badge { Text("$activeVehicles") }
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.DirectionsCar, contentDescription = null)
                                }
                            },
                            label = { Text("Hasil", maxLines = 1) }
                        )
                        Spacer(modifier = Modifier.weight(1f))
                        NavigationBarItem(
                            selected = currentTab == NavTab.SIMILAR,
                            onClick = { currentTab = NavTab.SIMILAR },
                            icon = { Icon(Icons.Default.ManageSearch, contentDescription = null) },
                            label = { Text(NavTab.SIMILAR.label, maxLines = 1) }
                        )
                        NavigationBarItem(
                            selected = currentTab == NavTab.HISTORY,
                            onClick = { currentTab = NavTab.HISTORY },
                            icon = {
                                BadgedBox(
                                    badge = {
                                        if (showHistoryBadge) {
                                            val diff = historyCount - seenHistoryCount
                                            Badge { Text("$diff") }
                                        }
                                    }
                                ) {
                                    Icon(Icons.Default.History, contentDescription = null)
                                }
                            },
                            label = { Text(NavTab.HISTORY.label, maxLines = 1) }
                        )
                    }
                }

                // Prominent floating center Camera Record button whose top ring aligns flush with the status strip top edge
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                ) {
                    Box(
                        modifier = Modifier
                            .size(78.dp)
                            .clickable(onClick = ::onRecordCameraClick),
                        contentAlignment = Alignment.Center
                    ) {
                        val trackColor = colors.outlineVariant
                        val activeColor = colors.primary
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val strokePx = 5.dp.toPx()
                            val inset = strokePx / 2f
                            val arcSize = androidx.compose.ui.geometry.Size(
                                size.width - strokePx,
                                size.height - strokePx
                            )
                            drawArc(
                                color = trackColor,
                                startAngle = 0f,
                                sweepAngle = 360f,
                                useCenter = false,
                                topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                                size = arcSize,
                                style = Stroke(width = strokePx, cap = StrokeCap.Round)
                            )
                            if (animatedProgress > 0f) {
                                drawArc(
                                    color = activeColor,
                                    startAngle = -90f,
                                    sweepAngle = 360f * animatedProgress,
                                    useCenter = false,
                                    topLeft = androidx.compose.ui.geometry.Offset(inset, inset),
                                    size = arcSize,
                                    style = Stroke(width = strokePx, cap = StrokeCap.Round)
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .size(64.dp)
                                .shadow(8.dp, CircleShape, ambientColor = colors.primary, spotColor = colors.primary)
                                .clip(CircleShape)
                                .border(2.dp, colors.surface, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_background),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            Image(
                                painter = painterResource(R.drawable.ic_launcher_foreground),
                                contentDescription = "Rekam Video dengan Kamera",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "Rekam",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.primary
                    )
                }
            }
        }
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = vm::refreshAll,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (currentTab) {
                NavTab.DETECT -> DetectAndPreviewScreen(
                    state = state,
                    isFullscreenActive = fullscreenVideoUrl != null,
                    onOpenFullscreen = { url -> fullscreenVideoUrl = url },
                    onPickFile = { videoPicker.launch("video/*") },
                    onConfidenceChange = vm::setConfidence,
                    onDetectFpsChange = vm::setDetectFps,
                    onReidThresholdChange = vm::setReidThreshold,
                    onProcess = vm::processSelectedVideo
                )

                NavTab.RESULTS -> ResultsAndReidScreen(
                    state = state
                )

                NavTab.SIMILAR -> SimilarSearchScreen(
                    state = state,
                    onSelectTarget = vm::selectSimilarTarget,
                    onTopKChange = vm::setSimilarTopK,
                    onMinCosineChange = vm::setSimilarMinCosine,
                    onSearch = vm::searchSimilarVehicles
                )

                NavTab.HISTORY -> EncryptedHistoryScreen(
                    cipherVersion = state.cipherVersion,
                    jobs = state.savedLocalJobs,
                    onSelectJob = {
                        vm.loadLocalJob(it)
                        currentTab = NavTab.DETECT
                    },
                    onDeleteJob = vm::deleteLocalJob
                )
            }
        }
    }

    if (fullscreenVideoUrl != null) {
        BackHandler { exitFullscreen() }
        DisposableEffect(view, fullscreenVideoUrl) {
            val window = activity?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            }
            onDispose {
                val w = activity?.window
                if (w != null) {
                    WindowCompat.getInsetsController(w, view)
                        .show(WindowInsetsCompat.Type.systemBars())
                }
            }
        }

        FullscreenVideoOverlay(
            videoUrl = fullscreenVideoUrl!!,
            isLandscape = isFullscreenLandscape,
            onToggleOrientation = {
                val next = !isFullscreenLandscape
                isFullscreenLandscape = next
                activity?.requestedOrientation = if (next) {
                    ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
                } else {
                    ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                }
            },
            onExit = { exitFullscreen() }
        )
    }

    if (showServerDialog) {
        var urlInput by remember { mutableStateOf(state.serverUrl) }
        AlertDialog(
            onDismissRequest = { showServerDialog = false },
            title = { Text("Alamat Backend Laravel") },
            text = {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Base URL (mis. http://192.168.1.4:8000)") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    vm.updateServerUrl(urlInput)
                    showServerDialog = false
                }) { Text("Simpan") }
            },
            dismissButton = {
                TextButton(onClick = { showServerDialog = false }) { Text("Batal") }
            }
        )
    }
}

@Composable
private fun DetectAndPreviewScreen(
    state: CarTagUiState,
    isFullscreenActive: Boolean,
    onOpenFullscreen: (String) -> Unit,
    onPickFile: () -> Unit,
    onConfidenceChange: (Float) -> Unit,
    onDetectFpsChange: (Int) -> Unit,
    onReidThresholdChange: (Float) -> Unit,
    onProcess: () -> Unit
) {
    val job = state.currentJob
    val colors = MaterialTheme.colorScheme

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(title = "AREA MASUKAN VIDEO") {
                Text(
                    state.selectedVideoName,
                    color = colors.onSurface,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(
                        onClick = onPickFile,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.VideoFile, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pilih File")
                    }
                    Button(
                        onClick = onProcess,
                        enabled = state.selectedVideoUri != null && !state.isProcessing,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary
                        ),
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Proses", fontWeight = FontWeight.Bold)
                    }
                }
                Spacer(Modifier.height(12.dp))
                Text(
                    "Confidence Threshold: ${"%.2f".format(state.confidenceThreshold)}",
                    color = colors.secondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 6.dp)
                ) {
                    listOf(0.25f, 0.50f, 0.75f).forEach { preset ->
                        FilterChip(
                            selected = kotlin.math.abs(state.confidenceThreshold - preset) < 0.01f,
                            onClick = { onConfidenceChange(preset) },
                            label = { Text("%.2f".format(preset)) }
                        )
                    }
                }
                Slider(
                    value = state.confidenceThreshold,
                    onValueChange = onConfidenceChange,
                    valueRange = 0.10f..0.90f
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Deteksi Frame / Detik: ${state.detectFps} / ${state.maxVideoFps} fps",
                    color = colors.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Slider(
                    value = state.detectFps.toFloat(),
                    onValueChange = { onDetectFpsChange(kotlin.math.round(it).toInt()) },
                    valueRange = 1f..state.maxVideoFps.toFloat().coerceAtLeast(1f),
                    steps = (state.maxVideoFps - 2).coerceAtLeast(0)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    "Ambang Re-ID Otomatis (Cosine): ${"%.2f".format(state.reidThreshold)}",
                    color = colors.secondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Slider(
                    value = state.reidThreshold,
                    onValueChange = onReidThresholdChange,
                    valueRange = 0.50f..0.95f
                )
            }
        }

        item {
            SectionCard(title = "PRATINJAU VIDEO & DETEKSI") {
                val resolvedUrl = remember(job?.videoUrl, state.serverUrl) {
                    resolveVideoUrl(job?.videoUrl, state.serverUrl)
                }
                if (resolvedUrl != null) {
                    if (!isFullscreenActive) {
                        AnnotatedVideoPlayer(
                            videoUrl = resolvedUrl,
                            onOpenFullscreen = { onOpenFullscreen(resolvedUrl) }
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(220.dp)
                                .background(Color.Black, RoundedCornerShape(10.dp))
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Resolusi: ${job?.resolution ?: "-"} • FPS Video: ${job?.fpsInput ?: "-"}",
                        color = colors.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(200.dp)
                            .background(colors.surfaceVariant, RoundedCornerShape(10.dp))
                            .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "Pratinjau video beranotasi akan tampil setelah pemrosesan GPU selesai.",
                            color = colors.onSurfaceVariant,
                            fontSize = 12.sp,
                            modifier = Modifier.padding(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ResultsAndReidScreen(
    state: CarTagUiState
) {
    val job = state.currentJob
    val colors = MaterialTheme.colorScheme
    val tags = job?.carTags ?: emptyList()

    var targetTag by remember(tags) { mutableStateOf(tags.firstOrNull()) }
    var showTargetPicker by remember { mutableStateOf(false) }
    var compareAllHistory by remember { mutableStateOf(false) }
    var topK by remember { mutableIntStateOf(10) }
    var minCosine by remember { mutableFloatStateOf(0.0f) }
    var rankedMatches by remember(tags, targetTag, compareAllHistory) {
        mutableStateOf<List<Triple<CarTagDto, Double, String?>>?>(null)
    }
    var previewTag by remember { mutableStateOf<CarTagDto?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(title = "KINERJA SISTEM") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    MetricTile("FPS", "%.1f".format(job?.fpsProcessing ?: 0.0), Modifier.weight(1f))
                    MetricTile("Latensi (ms)", "%.1f".format(job?.avgLatencyMs ?: 0.0), Modifier.weight(1f))
                    MetricTile("Frame", "${job?.processedFrames ?: 0}", Modifier.weight(1f))
                }
            }
        }

        if (tags.isNotEmpty()) {
            item {
                SectionCard(title = "PENCOCOKAN RE-ID EMBEDDING") {
                    Text(
                        "Pilih 1 kendaraan target dari video ini, lalu atur cakupan pembandingan:",
                        color = colors.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    ReidSelectorCard(
                        label = "Mobil Target (Video Ini)",
                        tag = targetTag,
                        serverUrl = state.serverUrl,
                        modifier = Modifier.fillMaxWidth(),
                        onClick = { showTargetPicker = true },
                        onImageClick = { targetTag?.let { previewTag = it } }
                    )

                    Spacer(Modifier.height(10.dp))
                    Text("Bandingkan Terhadap:", fontSize = 11.sp, color = colors.onSurfaceVariant)
                    Spacer(Modifier.height(4.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = !compareAllHistory,
                            onClick = { compareAllHistory = false },
                            label = { Text("Video Ini Saja", fontSize = 12.sp, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                        FilterChip(
                            selected = compareAllHistory,
                            onClick = { compareAllHistory = true },
                            label = { Text("Seluruh Riwayat", fontSize = 12.sp, maxLines = 1) },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    Spacer(Modifier.height(8.dp))
                    Text(
                        "Top Kendaraan Ditampilkan: $topK",
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Slider(
                        value = topK.toFloat(),
                        onValueChange = { topK = kotlin.math.round(it).toInt().coerceIn(1, 50) },
                        valueRange = 1f..50f
                    )

                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Minimal Cosine Similarity: ${"%.2f".format(minCosine)}",
                        color = colors.primary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Slider(
                        value = minCosine,
                        onValueChange = { minCosine = it },
                        valueRange = 0.0f..0.95f
                    )

                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = {
                            val t = targetTag ?: return@Button
                            val pool: List<Pair<CarTagDto, String?>> = if (compareAllHistory) {
                                state.allHistoryTags
                                    .filter { it.tag.id != t.id }
                                    .map { it.tag to "Riwayat #${it.jobId}: ${it.jobFilename}" }
                            } else {
                                tags.filter { it.id != t.id }.map { it to null }
                            }
                            rankedMatches = pool
                                .map { (cand, src) -> Triple(cand, computeCosineSimilarity(t.reidEmbedding, cand.reidEmbedding), src) }
                                .filter { it.second >= minCosine }
                                .sortedByDescending { it.second }
                                .take(topK)
                        },
                        enabled = targetTag != null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (compareAllHistory) "Cocokkan ke Seluruh Riwayat" else "Cocokkan di Video Ini")
                    }

                    rankedMatches?.let { matches ->
                        Spacer(Modifier.height(10.dp))
                        if (matches.isEmpty()) {
                            Text(
                                "Tidak ada kendaraan pembanding yang memenuhi batas minimal cosine.",
                                fontSize = 12.sp,
                                color = colors.onSurfaceVariant
                            )
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                matches.forEachIndexed { idx, (cand, score, srcLabel) ->
                                    val isSame = score >= state.reidThreshold
                                    val barColor = if (isSame) colors.primary else colors.tertiary
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .background(colors.surfaceVariant, RoundedCornerShape(10.dp))
                                            .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
                                            .padding(10.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            VehicleSnapshotImage(
                                                snapshotUrl = resolveVideoUrl(cand.snapshotUrl, state.serverUrl),
                                                modifier = Modifier
                                                    .size(width = 64.dp, height = 48.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .clickable(enabled = cand.snapshotUrl != null) { previewTag = cand }
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    "#${idx + 1} ${cand.cartagCode} (${cand.trackId})",
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 13.sp,
                                                    color = colors.onSurface
                                                )
                                                Text(
                                                    "${cand.vehicleType.uppercase()} • ${cand.plateNumber}",
                                                    fontSize = 11.sp,
                                                    color = colors.onSurfaceVariant,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                                if (srcLabel != null) {
                                                    Text(
                                                        srcLabel,
                                                        fontSize = 10.sp,
                                                        color = colors.secondary,
                                                        maxLines = 1,
                                                        overflow = TextOverflow.Ellipsis
                                                    )
                                                }
                                            }
                                            Column(horizontalAlignment = Alignment.End) {
                                                Text(
                                                    "%.4f".format(score),
                                                    fontWeight = FontWeight.Bold,
                                                    fontSize = 14.sp,
                                                    color = barColor
                                                )
                                                Text(
                                                    if (isSame) "Mobil Sama" else "Mobil Berbeda",
                                                    fontSize = 10.sp,
                                                    color = barColor
                                                )
                                            }
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        LinearProgressIndicator(
                                            progress = { score.toFloat().coerceIn(0f, 1f) },
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(6.dp)
                                                .clip(RoundedCornerShape(999.dp)),
                                            color = barColor,
                                            trackColor = colors.outlineVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            SectionCard(title = "TABEL CARTAG ID (${tags.size} MOBIL)") {
                if (tags.isEmpty()) {
                    Text("Belum ada mobil terdeteksi.", color = colors.onSurfaceVariant, fontSize = 12.sp)
                }
            }
        }

        items(tags, key = { "${it.id}_${it.cartagCode}" }) { tag ->
            CarTagRow(
                tag = tag,
                serverUrl = state.serverUrl,
                onImageClick = { previewTag = tag }
            )
        }
    }

    if (showTargetPicker) {
        ReidSearchBottomSheet(
            title = "Pilih Mobil Target (Video Ini)",
            tags = tags,
            serverUrl = state.serverUrl,
            onSelect = { chosen ->
                targetTag = chosen
                showTargetPicker = false
            },
            onDismiss = { showTargetPicker = false }
        )
    }

    if (previewTag != null) {
        SnapshotPreviewDialog(
            tag = previewTag!!,
            serverUrl = state.serverUrl,
            onDismiss = { previewTag = null }
        )
    }
}

private fun computeCosineSimilarity(a: List<Double>?, b: List<Double>?): Double {
    if (a.isNullOrEmpty() || b.isNullOrEmpty() || a.size != b.size) return 0.0
    var dot = 0.0
    var na = 0.0
    var nb = 0.0
    for (i in a.indices) {
        dot += a[i] * b[i]
        na += a[i] * a[i]
        nb += b[i] * b[i]
    }
    val denom = kotlin.math.sqrt(na) * kotlin.math.sqrt(nb)
    return if (denom > 1e-8) dot / denom else 0.0
}

@Composable
private fun ReidSelectorCard(
    label: String,
    tag: CarTagDto?,
    serverUrl: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
    onImageClick: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .background(colors.surfaceVariant, RoundedCornerShape(10.dp))
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(10.dp)
    ) {
        Text(label, fontSize = 10.sp, color = colors.secondary, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(6.dp))
        VehicleSnapshotImage(
            snapshotUrl = resolveVideoUrl(tag?.snapshotUrl, serverUrl),
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp)
                .clip(RoundedCornerShape(8.dp))
                .clickable(enabled = tag?.snapshotUrl != null, onClick = onImageClick)
        )
        Spacer(Modifier.height(6.dp))
        Text(
            tag?.cartagCode ?: "Pilih...",
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            if (tag != null) "${tag.vehicleType.uppercase()} • ${tag.plateNumber}" else "Ketuk untuk cari",
            fontSize = 11.sp,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReidSearchBottomSheet(
    title: String,
    tags: List<CarTagDto>,
    serverUrl: String,
    onSelect: (CarTagDto) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf("SEMUA") }

    val availableTypes = remember(tags) {
        listOf("SEMUA") + tags.map { it.vehicleType.uppercase() }.distinct().sorted()
    }

    val filtered = remember(tags, query, selectedType) {
        val q = query.trim().lowercase()
        tags.filter { t ->
            val typeOk = selectedType == "SEMUA" || t.vehicleType.equals(selectedType, ignoreCase = true)
            val queryOk = q.isEmpty() ||
                t.cartagCode.lowercase().contains(q) ||
                t.trackId.lowercase().contains(q) ||
                t.plateNumber.lowercase().contains(q) ||
                t.vehicleType.lowercase().contains(q)
            typeOk && queryOk
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.80f)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
                Text("${filtered.size} / ${tags.size} ID", fontSize = 12.sp, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Hapus")
                        }
                    }
                },
                placeholder = { Text("Cari CT-0001, nopol (B 1234), track T1, atau tipe...") },
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                availableTypes.forEach { t ->
                    FilterChip(
                        selected = selectedType == t,
                        onClick = { selectedType = t },
                        label = { Text(t, fontSize = 11.sp) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filtered, key = { "${it.id}_${it.cartagCode}" }) { tag ->
                    Box(modifier = Modifier.clickable { onSelect(tag) }) {
                        CarTagRow(tag = tag, serverUrl = serverUrl)
                    }
                }
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SimilarSearchScreen(
    state: CarTagUiState,
    onSelectTarget: (HistoryCarTagItem) -> Unit,
    onTopKChange: (Int) -> Unit,
    onMinCosineChange: (Float) -> Unit,
    onSearch: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val target = state.selectedSimilarTarget
    var showTargetPicker by remember { mutableStateOf(false) }
    var previewSnapshot by remember { mutableStateOf<CarTagDto?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            SectionCard(title = "CARI KEMIRIPAN LINTAS SEMUA RIWAYAT") {
                Text(
                    "Pilih satu kendaraan dari seluruh riwayat (${state.allHistoryTags.size} kendaraan tersedia):",
                    color = colors.onSurfaceVariant,
                    fontSize = 11.sp
                )
                Spacer(Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(colors.surfaceVariant, RoundedCornerShape(10.dp))
                        .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
                        .clickable(enabled = state.allHistoryTags.isNotEmpty()) { showTargetPicker = true }
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    VehicleSnapshotImage(
                        snapshotUrl = resolveVideoUrl(target?.tag?.snapshotUrl, state.serverUrl),
                        modifier = Modifier
                            .size(60.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(enabled = target?.tag?.snapshotUrl != null) {
                                target?.tag?.let { previewSnapshot = it }
                            }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            target?.let { "${it.tag.cartagCode} (${it.tag.trackId}) • ${it.tag.plateNumber}" }
                                ?: "Belum ada kendaraan",
                            color = colors.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            target?.let { "${it.tag.vehicleType.uppercase()} • Riwayat #${it.jobId}: ${it.jobFilename}" }
                                ?: "Proses video terlebih dahulu",
                            color = colors.secondary,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Default.Search, contentDescription = "Pilih Kendaraan", tint = colors.primary)
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    "Top Kendaraan Ditampilkan: ${state.similarTopK}",
                    color = colors.secondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(top = 6.dp)
                ) {
                    listOf(5, 10, 20, 50).forEach { k ->
                        FilterChip(
                            selected = state.similarTopK == k,
                            onClick = { onTopKChange(k) },
                            label = { Text("Top $k", maxLines = 1, softWrap = false) }
                        )
                    }
                }
                Slider(
                    value = state.similarTopK.toFloat(),
                    onValueChange = { onTopKChange(kotlin.math.round(it).toInt()) },
                    valueRange = 1f..50f
                )

                Spacer(Modifier.height(4.dp))
                Text(
                    "Minimal Cosine Similarity: ${"%.2f".format(state.similarMinCosine)}",
                    color = colors.primary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Slider(
                    value = state.similarMinCosine,
                    onValueChange = onMinCosineChange,
                    valueRange = 0.0f..0.95f
                )

                Spacer(Modifier.height(6.dp))
                Button(
                    onClick = onSearch,
                    enabled = target != null && !state.isSearchingSimilar,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Default.ManageSearch, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (state.isSearchingSimilar) "Mencari..." else "Cari Kemiripan Cosine Tertinggi")
                }
            }
        }

        item {
            SectionCard(title = "HASIL PENCARIAN (${state.similarResults.size} KENDARAAN)") {
                if (state.similarResults.isEmpty()) {
                    Text(
                        "Tekan tombol cari untuk menampilkan kendaraan dengan cosine tertinggi di seluruh riwayat.",
                        color = colors.onSurfaceVariant,
                        fontSize = 12.sp
                    )
                }
            }
        }

        items(state.similarResults.indices.toList(), key = { idx ->
            val m = state.similarResults[idx]
            "${m.videoJobId}_${m.id}_${m.cartagCode}_$idx"
        }) { idx ->
            val match = state.similarResults[idx]
            SimilarMatchCard(
                rank = idx + 1,
                match = match,
                serverUrl = state.serverUrl,
                onImageClick = {
                    previewSnapshot = CarTagDto(
                        id = match.id,
                        cartagCode = match.cartagCode,
                        trackId = match.trackId,
                        vehicleType = match.vehicleType,
                        vehicleTypeConfidence = match.vehicleTypeConfidence,
                        plateNumber = match.plateNumber,
                        plateConfidence = match.plateConfidence,
                        reidEmbedding = null,
                        firstFrame = 0,
                        lastFrame = 0,
                        snapshotUrl = match.snapshotUrl
                    )
                }
            )
        }
    }

    if (showTargetPicker) {
        HistoryTargetSearchBottomSheet(
            items = state.allHistoryTags,
            serverUrl = state.serverUrl,
            onSelect = { chosen ->
                onSelectTarget(chosen)
                showTargetPicker = false
            },
            onDismiss = { showTargetPicker = false }
        )
    }

    if (previewSnapshot != null) {
        SnapshotPreviewDialog(
            tag = previewSnapshot!!,
            serverUrl = state.serverUrl,
            onDismiss = { previewSnapshot = null }
        )
    }
}

@Composable
private fun SimilarMatchCard(
    rank: Int,
    match: SimilarCarMatchDto,
    serverUrl: String,
    onImageClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val scoreColor = if (match.isSameVehicle) colors.primary else colors.tertiary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface, RoundedCornerShape(12.dp))
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            VehicleSnapshotImage(
                snapshotUrl = resolveVideoUrl(match.snapshotUrl, serverUrl),
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(enabled = match.snapshotUrl != null, onClick = onImageClick)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "#$rank • ${match.cartagCode} (${match.trackId})",
                    color = colors.onSurface,
                    fontWeight = FontWeight.Bold,
                    fontSize = 13.sp
                )
                Text(
                    "${match.vehicleType.uppercase()} • ${match.plateNumber}",
                    color = colors.secondary,
                    fontSize = 11.sp
                )
                Text(
                    "Riwayat #${match.videoJobId}: ${match.jobFilename}",
                    color = colors.onSurfaceVariant,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "%.4f".format(match.cosineSimilarity),
                    color = scoreColor,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp
                )
                Text(
                    if (match.isSameVehicle) "Sama" else "Mirip",
                    color = scoreColor,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { match.cosineSimilarity.toFloat().coerceIn(0f, 1f) },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(999.dp)),
            color = scoreColor,
            trackColor = colors.outlineVariant
        )
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryTargetSearchBottomSheet(
    items: List<HistoryCarTagItem>,
    serverUrl: String,
    onSelect: (HistoryCarTagItem) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var query by remember { mutableStateOf("") }
    var selectedType by remember { mutableStateOf("SEMUA") }

    val availableTypes = remember(items) {
        listOf("SEMUA") + items.map { it.tag.vehicleType.uppercase() }.distinct().sorted()
    }

    val filtered = remember(items, query, selectedType) {
        val q = query.trim().lowercase()
        items.filter { item ->
            val t = item.tag
            val typeOk = selectedType == "SEMUA" || t.vehicleType.equals(selectedType, ignoreCase = true)
            val queryOk = q.isEmpty() ||
                t.cartagCode.lowercase().contains(q) ||
                t.plateNumber.lowercase().contains(q) ||
                t.vehicleType.lowercase().contains(q) ||
                item.jobFilename.lowercase().contains(q)
            typeOk && queryOk
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = colors.surface) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.82f)
                .padding(horizontal = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Pilih Kendaraan Target", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.onSurface)
                Text("${filtered.size} / ${items.size}", fontSize = 12.sp, color = colors.onSurfaceVariant)
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = { query = "" }) {
                            Icon(Icons.Default.Close, contentDescription = "Hapus")
                        }
                    }
                },
                placeholder = { Text("Cari CT-xxxx, nopol, tipe, atau nama video...") },
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                availableTypes.forEach { t ->
                    FilterChip(
                        selected = selectedType == t,
                        onClick = { selectedType = t },
                        label = { Text(t, fontSize = 11.sp) }
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(bottom = 24.dp)
            ) {
                items(filtered.indices.toList(), key = { idx ->
                    val it = filtered[idx]
                    "${it.jobId}_${it.tag.id}_${it.tag.cartagCode}_$idx"
                }) { idx ->
                    val item = filtered[idx]
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(item) }
                    ) {
                        CarTagRow(tag = item.tag, serverUrl = serverUrl)
                        Text(
                            "Riwayat #${item.jobId}: ${item.jobFilename}",
                            fontSize = 10.sp,
                            color = colors.onSurfaceVariant,
                            modifier = Modifier.padding(start = 6.dp, top = 2.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EncryptedHistoryScreen(
    cipherVersion: String,
    jobs: List<VideoJobDto>,
    onSelectJob: (VideoJobDto) -> Unit,
    onDeleteJob: (VideoJobDto) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    var jobToDelete by remember { mutableStateOf<VideoJobDto?>(null) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Card(colors = CardDefaults.cardColors(containerColor = colors.surfaceVariant)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Default.Lock, contentDescription = null, tint = colors.primary)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "Database SQLite Terenkripsi Aktif",
                            color = colors.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                        Text(
                            "$cipherVersion • Kunci AES-256-GCM di Android Keystore",
                            color = colors.onSurfaceVariant,
                            fontSize = 11.sp
                        )
                    }
                }
            }
        }

        if (jobs.isEmpty()) {
            item {
                Text(
                    "Belum ada hasil tersimpan di database lokal terenkripsi.",
                    color = colors.onSurfaceVariant,
                    fontSize = 13.sp
                )
            }
        } else {
            items(jobs, key = { it.id }) { job ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, colors.outlineVariant, RoundedCornerShape(12.dp))
                        .clickable { onSelectJob(job) }
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                job.originalFilename,
                                color = colors.onSurface,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${job.totalVehicles} mobil • ${"%.1f".format(job.fpsProcessing)} FPS • ${"%.1f".format(job.avgLatencyMs)} ms",
                                color = colors.primary,
                                fontSize = 12.sp
                            )
                        }
                        IconButton(onClick = { jobToDelete = job }) {
                            Icon(
                                Icons.Default.DeleteOutline,
                                contentDescription = "Hapus riwayat",
                                tint = colors.error
                            )
                        }
                    }
                }
            }
        }
    }

    if (jobToDelete != null) {
        val target = jobToDelete!!
        AlertDialog(
            onDismissRequest = { jobToDelete = null },
            title = { Text("Hapus Riwayat Deteksi?") },
            text = { Text("Riwayat \"${target.originalFilename}\" akan dihapus dari database terenkripsi dan server.") },
            confirmButton = {
                TextButton(onClick = {
                    onDeleteJob(target)
                    jobToDelete = null
                }) { Text("Hapus", color = colors.error) }
            },
            dismissButton = {
                TextButton(onClick = { jobToDelete = null }) { Text("Batal") }
            }
        )
    }
}

private fun resolveVideoUrl(rawUrl: String?, serverUrl: String): String? {
    if (rawUrl.isNullOrBlank()) return null
    val base = serverUrl.trimEnd('/')
    return when {
        rawUrl.startsWith("http://127.0.0.1:8000") -> rawUrl.replace("http://127.0.0.1:8000", base)
        rawUrl.startsWith("http://localhost:8000") -> rawUrl.replace("http://localhost:8000", base)
        rawUrl.startsWith("/") -> "$base$rawUrl"
        else -> rawUrl
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun AnnotatedVideoPlayer(
    videoUrl: String,
    onOpenFullscreen: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var playbackError by remember(videoUrl) { mutableStateOf<String?>(null) }

    val exoPlayer = remember(videoUrl) {
        ExoPlayer.Builder(context).build().apply {
            addListener(object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    playbackError = "Gagal memutar video: ${error.errorCodeName}"
                }
            })
            setMediaItem(MediaItem.fromUri(videoUrl))
            playWhenReady = false
            prepare()
        }
    }
    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    Column {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(Color.Black)
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = true
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) view.player = exoPlayer
                },
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .background(Color.Black.copy(alpha = 0.55f), RoundedCornerShape(8.dp))
            ) {
                IconButton(
                    onClick = onOpenFullscreen,
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(
                        Icons.Default.Fullscreen,
                        contentDescription = "Layar Penuh",
                        tint = Color.White,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
        if (playbackError != null) {
            Spacer(Modifier.height(6.dp))
            Text(playbackError!!, color = colors.error, fontSize = 11.sp)
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun FullscreenVideoOverlay(
    videoUrl: String,
    isLandscape: Boolean,
    onToggleOrientation: () -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val exoPlayer = remember(videoUrl) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(videoUrl))
            playWhenReady = true
            prepare()
        }
    }
    DisposableEffect(exoPlayer) {
        onDispose { exoPlayer.release() }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = true
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                }
            },
            update = { view ->
                if (view.player !== exoPlayer) view.player = exoPlayer
            },
            modifier = Modifier.fillMaxSize()
        )
        Row(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(12.dp)
                .background(Color.Black.copy(alpha = 0.65f), RoundedCornerShape(10.dp)),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            TextButton(onClick = onToggleOrientation) {
                Icon(Icons.Default.ScreenRotation, contentDescription = null, tint = Color.White)
                Spacer(Modifier.width(4.dp))
                Text(if (isLandscape) "Portrait" else "Landscape", color = Color.White, fontSize = 12.sp)
            }
            IconButton(onClick = onExit) {
                Icon(Icons.Default.FullscreenExit, contentDescription = "Keluar Fullscreen", tint = Color.White)
            }
        }
    }
}

@Composable
private fun ContinuousTickerText(
    text: String,
    color: Color,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val speedPxPerSec = remember(density) { with(density) { 48.dp.toPx() } }
    var containerWidth by remember { mutableIntStateOf(0) }
    var textWidth by remember { mutableIntStateOf(0) }
    val currentTextWidth by rememberUpdatedState(textWidth)
    var offsetX by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(containerWidth) {
        if (containerWidth <= 0) return@LaunchedEffect
        offsetX = containerWidth.toFloat()
        var lastTimeNanos = 0L
        while (true) {
            withFrameNanos { frameNanos ->
                if (lastTimeNanos != 0L) {
                    val dt = (frameNanos - lastTimeNanos) / 1_000_000_000f
                    offsetX -= speedPxPerSec * dt
                    val tw = currentTextWidth.coerceAtLeast(1)
                    if (offsetX < -tw.toFloat()) {
                        offsetX = containerWidth.toFloat()
                    }
                }
                lastTimeNanos = frameNanos
            }
        }
    }

    Box(
        modifier = modifier
            .clipToBounds()
            .onSizeChanged { containerWidth = it.width },
        contentAlignment = Alignment.CenterStart
    ) {
        Text(
            text = text,
            color = color,
            fontSize = 12.sp,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier
                .wrapContentWidth(unbounded = true)
                .onSizeChanged { textWidth = it.width }
                .offset { androidx.compose.ui.unit.IntOffset(offsetX.toInt(), 0) }
        )
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surface, RoundedCornerShape(14.dp))
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(14.dp))
            .padding(16.dp)
    ) {
        Text(title, color = colors.secondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = modifier
            .background(colors.surfaceVariant, RoundedCornerShape(10.dp))
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
            .padding(10.dp)
    ) {
        Text(label, color = colors.onSurfaceVariant, fontSize = 11.sp)
        Text(value, color = colors.primary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun VehicleSnapshotImage(snapshotUrl: String?, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    var bitmap by remember(snapshotUrl) { mutableStateOf(SnapshotBitmapCache.getMemory(snapshotUrl)) }

    LaunchedEffect(snapshotUrl) {
        bitmap = SnapshotBitmapCache.getOrLoad(context, snapshotUrl)
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!.asImageBitmap(),
            contentDescription = "Potongan Kendaraan",
            contentScale = ContentScale.Crop,
            modifier = modifier
        )
    } else {
        Box(
            modifier = modifier
                .background(colors.surface)
                .border(1.dp, colors.outlineVariant, RoundedCornerShape(8.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Default.DirectionsCar,
                contentDescription = null,
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(22.dp)
            )
        }
    }
}

@Composable
private fun SnapshotPreviewDialog(
    tag: CarTagDto,
    serverUrl: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val url = resolveVideoUrl(tag.snapshotUrl, serverUrl)
    var bitmap by remember(url) { mutableStateOf(SnapshotBitmapCache.getMemory(url)) }

    LaunchedEffect(url) {
        bitmap = SnapshotBitmapCache.getOrLoad(context, url)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .background(colors.surface, RoundedCornerShape(16.dp))
                .border(1.dp, colors.outlineVariant, RoundedCornerShape(16.dp))
                .padding(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "${tag.cartagCode} (${tag.trackId})",
                        color = colors.onSurface,
                        fontWeight = FontWeight.Bold,
                        fontSize = 15.sp
                    )
                    Text(
                        "${tag.vehicleType.uppercase()} • ${tag.plateNumber}",
                        color = colors.secondary,
                        fontSize = 12.sp
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Default.Close, contentDescription = "Tutup", tint = colors.onSurface)
                }
            }
            Spacer(Modifier.height(10.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 200.dp, max = 420.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                if (bitmap != null) {
                    Image(
                        bitmap = bitmap!!.asImageBitmap(),
                        contentDescription = tag.cartagCode,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    CircularProgressIndicator(color = colors.primary)
                }
            }
        }
    }
}

@Composable
private fun CarTagRow(
    tag: CarTagDto,
    serverUrl: String = "",
    onImageClick: (() -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant, RoundedCornerShape(10.dp))
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        VehicleSnapshotImage(
            snapshotUrl = resolveVideoUrl(tag.snapshotUrl, serverUrl),
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(8.dp))
                .let { mod ->
                    if (onImageClick != null && tag.snapshotUrl != null) {
                        mod.clickable(onClick = onImageClick)
                    } else mod
                }
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "${tag.cartagCode} (${tag.trackId})",
                color = colors.onSurface,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp
            )
            Text(
                "${tag.vehicleType.uppercase()} (${"%.0f".format(tag.vehicleTypeConfidence * 100)}%)",
                color = colors.secondary,
                fontSize = 11.sp
            )
        }
        Box(
            modifier = Modifier
                .background(Color(0xFF0F172A), RoundedCornerShape(6.dp))
                .border(1.dp, Color(0xFF334155), RoundedCornerShape(6.dp))
                .padding(horizontal = 8.dp, vertical = 4.dp)
        ) {
            Text(
                tag.plateNumber,
                color = Color(0xFFFBBF24),
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 12.sp
            )
        }
    }
}
