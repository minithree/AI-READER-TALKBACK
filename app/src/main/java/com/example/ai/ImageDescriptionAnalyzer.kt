package com.example.ai

import android.graphics.Bitmap
import android.util.Log
import com.example.model.AppLanguage
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout

class ImageDescriptionAnalyzer {

  private fun createModel(modelName: String, level: ThinkingLevel): GenerativeModel =
    Firebase.ai.generativeModel(
      modelName = modelName,
      generationConfig = generationConfig {
        maxOutputTokens = 512
        thinkingConfig = thinkingConfig {
          thinkingLevel = level
        }
      },
    )

  // Lazy initialization prevents Firebase.ai evaluation before App Check is configured
  private val primaryModel by lazy {
    createModel(modelName = "gemini-4-hydrogen", level = ThinkingLevel.LOW)
  }

  private val fallbackModel by lazy {
    createModel(modelName = "gemini-3.5-flash-lite", level = ThinkingLevel.MINIMAL)
  }

  private val descriptionCache = LinkedHashMap<String, String>(24, 0.75f, true)
  private val quotaTracker = com.example.speech.ModelQuotaTracker()

  private fun isRateLimitFailure(e: Exception): Boolean {
    if (e is QuotaExceededException) return true
    val message = e.message.orEmpty().lowercase()
    return "429" in message ||
      "quota" in message ||
      "rate limit" in message ||
      "resource exhausted" in message ||
      "resource_exhausted" in message ||
      "too many requests" in message
  }

  private fun isTransientAiFailure(e: Exception): Boolean {
    if (e is RequestTimeoutException || e is QuotaExceededException) {
      return true
    }
    if (e is ServerException) {
      val message = e.message.orEmpty().lowercase()
      if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
        return false
      }
      return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
        TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
    }
    return false
  }

  private suspend fun <T> runWithFallback(
    block: suspend (GenerativeModel) -> T,
  ): T {
    val modelsByPreference = listOf("gemini-4-hydrogen" to primaryModel, "gemini-3.5-flash-lite" to fallbackModel)
    val orderedNames = quotaTracker.orderedCandidates(modelsByPreference.map { it.first })
    val orderedPairs = orderedNames.mapNotNull { name -> modelsByPreference.firstOrNull { it.first == name } }

    var lastException: Exception? = null
    for ((index, pair) in orderedPairs.withIndex()) {
      val (name, model) = pair
      val timeoutMs = if (index == 0) PRIMARY_TIMEOUT_MS else FALLBACK_TIMEOUT_MS
      try {
        return withTimeout(timeoutMs) { block(model) }
      } catch (e: TimeoutCancellationException) {
        currentCoroutineContext().ensureActive()
        lastException = e
        Log.w(TAG, "Vision model $name timed out after ${timeoutMs}ms; auto-switching", e)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        lastException = e
        val rateLimited = isRateLimitFailure(e)
        if (rateLimited) {
          quotaTracker.markRateLimited(name)
        }
        if (!rateLimited && !isTransientAiFailure(e)) {
          throw e
        }
        Log.w(TAG, "Vision model $name hit transient/rate-limit failure; auto-switching", e)
      }
    }
    throw (lastException ?: IllegalStateException("All vision models failed"))
  }

  suspend fun describeImage(
    bitmap: Bitmap,
    language: AppLanguage,
    onStreamChunk: (String) -> Unit = {},
  ): String {
    val prepared = scaleDownForVision(bitmap)
    val cacheKey = "${language.name}_${computeBitmapSignature(prepared)}"
    synchronized(descriptionCache) {
      descriptionCache[cacheKey]?.let { cached ->
        onStreamChunk(cached)
        return cached
      }
    }

    val promptText = if (language == AppLanguage.VI) {
      "Bạn là trình đọc màn hình cho người khiếm thị. Hãy mô tả ngắn gọn, rõ ràng hình ảnh này trong 1 đến 2 câu tiếng Việt tự nhiên. Nêu chủ thể chính, hành động/bối cảnh và đọc nhanh chữ quan trọng nếu có trong ảnh. Không dùng ký tự markdown."
    } else {
      "You are an accessibility screen reader. Describe this image concisely in 1 to 2 natural sentences. State the main subject, context, and any important visible text. Do not use markdown formatting."
    }

    val inputContent = content {
      image(prepared)
      text(promptText)
    }

    val resultText = runWithFallback { model ->
      val buffer = StringBuilder()
      model.generateContentStream(inputContent).collect { chunk ->
        val delta = chunk.text
        if (!delta.isNullOrEmpty()) {
          buffer.append(delta)
          onStreamChunk(buffer.toString())
        }
      }
      buffer.toString().trim()
    }

    if (prepared !== bitmap) {
      prepared.recycle()
    }

    if (resultText.isNotBlank()) {
      synchronized(descriptionCache) {
        if (descriptionCache.size >= 24) {
          val oldestKey = descriptionCache.keys.firstOrNull()
          if (oldestKey != null) descriptionCache.remove(oldestKey)
        }
        descriptionCache[cacheKey] = resultText
      }
    }
    return resultText
  }

  private fun scaleDownForVision(source: Bitmap, maxDimension: Int = 1024): Bitmap {
    val width = source.width
    val height = source.height
    if (width <= maxDimension && height <= maxDimension) {
      return source
    }
    val ratio = maxDimension.toFloat() / maxOf(width, height).toFloat()
    val targetW = (width * ratio).toInt().coerceAtLeast(1)
    val targetH = (height * ratio).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(source, targetW, targetH, true)
  }

  private fun computeBitmapSignature(bitmap: Bitmap): Long {
    var hash = 17L
    val stepX = (bitmap.width / 8).coerceAtLeast(1)
    val stepY = (bitmap.height / 8).coerceAtLeast(1)
    var y = 0
    while (y < bitmap.height) {
      var x = 0
      while (x < bitmap.width) {
        hash = 31L * hash + bitmap.getPixel(x, y).toLong()
        x += stepX
      }
      y += stepY
    }
    return hash
  }

  companion object {
    private const val TAG = "ImageDescriptionAI"
    private const val PRIMARY_TIMEOUT_MS = 25_000L
    private const val FALLBACK_TIMEOUT_MS = 35_000L
    private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
    private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
    private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
      "unavailable",
      "overloaded",
      "high demand",
      "resource exhausted",
      "resource_exhausted",
      "quota",
      "rate limit",
      "too many requests",
      "deadline exceeded",
    )
  }
}
