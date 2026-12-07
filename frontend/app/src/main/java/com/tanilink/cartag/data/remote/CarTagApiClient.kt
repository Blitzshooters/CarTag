package com.tanilink.cartag.data.remote

import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.RequestBody
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part
import retrofit2.http.Path
import java.util.concurrent.TimeUnit

interface CarTagApiService {
    @GET("api/v1/health")
    suspend fun health(): HealthResponse

    @GET("api/v1/jobs")
    suspend fun getJobs(): JobsListResponse

    @Multipart
    @POST("api/v1/jobs")
    suspend fun uploadVideo(
        @Part video: MultipartBody.Part,
        @Part("confidence_threshold") confidenceThreshold: RequestBody,
        @Part("detect_fps") detectFps: RequestBody,
        @Part("reid_threshold") reidThreshold: RequestBody
    ): JobResponse

    @GET("api/v1/jobs/{id}")
    suspend fun getJob(@Path("id") id: Long): JobResponse

    @DELETE("api/v1/jobs/{id}")
    suspend fun deleteJob(@Path("id") id: Long)

    @POST("api/v1/cartags/search-similar")
    suspend fun searchSimilar(@Body request: SearchSimilarRequest): SearchSimilarResponse
}

object CarTagApiClient {
    private val okHttp = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    fun create(baseUrl: String): CarTagApiService {
        val normalized = if (baseUrl.endsWith("/")) baseUrl else "$baseUrl/"
        return Retrofit.Builder()
            .baseUrl(normalized)
            .client(okHttp)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(CarTagApiService::class.java)
    }
}

