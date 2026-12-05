package com.tanilink.cartag.ui

import android.app.Activity
import android.content.pm.ActivityInfo
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
import com.tanilink.cartag.data.remote.CarTagDto
import com.tanilink.cartag.data.remote.VideoJobDto
import kotlin.math.sqrt

private enum class NavTab(val label: String) {
    DETECT("Deteksi"),
    RESULTS("Hasil & Re-ID"),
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
                        Text("CarTag ID", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text(
                            state.healthText,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (state.isGpuOnline) colors.primary else colors.tertiary
                        )
                    }
                },
                actions = {
                    AssistChip(
                        onClick = {},
                        leadingIcon = {
                            Icon(
                                Icons.Default.Lock,
                                contentDescription = "Encrypted",
                                tint = colors.primary,
                                modifier = Modifier.size(14.dp)
                            )
                        },
                        label = { Text("AES-256", fontSize = 11.sp, color = colors.primary) }
                    )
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
            Column {
                Surface(color = colors.surfaceVariant, tonalElevation = 2.dp) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                    ) {
                        val job = state.currentJob
                        val progress = if (job != null && job.totalFrames > 0) {
                            (job.processedFrames.toFloat() / job.totalFrames.toFloat()).coerceIn(0f, 1f)
                        } else 0f
                        if (state.isProcessing) {
                            LinearProgressIndicator(
                                progress = { progress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(bottom = 6.dp),
                                color = colors.primary,
                                trackColor = colors.outlineVariant
                            )
                        }
                        Text(
                            state.statusText,
                            color = colors.onSurfaceVariant,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                NavigationBar(containerColor = colors.surface) {
                    NavigationBarItem(
                        selected = currentTab == NavTab.DETECT,
                        onClick = { currentTab = NavTab.DETECT },
                        icon = { Icon(Icons.Default.Videocam, contentDescription = null) },
                        label = { Text(NavTab.DETECT.label) }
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
                        label = { Text(NavTab.RESULTS.label) }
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
                        label = { Text(NavTab.HISTORY.label) }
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
                    onProcess = vm::processSelectedVideo
                )

                NavTab.RESULTS -> ResultsAndReidScreen(
                    state = state,
                    onSaveLocal = { vm.saveCurrentJobEncrypted() },
                    onMatchReid = vm::matchReid
                )

                NavTab.HISTORY -> EncryptedHistoryScreen(
                    cipherVersion = state.cipherVersion,
                    jobs = state.savedLocalJobs,
                    onSelectJob = {
                        vm.loadLocalJob(it)
                        currentTab = NavTab.DETECT
                    }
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
    state: CarTagUiState,
    onSaveLocal: () -> Unit,
    onMatchReid: (CarTagDto, CarTagDto) -> Unit
) {
    val job = state.currentJob
    val colors = MaterialTheme.colorScheme
    val tags = job?.carTags ?: emptyList()

    var selectedA by remember(tags) { mutableStateOf(tags.firstOrNull()) }
    var selectedB by remember(tags) { mutableStateOf(tags.getOrNull(1) ?: tags.firstOrNull()) }
    var pickerTarget by remember { mutableStateOf<String?>(null) } // "A" or "B"

    val similarityScore = remember(selectedA, selectedB) {
        val a = selectedA
        val b = selectedB
        if (a != null && b != null) computeCosine(a, b) else null
    }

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
                if (job?.status == "completed") {
                    Spacer(Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = onSaveLocal,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Save, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Simpan Hasil ke SQLite Terenkripsi")
                    }
                }
            }
        }

        if (tags.size >= 2) {
            item {
                SectionCard(title = "PENCOCOKAN RE-ID EMBEDDING") {
                    Text(
                        "Pilih dua CarTag ID (mendukung pencarian ratusan–ribuan ID):",
                        color = colors.onSurfaceVariant,
                        fontSize = 11.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        ReidSelectorCard(
                            label = "Mobil A",
                            tag = selectedA,
                            modifier = Modifier.weight(1f),
                            onClick = { pickerTarget = "A" }
                        )
                        Icon(
                            Icons.AutoMirrored.Filled.CompareArrows,
                            contentDescription = null,
                            tint = colors.secondary
                        )
                        ReidSelectorCard(
                            label = "Mobil B",
                            tag = selectedB,
                            modifier = Modifier.weight(1f),
                            onClick = { pickerTarget = "B" }
                        )
                    }

                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = {
                            val a = selectedA
                            val b = selectedB
                            if (a != null && b != null) onMatchReid(a, b)
                        },
                        enabled = selectedA != null && selectedB != null,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Hitung & Cocokkan Re-ID")
                    }

                    if (similarityScore != null) {
                        val isSame = similarityScore >= 0.80
                        val barColor = if (isSame) colors.primary else colors.tertiary
                        Spacer(Modifier.height(10.dp))
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(colors.surfaceVariant, RoundedCornerShape(10.dp))
                                .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
                                .padding(12.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "Cosine: ${"%.4f".format(similarityScore)}",
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    color = barColor
                                )
                                AssistChip(
                                    onClick = {},
                                    label = {
                                        Text(
                                            if (isSame) "Mobil Sama (≥0.80)" else "Mobil Berbeda",
                                            fontSize = 11.sp,
                                            color = barColor
                                        )
                                    }
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            LinearProgressIndicator(
                                progress = { similarityScore.toFloat().coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = barColor,
                                trackColor = colors.outlineVariant
                            )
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
            CarTagRow(tag)
        }
    }

    if (pickerTarget != null) {
        ReidSearchBottomSheet(
            title = if (pickerTarget == "A") "Pilih Mobil A" else "Pilih Mobil B",
            tags = tags,
            onSelect = { chosen ->
                if (pickerTarget == "A") selectedA = chosen else selectedB = chosen
                pickerTarget = null
            },
            onDismiss = { pickerTarget = null }
        )
    }
}

@Composable
private fun ReidSelectorCard(
    label: String,
    tag: CarTagDto?,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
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
        Spacer(Modifier.height(2.dp))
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
                        CarTagRow(tag)
                    }
                }
            }
        }
    }
}

private fun computeCosine(a: CarTagDto, b: CarTagDto): Double {
    val embA = a.reidEmbedding ?: emptyList()
    val embB = b.reidEmbedding ?: emptyList()
    val n = minOf(embA.size, embB.size)
    if (n == 0) return 0.0
    var dot = 0.0
    var normA = 0.0
    var normB = 0.0
    for (i in 0 until n) {
        dot += embA[i] * embB[i]
        normA += embA[i] * embA[i]
        normB += embB[i] * embB[i]
    }
    val denom = sqrt(normA) * sqrt(normB)
    return if (denom > 1e-8) dot / denom else 0.0
}

@Composable
private fun EncryptedHistoryScreen(
    cipherVersion: String,
    jobs: List<VideoJobDto>,
    onSelectJob: (VideoJobDto) -> Unit
) {
    val colors = MaterialTheme.colorScheme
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
            items(jobs) { job ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = colors.surface),
                    modifier = Modifier
                        .fillMaxWidth()
                        .border(1.dp, colors.outlineVariant, RoundedCornerShape(12.dp))
                        .clickable { onSelectJob(job) }
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            job.originalFilename,
                            color = colors.onSurface,
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "${job.totalVehicles} mobil • ${"%.1f".format(job.fpsProcessing)} FPS • ${"%.1f".format(job.avgLatencyMs)} ms",
                            color = colors.primary,
                            fontSize = 12.sp
                        )
                    }
                }
            }
        }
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
private fun CarTagRow(tag: CarTagDto) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(colors.surfaceVariant, RoundedCornerShape(10.dp))
            .border(1.dp, colors.outlineVariant, RoundedCornerShape(10.dp))
            .padding(12.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column {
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
