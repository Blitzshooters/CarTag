package com.tanilink.cartag.ui

import android.app.Application
import android.content.Context
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tanilink.cartag.data.local.CarTagEncryptedDbHelper
import com.tanilink.cartag.data.remote.CarTagApiClient
import com.tanilink.cartag.data.remote.CarTagDto
import com.tanilink.cartag.data.remote.SearchSimilarRequest
import com.tanilink.cartag.data.remote.SimilarCarMatchDto
import com.tanilink.cartag.data.remote.VideoJobDto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import kotlin.math.sqrt

data class HistoryCarTagItem(
    val jobId: Long,
    val jobFilename: String,
    val tag: CarTagDto
)

data class CarTagUiState(
    val serverUrl: String = "http://192.168.1.4:8000",
    val selectedVideoUri: Uri? = null,
    val selectedVideoName: String = "Belum ada berkas MP4 dipilih",
    val confidenceThreshold: Float = 0.50f,
    val maxVideoFps: Int = 30,
    val detectFps: Int = 30,
    val reidThreshold: Float = 0.80f,
    val isProcessing: Boolean = false,
    val isRefreshing: Boolean = false,
    val statusText: String = "Siap menerima rekaman video",
    val healthText: String = "Memeriksa GPU & MySQL...",
    val isGpuOnline: Boolean = false,
    val cipherVersion: String = "SQLCipher",
    val currentJob: VideoJobDto? = null,
    val savedLocalJobs: List<VideoJobDto> = emptyList(),
    val allHistoryTags: List<HistoryCarTagItem> = emptyList(),
    val selectedSimilarTarget: HistoryCarTagItem? = null,
    val similarTopK: Int = 10,
    val similarMinCosine: Float = 0.50f,
    val isSearchingSimilar: Boolean = false,
    val similarResults: List<SimilarCarMatchDto> = emptyList(),
    val reidMatchScore: Double? = null,
    val reidMatchText: String = "Pilih dua mobil lalu klik Cocokkan."
)

class CarTagViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("cartag_ui_prefs", Context.MODE_PRIVATE)
    private val dbHelper = CarTagEncryptedDbHelper(application.applicationContext)
    private val _uiState = MutableStateFlow(
        CarTagUiState(
            serverUrl = prefs.getString("server_url", "http://192.168.1.4:8000")
                ?: "http://192.168.1.4:8000"
        )
    )
    val uiState: StateFlow<CarTagUiState> = _uiState.asStateFlow()

    private var pollJob: Job? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val cipherVer = runCatching { dbHelper.getCipherVersion() }.getOrDefault("SQLCipher Active")
            val localJobs = runCatching { dbHelper.getSavedJobs() }.getOrDefault(emptyList())
            _uiState.update {
                it.copy(
                    cipherVersion = "SQLCipher $cipherVer",
                    savedLocalJobs = localJobs
                )
            }
        }
        checkHealth()
        syncHistoryWithServer()
    }

    fun syncHistoryWithServer() {
        viewModelScope.launch(Dispatchers.IO) {
            runCatching {
                val remoteJobs = CarTagApiClient.create(_uiState.value.serverUrl).getJobs().jobs
                dbHelper.replaceAllFromServer(remoteJobs)
                val synced = dbHelper.getSavedJobs()
                _uiState.update { state ->
                    val merged = synced.flatMap { job ->
                        job.carTags.map { tag ->
                            HistoryCarTagItem(jobId = job.id, jobFilename = job.originalFilename, tag = tag)
                        }
                    }
                    state.copy(
                        savedLocalJobs = synced,
                        allHistoryTags = merged,
                        selectedSimilarTarget = state.selectedSimilarTarget ?: merged.firstOrNull()
                    )
                }
            }
        }
    }

    fun updateServerUrl(url: String) {
        val cleaned = url.trim().trimEnd('/')
        if (cleaned.isEmpty()) return
        prefs.edit().putString("server_url", cleaned).apply()
        _uiState.update { it.copy(serverUrl = cleaned) }
        checkHealth()
        syncHistoryWithServer()
    }

    fun refreshAll() {
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            withContext(Dispatchers.IO) {
                try {
                    val api = CarTagApiClient.create(_uiState.value.serverUrl)
                    val h = api.health()
                    val ai = h.aiService
                    val gpuOk = ai?.status == "ok" && ai.ocrOk == true
                    val remoteJobs = runCatching { api.getJobs().jobs }.getOrNull()
                    if (remoteJobs != null) {
                        dbHelper.replaceAllFromServer(remoteJobs)
                    }
                    val activeJob = _uiState.value.currentJob
                    val refreshedJob = if (activeJob != null) {
                        runCatching { api.getJob(activeJob.id).job }.getOrDefault(activeJob)
                    } else {
                        remoteJobs?.firstOrNull()
                    }
                    val localJobs = runCatching { dbHelper.getSavedJobs() }.getOrDefault(_uiState.value.savedLocalJobs)
                    _uiState.update {
                        it.copy(
                            isGpuOnline = gpuOk,
                            healthText = if (gpuOk) {
                                "GPU Siap • PaddleOCR ${ai?.ocrDevice ?: "gpu:0"}"
                            } else {
                                "MySQL OK • AI GPU Offline"
                            },
                            currentJob = refreshedJob ?: it.currentJob,
                            savedLocalJobs = localJobs,
                            statusText = "Diperbarui dari server & SQLite terenkripsi."
                        )
                    }
                } catch (_: Exception) {
                    val localJobs = runCatching { dbHelper.getSavedJobs() }.getOrDefault(_uiState.value.savedLocalJobs)
                    _uiState.update {
                        it.copy(
                            isGpuOnline = false,
                            savedLocalJobs = localJobs,
                            healthText = "Server Offline",
                            statusText = "Gagal refresh: server tidak terjangkau."
                        )
                    }
                }
            }
            _uiState.update { it.copy(isRefreshing = false) }
        }
    }

    fun checkHealth() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val api = CarTagApiClient.create(_uiState.value.serverUrl)
                val h = api.health()
                val ai = h.aiService
                val gpuOk = ai?.status == "ok" && ai.ocrOk == true
                _uiState.update {
                    it.copy(
                        isGpuOnline = gpuOk,
                        healthText = if (gpuOk) {
                            "GPU Siap • PaddleOCR ${ai?.ocrDevice ?: "gpu:0"}"
                        } else {
                            "MySQL OK • AI GPU Offline"
                        }
                    )
                }
            } catch (_: Exception) {
                _uiState.update {
                    it.copy(
                        isGpuOnline = false,
                        healthText = "Server Offline"
                    )
                }
            }
        }
    }

    fun onVideoSelected(uri: Uri, customName: String? = null) {
        val ctx = getApplication<Application>()
        var name = customName ?: "video_uji.mp4"
        if (customName == null) {
            ctx.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                if (idx >= 0 && cursor.moveToFirst()) {
                    name = cursor.getString(idx) ?: name
                }
            }
        }
        _uiState.update {
            it.copy(
                selectedVideoUri = uri,
                selectedVideoName = name,
                statusText = "Berkas siap diproses: $name"
            )
        }
        viewModelScope.launch(Dispatchers.IO) {
            val probedFps = probeVideoFps(ctx, uri)
            _uiState.update {
                it.copy(
                    maxVideoFps = probedFps,
                    detectFps = probedFps
                )
            }
        }
    }

    private fun probeVideoFps(ctx: Application, uri: Uri): Int {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(ctx, uri, null)
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("video/") && fmt.containsKey(MediaFormat.KEY_FRAME_RATE)) {
                    val fps = fmt.getInteger(MediaFormat.KEY_FRAME_RATE)
                    return fps.coerceIn(1, 120)
                }
            }
            30
        } catch (_: Exception) {
            30
        } finally {
            runCatching { extractor.release() }
        }
    }

    fun setConfidence(value: Float) {
        _uiState.update { it.copy(confidenceThreshold = value) }
    }

    fun setDetectFps(fps: Int) {
        val maxFps = _uiState.value.maxVideoFps
        _uiState.update { it.copy(detectFps = fps.coerceIn(1, maxFps)) }
    }

    fun setReidThreshold(value: Float) {
        _uiState.update { it.copy(reidThreshold = value.coerceIn(0.50f, 0.98f)) }
    }

    fun processSelectedVideo() {
        val uri = _uiState.value.selectedVideoUri ?: return
        val ctx = getApplication<Application>()

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isProcessing = true,
                    statusText = "Mengunggah rekaman video ke backend Laravel..."
                )
            }

            var tempFile: File? = null
            try {
                val stagedFile = withContext(Dispatchers.IO) {
                    val out = File(ctx.cacheDir, "upload_${System.currentTimeMillis()}.mp4")
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        out.outputStream().use { output -> input.copyTo(output, bufferSize = 65536) }
                    } ?: throw IllegalStateException("Gagal membaca berkas video")
                    out
                }
                tempFile = stagedFile

                val api = CarTagApiClient.create(_uiState.value.serverUrl)
                val totalBytes = stagedFile.length().coerceAtLeast(1L)
                var lastPct = -1
                val body = object : okhttp3.RequestBody() {
                    override fun contentType() = "video/mp4".toMediaType()
                    override fun contentLength() = stagedFile.length()
                    override fun writeTo(sink: okio.BufferedSink) {
                        val buf = ByteArray(65536)
                        var uploaded = 0L
                        stagedFile.inputStream().use { input ->
                            while (true) {
                                val read = input.read(buf)
                                if (read == -1) break
                                sink.write(buf, 0, read)
                                uploaded += read
                                val pct = ((uploaded * 100) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct && (pct % 5 == 0 || pct == 100)) {
                                    lastPct = pct
                                    val msg = if (pct >= 100) {
                                        "Berkas terkirim, menyiapkan pemrosesan GPU..."
                                    } else {
                                        "Mengunggah video ke server... $pct%"
                                    }
                                    _uiState.update { it.copy(statusText = msg) }
                                }
                            }
                        }
                    }
                }
                val part = MultipartBody.Part.createFormData("video", _uiState.value.selectedVideoName, body)
                val confPart = String.format("%.2f", _uiState.value.confidenceThreshold)
                    .toRequestBody("text/plain".toMediaType())
                val detectFpsPart = _uiState.value.detectFps.toString()
                    .toRequestBody("text/plain".toMediaType())
                val reidThreshPart = String.format("%.2f", _uiState.value.reidThreshold)
                    .toRequestBody("text/plain".toMediaType())

                val resp = withContext(Dispatchers.IO) {
                    api.uploadVideo(part, confPart, detectFpsPart, reidThreshPart)
                }

                _uiState.update {
                    it.copy(
                        currentJob = resp.job,
                        statusText = "Memproses pada GPU (YOLO26 + PaddleOCR)..."
                    )
                }
                startPolling(resp.job.id)
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        statusText = "Gagal: ${e.localizedMessage ?: "Error upload"}"
                    )
                }
            } finally {
                tempFile?.delete()
            }
        }
    }

    private fun startPolling(jobId: Long) {
        pollJob?.cancel()
        pollJob = viewModelScope.launch {
            val api = CarTagApiClient.create(_uiState.value.serverUrl)
            while (true) {
                delay(1200)
                try {
                    val resp = withContext(Dispatchers.IO) { api.getJob(jobId) }
                    val job = resp.job
                    _uiState.update { state ->
                        val msg = when (job.status) {
                            "processing" -> "Memproses frame ${job.processedFrames}/${job.totalFrames} (${job.fpsProcessing} FPS)..."
                            "completed" -> "Selesai — ${job.totalVehicles} mobil teridentifikasi."
                            "failed" -> "Gagal: ${job.errorMessage ?: "Pipeline error"}"
                            else -> state.statusText
                        }
                        state.copy(
                            currentJob = job,
                            isProcessing = job.status == "processing",
                            statusText = msg
                        )
                    }

                    if (job.status == "completed") {
                        saveCurrentJobEncrypted(job)
                        break
                    } else if (job.status == "failed") {
                        break
                    }
                } catch (_: Exception) {
                    // Retry on transient network hiccup
                }
            }
        }
    }

    fun saveCurrentJobEncrypted(job: VideoJobDto? = _uiState.value.currentJob) {
        if (job == null) return
        viewModelScope.launch(Dispatchers.IO) {
            dbHelper.saveJob(job)
            val updated = dbHelper.getSavedJobs()
            _uiState.update {
                it.copy(
                    savedLocalJobs = updated,
                    statusText = "Hasil Job #${job.id} tersimpan di SQLite terenkripsi (SQLCipher)."
                )
            }
        }
    }

    fun loadLocalJob(job: VideoJobDto) {
        _uiState.update {
            it.copy(
                currentJob = job,
                statusText = "Menampilkan hasil terenkripsi lokal: ${job.originalFilename}"
            )
        }
    }

    fun deleteLocalJob(job: VideoJobDto) {
        viewModelScope.launch(Dispatchers.IO) {
            dbHelper.deleteJob(job.id)
            runCatching {
                CarTagApiClient.create(_uiState.value.serverUrl).deleteJob(job.id)
            }
            val updated = dbHelper.getSavedJobs()
            _uiState.update { state ->
                val clearedCurrent = if (state.currentJob?.id == job.id) null else state.currentJob
                state.copy(
                    savedLocalJobs = updated,
                    currentJob = clearedCurrent,
                    statusText = "Riwayat ${job.originalFilename} dihapus."
                )
            }
        }
    }

    fun clearReidMatch() {
        _uiState.update { it.copy(reidMatchScore = null) }
    }

    fun loadAllHistoryTags() {
        viewModelScope.launch(Dispatchers.IO) {
            val remoteJobs = runCatching {
                CarTagApiClient.create(_uiState.value.serverUrl).getJobs().jobs
            }.getOrDefault(emptyList())
            val localJobs = runCatching { dbHelper.getSavedJobs() }.getOrDefault(_uiState.value.savedLocalJobs)
            val sourceJobs = if (remoteJobs.isNotEmpty()) remoteJobs else localJobs

            val merged = sourceJobs.flatMap { job ->
                job.carTags.map { tag ->
                    HistoryCarTagItem(
                        jobId = job.id,
                        jobFilename = job.originalFilename,
                        tag = tag
                    )
                }
            }
            _uiState.update { state ->
                val target = state.selectedSimilarTarget?.let { prev ->
                    merged.find { it.tag.id == prev.tag.id && it.jobId == prev.jobId }
                } ?: merged.firstOrNull()
                state.copy(
                    savedLocalJobs = localJobs,
                    allHistoryTags = merged,
                    selectedSimilarTarget = target
                )
            }
        }
    }

    fun selectSimilarTarget(item: HistoryCarTagItem) {
        _uiState.update { it.copy(selectedSimilarTarget = item, similarResults = emptyList()) }
    }

    fun setSimilarTopK(topK: Int) {
        _uiState.update { it.copy(similarTopK = topK.coerceIn(1, 100)) }
    }

    fun setSimilarMinCosine(minCos: Float) {
        _uiState.update { it.copy(similarMinCosine = minCos.coerceIn(-1f, 1f)) }
    }

    fun searchSimilarVehicles() {
        val target = _uiState.value.selectedSimilarTarget ?: return
        val topK = _uiState.value.similarTopK
        val minCos = _uiState.value.similarMinCosine.toDouble()

        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isSearchingSimilar = true,
                    statusText = "Mencari Top $topK kendaraan mirip di seluruh riwayat..."
                )
            }
            val matches = withContext(Dispatchers.IO) {
                try {
                    val resp = CarTagApiClient.create(_uiState.value.serverUrl).searchSimilar(
                        SearchSimilarRequest(
                            carTagId = target.tag.id,
                            topK = topK,
                            minCosine = minCos
                        )
                    )
                    resp.matches
                } catch (_: Exception) {
                    // Fallback offline search across local encrypted SQLCipher records
                    val targetEmb = target.tag.reidEmbedding ?: emptyList()
                    _uiState.value.allHistoryTags
                        .filter { !(it.jobId == target.jobId && it.tag.cartagCode == target.tag.cartagCode) }
                        .map { item ->
                            val sim = computeCosineScore(targetEmb, item.tag.reidEmbedding ?: emptyList())
                            SimilarCarMatchDto(
                                id = item.tag.id,
                                videoJobId = item.jobId,
                                jobFilename = item.jobFilename,
                                cartagCode = item.tag.cartagCode,
                                trackId = item.tag.trackId,
                                vehicleType = item.tag.vehicleType,
                                vehicleTypeConfidence = item.tag.vehicleTypeConfidence,
                                plateNumber = item.tag.plateNumber,
                                plateConfidence = item.tag.plateConfidence,
                                snapshotUrl = item.tag.snapshotUrl,
                                cosineSimilarity = sim,
                                isSameVehicle = sim >= 0.80
                            )
                        }
                        .filter { it.cosineSimilarity >= minCos }
                        .sortedByDescending { it.cosineSimilarity }
                        .take(topK)
                }
            }
            _uiState.update {
                it.copy(
                    isSearchingSimilar = false,
                    similarResults = matches,
                    statusText = "Ditemukan ${matches.size} kendaraan mirip di riwayat."
                )
            }
        }
    }

    private fun computeCosineScore(embA: List<Double>, embB: List<Double>): Double {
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

    fun matchReid(a: CarTagDto, b: CarTagDto) {
        val embA = a.reidEmbedding ?: emptyList()
        val embB = b.reidEmbedding ?: emptyList()
        val n = minOf(embA.size, embB.size)
        if (n == 0) {
            _uiState.update {
                it.copy(
                    reidMatchScore = null,
                    reidMatchText = "Embedding tidak tersedia."
                )
            }
            return
        }
        var dot = 0.0
        var normA = 0.0
        var normB = 0.0
        for (i in 0 until n) {
            dot += embA[i] * embB[i]
            normA += embA[i] * embA[i]
            normB += embB[i] * embB[i]
        }
        val denom = sqrt(normA) * sqrt(normB)
        val sim = if (denom > 1e-8) dot / denom else 0.0
        val same = sim >= 0.80
        _uiState.update {
            it.copy(
                reidMatchScore = sim,
                reidMatchText = "${a.cartagCode} vs ${b.cartagCode}: Cosine = ${"%.4f".format(sim)} (${if (same) "Mobil Sama" else "Mobil Berbeda"})"
            )
        }
    }
}

