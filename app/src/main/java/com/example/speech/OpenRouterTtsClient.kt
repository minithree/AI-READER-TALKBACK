package com.example.speech

import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject

sealed interface CloudTtsResult {
  data class Success(val file: File, val modelUsed: String? = null) : CloudTtsResult
  data class Failure(
    val reason: String,
    val httpCode: Int? = null,
    val isRateLimited: Boolean = httpCode == 429,
  ) : CloudTtsResult
  data object Cancelled : CloudTtsResult
}

class OpenRouterTtsClient(
  private val client: OkHttpClient = OkHttpClient.Builder()
    .connectTimeout(12, TimeUnit.SECONDS)
    .readTimeout(25, TimeUnit.SECONDS)
    .writeTimeout(15, TimeUnit.SECONDS)
    .build(),
) {

  private val activeCall = AtomicReference<Call?>(null)

  fun cancelActiveCall() {
    activeCall.getAndSet(null)?.cancel()
  }

  fun synthesizeToFile(
    apiKey: String,
    text: String,
    targetFile: File,
  ): CloudTtsResult {
    val jsonBody = JSONObject()
      .put("model", MODEL_ID)
      .put("input", text)
      .put("response_format", "mp3")
      .toString()

    val request = Request.Builder()
      .url(ENDPOINT_URL)
      .addHeader("Authorization", "Bearer $apiKey")
      .addHeader("Content-Type", "application/json")
      .addHeader("HTTP-Referer", "https://talkback-ai.android.local")
      .addHeader("X-Title", "TalkBack AI System")
      .post(jsonBody.toRequestBody(JSON_MEDIA_TYPE))
      .build()

    val call = client.newCall(request)
    activeCall.getAndSet(call)?.cancel()

    return try {
      call.execute().use { response ->
        if (call.isCanceled()) {
          return CloudTtsResult.Cancelled
        }
        if (!response.isSuccessful) {
          val reason = if (response.code == 429) {
            "HTTP 429 Rate Limit"
          } else {
            "HTTP ${response.code}"
          }
          return CloudTtsResult.Failure(reason = reason, httpCode = response.code)
        }

        val body = response.body ?: return CloudTtsResult.Failure("Empty audio response")
        val contentType = response.header("Content-Type").orEmpty()
        if (contentType.contains("application/json", ignoreCase = true)) {
          return CloudTtsResult.Failure("Unexpected JSON error payload")
        }

        val tempFile = File(targetFile.parentFile, "${targetFile.name}.tmp")
        body.byteStream().use { input ->
          tempFile.outputStream().use { output ->
            input.copyTo(output)
          }
        }
        if (tempFile.length() <= 0L) {
          tempFile.delete()
          return CloudTtsResult.Failure("Downloaded 0-byte audio")
        }
        if (targetFile.exists()) {
          targetFile.delete()
        }
        if (!tempFile.renameTo(targetFile)) {
          tempFile.copyTo(targetFile, overwrite = true)
          tempFile.delete()
        }
        CloudTtsResult.Success(targetFile)
      }
    } catch (e: IOException) {
      if (call.isCanceled()) {
        CloudTtsResult.Cancelled
      } else {
        CloudTtsResult.Failure(e.message ?: "Network I/O error")
      }
    } finally {
      activeCall.compareAndSet(call, null)
    }
  }

  companion object {
    const val ENDPOINT_URL = "https://openrouter.ai/api/v1/audio/speech"
    const val MODEL_ID = "fish-audio/s3-pro:free"
    private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
  }
}
