package com.tanilink.cartag.data.local

import android.content.ContentValues
import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.tanilink.cartag.data.remote.CarTagDto
import com.tanilink.cartag.data.remote.VideoJobDto
import net.zetetic.database.sqlcipher.SQLiteDatabase
import net.zetetic.database.sqlcipher.SQLiteOpenHelper

/**
 * Encrypted SQLite helper powered by SQLCipher (AES-256) and Android Keystore.
 * Persists CarTag ID detections, Re-ID embeddings, and video processing metrics offline.
 */
class CarTagEncryptedDbHelper(context: Context) : SQLiteOpenHelper(
    context,
    DATABASE_NAME,
    KeyStorePassphraseProvider(context).getOrCreatePassphrase(),
    null,
    DATABASE_VERSION,
    0,
    null,
    null,
    false
) {
    private val gson = Gson()

    init {
        System.loadLibrary("sqlcipher")
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS video_jobs_local (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                remote_job_id INTEGER NOT NULL,
                original_filename TEXT NOT NULL,
                status TEXT NOT NULL,
                confidence_threshold REAL NOT NULL,
                resolution TEXT,
                fps_input REAL,
                fps_processing REAL NOT NULL,
                avg_latency_ms REAL NOT NULL,
                processed_frames INTEGER NOT NULL,
                total_frames INTEGER NOT NULL,
                total_vehicles INTEGER NOT NULL,
                video_url TEXT,
                saved_at INTEGER NOT NULL
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS car_tags_local (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                local_job_id INTEGER NOT NULL,
                cartag_code TEXT NOT NULL,
                track_id TEXT NOT NULL,
                vehicle_type TEXT NOT NULL,
                vehicle_type_confidence REAL NOT NULL,
                plate_number TEXT NOT NULL,
                plate_confidence REAL NOT NULL,
                reid_embedding_json TEXT NOT NULL,
                first_frame INTEGER NOT NULL,
                last_frame INTEGER NOT NULL,
                snapshot_url TEXT,
                FOREIGN KEY(local_job_id) REFERENCES video_jobs_local(id) ON DELETE CASCADE
            )
            """.trimIndent()
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            runCatching { db.execSQL("ALTER TABLE car_tags_local ADD COLUMN snapshot_url TEXT") }
        }
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.execSQL("PRAGMA foreign_keys=ON;")
    }

    fun getCipherVersion(): String {
        val db = readableDatabase
        db.rawQuery("PRAGMA cipher_version;", null).use { cursor ->
            if (cursor.moveToFirst()) {
                return cursor.getString(0) ?: "SQLCipher Active"
            }
        }
        return "SQLCipher Active"
    }

    fun saveJob(job: VideoJobDto): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("video_jobs_local", "remote_job_id = ?", arrayOf(job.id.toString()))

            val jobValues = ContentValues().apply {
                put("remote_job_id", job.id)
                put("original_filename", job.originalFilename)
                put("status", job.status)
                put("confidence_threshold", job.confidenceThreshold)
                put("resolution", job.resolution)
                put("fps_input", job.fpsInput ?: 0.0)
                put("fps_processing", job.fpsProcessing)
                put("avg_latency_ms", job.avgLatencyMs)
                put("processed_frames", job.processedFrames)
                put("total_frames", job.totalFrames)
                put("total_vehicles", job.totalVehicles)
                put("video_url", job.videoUrl)
                put("saved_at", System.currentTimeMillis())
            }
            val localJobId = db.insertOrThrow("video_jobs_local", null, jobValues)

            for (tag in job.carTags) {
                val tagValues = ContentValues().apply {
                    put("local_job_id", localJobId)
                    put("cartag_code", tag.cartagCode)
                    put("track_id", tag.trackId)
                    put("vehicle_type", tag.vehicleType)
                    put("vehicle_type_confidence", tag.vehicleTypeConfidence)
                    put("plate_number", tag.plateNumber)
                    put("plate_confidence", tag.plateConfidence)
                    put("reid_embedding_json", gson.toJson(tag.reidEmbedding ?: emptyList<Double>()))
                    put("first_frame", tag.firstFrame)
                    put("last_frame", tag.lastFrame)
                    put("snapshot_url", tag.snapshotUrl)
                }
                db.insertOrThrow("car_tags_local", null, tagValues)
            }

            db.setTransactionSuccessful()
            return localJobId
        } finally {
            db.endTransaction()
        }
    }

    fun getSavedJobs(): List<VideoJobDto> {
        val db = readableDatabase
        val result = mutableListOf<VideoJobDto>()
        db.rawQuery(
            "SELECT * FROM video_jobs_local ORDER BY saved_at DESC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                val localId = c.getLong(c.getColumnIndexOrThrow("id"))
                val tags = getTagsForLocalJob(db, localId)
                result.add(
                    VideoJobDto(
                        id = c.getLong(c.getColumnIndexOrThrow("remote_job_id")),
                        originalFilename = c.getString(c.getColumnIndexOrThrow("original_filename")),
                        status = c.getString(c.getColumnIndexOrThrow("status")),
                        confidenceThreshold = c.getDouble(c.getColumnIndexOrThrow("confidence_threshold")),
                        resolution = c.getString(c.getColumnIndexOrThrow("resolution")),
                        fpsInput = c.getDouble(c.getColumnIndexOrThrow("fps_input")),
                        durationSeconds = null,
                        totalFrames = c.getInt(c.getColumnIndexOrThrow("total_frames")),
                        processedFrames = c.getInt(c.getColumnIndexOrThrow("processed_frames")),
                        fpsProcessing = c.getDouble(c.getColumnIndexOrThrow("fps_processing")),
                        avgLatencyMs = c.getDouble(c.getColumnIndexOrThrow("avg_latency_ms")),
                        totalVehicles = c.getInt(c.getColumnIndexOrThrow("total_vehicles")),
                        gpuDevice = "Encrypted Local SQLite",
                        ocrDevice = null,
                        errorMessage = null,
                        videoUrl = c.getString(c.getColumnIndexOrThrow("video_url")),
                        carTags = tags
                    )
                )
            }
        }
        return result
    }

    fun deleteJob(remoteJobId: Long) {
        writableDatabase.delete("video_jobs_local", "remote_job_id = ?", arrayOf(remoteJobId.toString()))
    }

    fun replaceAllFromServer(jobs: List<VideoJobDto>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("video_jobs_local", null, null)
            for (job in jobs) {
                if (job.status != "completed") continue
                val jobValues = ContentValues().apply {
                    put("remote_job_id", job.id)
                    put("original_filename", job.originalFilename)
                    put("status", job.status)
                    put("confidence_threshold", job.confidenceThreshold)
                    put("resolution", job.resolution)
                    put("fps_input", job.fpsInput ?: 0.0)
                    put("fps_processing", job.fpsProcessing)
                    put("avg_latency_ms", job.avgLatencyMs)
                    put("processed_frames", job.processedFrames)
                    put("total_frames", job.totalFrames)
                    put("total_vehicles", job.totalVehicles)
                    put("video_url", job.videoUrl)
                    put("saved_at", System.currentTimeMillis())
                }
                val localJobId = db.insertOrThrow("video_jobs_local", null, jobValues)
                for (tag in job.carTags) {
                    val tagValues = ContentValues().apply {
                        put("local_job_id", localJobId)
                        put("cartag_code", tag.cartagCode)
                        put("track_id", tag.trackId)
                        put("vehicle_type", tag.vehicleType)
                        put("vehicle_type_confidence", tag.vehicleTypeConfidence)
                        put("plate_number", tag.plateNumber)
                        put("plate_confidence", tag.plateConfidence)
                        put("reid_embedding_json", gson.toJson(tag.reidEmbedding ?: emptyList<Double>()))
                        put("first_frame", tag.firstFrame)
                        put("last_frame", tag.lastFrame)
                        put("snapshot_url", tag.snapshotUrl)
                    }
                    db.insertOrThrow("car_tags_local", null, tagValues)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun getTagsForLocalJob(db: SQLiteDatabase, localJobId: Long): List<CarTagDto> {
        val list = mutableListOf<CarTagDto>()
        val listType = object : TypeToken<List<Double>>() {}.type
        db.rawQuery(
            "SELECT * FROM car_tags_local WHERE local_job_id = ? ORDER BY id ASC",
            arrayOf(localJobId.toString())
        ).use { c ->
            val snapIdx = c.getColumnIndex("snapshot_url")
            while (c.moveToNext()) {
                val embJson = c.getString(c.getColumnIndexOrThrow("reid_embedding_json"))
                val emb: List<Double> = gson.fromJson(embJson, listType) ?: emptyList()
                list.add(
                    CarTagDto(
                        id = c.getLong(c.getColumnIndexOrThrow("id")),
                        cartagCode = c.getString(c.getColumnIndexOrThrow("cartag_code")),
                        trackId = c.getString(c.getColumnIndexOrThrow("track_id")),
                        vehicleType = c.getString(c.getColumnIndexOrThrow("vehicle_type")),
                        vehicleTypeConfidence = c.getDouble(c.getColumnIndexOrThrow("vehicle_type_confidence")),
                        plateNumber = c.getString(c.getColumnIndexOrThrow("plate_number")),
                        plateConfidence = c.getDouble(c.getColumnIndexOrThrow("plate_confidence")),
                        reidEmbedding = emb,
                        firstFrame = c.getInt(c.getColumnIndexOrThrow("first_frame")),
                        lastFrame = c.getInt(c.getColumnIndexOrThrow("last_frame")),
                        snapshotUrl = if (snapIdx >= 0) c.getString(snapIdx) else null
                    )
                )
            }
        }
        return list
    }

    companion object {
        private const val DATABASE_NAME = "cartag_encrypted.db"
        private const val DATABASE_VERSION = 2
    }
}

