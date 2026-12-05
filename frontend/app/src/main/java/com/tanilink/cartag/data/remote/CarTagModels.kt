package com.tanilink.cartag.data.remote

import com.google.gson.annotations.SerializedName

data class HealthResponse(
    val backend: String,
    val database: String,
    @SerializedName("ai_service") val aiService: AiServiceHealth?
)

data class AiServiceHealth(
    val status: String,
    @SerializedName("gpu_name") val gpuName: String?,
    @SerializedName("ocr_device") val ocrDevice: String?,
    @SerializedName("ocr_ok") val ocrOk: Boolean?
)

data class JobResponse(
    val message: String? = null,
    val job: VideoJobDto
)

data class JobsListResponse(
    val jobs: List<VideoJobDto>
)

data class VideoJobDto(
    val id: Long,
    @SerializedName("original_filename") val originalFilename: String,
    val status: String,
    @SerializedName("confidence_threshold") val confidenceThreshold: Double,
    val resolution: String?,
    @SerializedName("fps_input") val fpsInput: Double?,
    @SerializedName("duration_seconds") val durationSeconds: Double?,
    @SerializedName("total_frames") val totalFrames: Int,
    @SerializedName("processed_frames") val processedFrames: Int,
    @SerializedName("fps_processing") val fpsProcessing: Double,
    @SerializedName("avg_latency_ms") val avgLatencyMs: Double,
    @SerializedName("total_vehicles") val totalVehicles: Int,
    @SerializedName("gpu_device") val gpuDevice: String?,
    @SerializedName("ocr_device") val ocrDevice: String?,
    @SerializedName("error_message") val errorMessage: String?,
    @SerializedName("video_url") val videoUrl: String?,
    @SerializedName("car_tags") val carTags: List<CarTagDto> = emptyList()
)

data class CarTagDto(
    val id: Long,
    @SerializedName("cartag_code") val cartagCode: String,
    @SerializedName("track_id") val trackId: String,
    @SerializedName("vehicle_type") val vehicleType: String,
    @SerializedName("vehicle_type_confidence") val vehicleTypeConfidence: Double,
    @SerializedName("plate_number") val plateNumber: String,
    @SerializedName("plate_confidence") val plateConfidence: Double,
    @SerializedName("reid_embedding") val reidEmbedding: List<Double>?,
    @SerializedName("first_frame") val firstFrame: Int,
    @SerializedName("last_frame") val lastFrame: Int,
    @SerializedName("snapshot_url") val snapshotUrl: String?
)

