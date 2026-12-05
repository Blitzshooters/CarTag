package com.tanilink.cartag.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.VideoFile
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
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
                // Compact status & progress strip above Bottom Navigation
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
                                    val count = state.currentJob?.totalVehicles ?: 0
                                    if (count > 0) Badge { Text("$count") }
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
                                    if (state.savedLocalJobs.isNotEmpty()) {
                                        Badge { Text("${state.savedLocalJobs.size}") }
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
                    AnnotatedVideoPlayer(videoUrl = resolvedUrl)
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

@Composable
private fun ResultsAndReidScreen(
    state: CarTagUiState,
    onSaveLocal: () -> Unit,
    onMatchReid: (CarTagDto, CarTagDto) -> Unit
) {
    val job = state.currentJob
    val colors = MaterialTheme.colorScheme
    val tags = job?.carTags ?: emptyList()

    var idxA by remember(tags) { mutableIntStateOf(0) }
    var idxB by remember(tags) { mutableIntStateOf(if (tags.size > 1) 1 else 0) }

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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedButton(
                            onClick = { idxA = (idxA + 1) % tags.size },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(tags[idxA].cartagCode, maxLines = 1)
                        }
                        Icon(Icons.Default.CompareArrows, contentDescription = null, tint = colors.secondary)
                        OutlinedButton(
                            onClick = { idxB = (idxB + 1) % tags.size },
                            modifier = Modifier.weight(1f)
                        ) {
                            Text(tags[idxB].cartagCode, maxLines = 1)
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Button(
                        onClick = { onMatchReid(tags[idxA], tags[idxB]) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Cocokkan (${tags[idxA].cartagCode} vs ${tags[idxB].cartagCode})")
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(state.reidMatchText, color = colors.secondary, fontSize = 12.sp)
                }
            }
        }

        item {
            SectionCard(title = "TABEL CARTAG ID (${tags.size} MOBIL)") {
                if (tags.isEmpty()) {
                    Text("Belum ada mobil terdeteksi.", color = colors.onSurfaceVariant, fontSize = 12.sp)
                } else {
                    tags.forEach { tag ->
                        CarTagRow(tag)
                        Spacer(Modifier.height(8.dp))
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
private fun AnnotatedVideoPlayer(videoUrl: String) {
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
                if (view.player !== exoPlayer) {
                    view.player = exoPlayer
                }
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .background(Color.Black, RoundedCornerShape(10.dp))
        )
        if (playbackError != null) {
            Spacer(Modifier.height(6.dp))
            Text(playbackError!!, color = colors.error, fontSize = 11.sp)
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
