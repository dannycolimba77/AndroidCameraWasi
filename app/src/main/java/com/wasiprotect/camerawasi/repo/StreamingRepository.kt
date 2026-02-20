package com.wasiprotect.camerawasi.repo

import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Path
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

data class StreamingChannelRequest(
    val id: String,
    val deviceId: String,
    val name: String
)

data class StreamingChannelResponse(
    val id: String,
    val name: String,
    val arn: String,
    val ingestUrl: String,
    val playbackUrl: String,
    val streamKey: String,
    val status: String,
    val deviceId: String,
    val createdAt: String,
    val assignedAt: String?,
    val releasedAt: String?
)

interface StreamingApi {
    @POST("streaming-channels")
    suspend fun createChannel(@Body body: StreamingChannelRequest): Response<ResponseBody>

    @GET("streaming-channels/{id}")
    suspend fun getChannelCredentials(@Path("id") channelId: String): Response<StreamingChannelResponse>

    @PUT("started-streaming-channels/devices/{deviceId}/threats/{threatId}")
    suspend fun startedStreamingChannel(
        @Path("deviceId") deviceId: String,
        @Path("threatId") threatId: String
    ): Response<ResponseBody>

    @PUT("stopped-streaming-channels/devices/{deviceId}/threats/{threatId}")
    suspend fun stoppedStreamingChannel(
        @Path("deviceId") deviceId: String,
        @Path("threatId") threatId: String
    ): Response<ResponseBody>
}

/**
 * Simple Retrofit repository for streaming endpoints
 */
class StreamingRepository {
    private val baseUrl = "https://wasiprotectbackend-production.up.railway.app/api/"

    private val api: StreamingApi

    init {
        val client = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()

        val retrofit = Retrofit.Builder()
            .baseUrl(baseUrl)
            .client(client)
            .addConverterFactory(GsonConverterFactory.create())
            .build()

        api = retrofit.create(StreamingApi::class.java)
    }

    suspend fun createChannel(request: StreamingChannelRequest): Response<ResponseBody> {
        return api.createChannel(request)
    }

    suspend fun getChannelCredentials(channelId: String): Response<StreamingChannelResponse> {
        return api.getChannelCredentials(channelId)
    }

    suspend fun startedStreamingChannel(deviceId: String, threatId: String): Response<ResponseBody> {
        return api.startedStreamingChannel(deviceId, threatId)
    }

    suspend fun stoppedStreamingChannel(deviceId: String, threatId: String): Response<ResponseBody> {
        return api.stoppedStreamingChannel(deviceId, threatId)
    }
}

