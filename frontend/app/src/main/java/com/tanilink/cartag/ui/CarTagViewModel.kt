package com.tanilink.cartag.ui

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tanilink.cartag.data.local.CarTagEncryptedDbHelper
import com.tanilink.cartag.data.remote.CarTagApiClient
import com.tanilink.cartag.data.remote.CarTagDto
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

data class CarTagUiState(
    val serverUrl: String = "http://192.168.1.4:8000",
    val selectedVideoUri: Uri? = null,
    val selectedVideoName: String = "Belum ada berkas MP4 dipilih",
    val confidenceThreshold: Float = 0.50f,
    val isProcessing: Boolean = false,
    val isRefreshing: Boolean = false,
    val statusText: String = "Siap menerima rekaman video",
    val healthText: String = "Memeriksa GPU & MySQL...",
    val isGpuOnline: Boolean = false,
    val cipherVersion: String = "SQLCipher",
    val currentJob: VideoJobDto? = null,
    val savedLocalJobs: List<VideoJobDto> = emptyList(),
    val reidMatchText: String = "Pilih dua mobil untuk mencocokkan Re-ID embedding."
)

class CarTagViewModel(application: Application) : AndroidViewModel(application) {

    private val dbHelper = CarTagEncryptedDbHelper(application.applicationContext)
    private val _uiState = MutableStateFlow(CarTagUiState())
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
    }

    fun updateServerUrl(url: String) {
        _uiState.update { it.copy(serverUrl = url.trim()) }
        checkHealth()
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
                    val activeJob = _uiState.value.currentJob
                    val refreshedJob = if (activeJob != null) {
                        runCatching { api.getJob(activeJob.id).job }.getOrDefault(activeJob)
                    } else {
                        runCatching { api.getJobs().jobs.firstOrNull() }.getOrNull()
                    }
                    val localJobs = runCatching { dbHelper.getSavedJobs() }.getOrDefault(_uiState.value.savedLocalJobs)
                    _uiState.update {
                        it.copy(
                            isGpuOnline = gpuOk,
                            healthText = if (gpuOk) {
                                "GPU: ${ai?.gpuName ?: "CUDA"} • PaddleOCR: ${ai?.ocrDevice}"
                            } else {
                                "MySQL: ${h.database} • AI GPU Offline"
                            },
                            currentJob = refreshedJob ?: it.currentJob,
                            savedLocalJobs = localJobs,
                            statusText = "Diperbarui dari server & SQLite terenkripsi."
                        )
                    }
                } catch (e: Exception) {
                    val localJobs = runCatching { dbHelper.getSavedJobs() }.getOrDefault(_uiState.value.savedLocalJobs)
                    _uiState.update {
                        it.copy(
                            isGpuOnline = false,
                            savedLocalJobs = localJobs,
                            healthText = "Server tidak terjangkau (${e.localizedMessage ?: "offline"})",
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
                            "GPU: ${ai?.gpuName ?: "CUDA"} • PaddleOCR: ${ai?.ocrDevice}"
                        } else {
                            "MySQL: ${h.database} • AI GPU Offline"
                        }
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isGpuOnline = false,
                        healthText = "Server tidak terjangkau (${e.localizedMessage ?: "offline"})"
                    )
                }
            }
        }
    }

    fun onVideoSelected(uri: Uri) {
        val ctx = getApplication<Application>()
        var name = "video_uji.mp4"
        ctx.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
            val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (idx >= 0 && cursor.moveToFirst()) {
                name = cursor.getString(idx) ?: name
            }
        }
        _uiState.update {
            it.copy(
                selectedVideoUri = uri,
                selectedVideoName = name,
                statusText = "Berkas siap diproses: $name"
            )
        }
    }

    fun setConfidence(value: Float) {
        _uiState.update { it.copy(confidenceThreshold = value) }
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

            try {
                val tempFile = withContext(Dispatchers.IO) {
                    val out = File(ctx.cacheDir, "upload_${System.currentTimeMillis()}.mp4")
                    ctx.contentResolver.openInputStream(uri)?.use { input ->
                        out.outputStream().use { output -> input.copyTo(output) }
                    } ?: throw IllegalStateException("Gagal membaca berkas video")
                    out
                }

                val api = CarTagApiClient.create(_uiState.value.serverUrl)
                val body = tempFile.asRequestBody("video/mp4".toMediaType())
                val part = MultipartBody.Part.createFormData("video", _uiState.value.selectedVideoName, body)
                val confPart = String.format("%.2f", _uiState.value.confidenceThreshold)
                    .toRequestBody("text/plain".toMediaType())

                val resp = withContext(Dispatchers.IO) { api.uploadVideo(part, confPart) }
                tempFile.delete()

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

    fun matchReid(a: CarTagDto, b: CarTagDto) {
        val embA = a.reidEmbedding ?: emptyList()
        val embB = b.reidEmbedding ?: emptyList()
        val n = minOf(embA.size, embB.size)
        if (n == 0) {
            _uiState.update { it.copy(reidMatchText = "Embedding tidak tersedia.") }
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
                reidMatchText = "${a.cartagCode} vs ${b.cartagCode}: Cosine = ${"%.4f".format(sim)} (${if (same) "Mobil Sama" else "Mobil Berbeda"})"
            )
        }
    }
}

