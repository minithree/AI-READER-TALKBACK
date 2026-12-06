package com.example.speech

import android.content.Context
import android.util.Log
import com.example.ai.ensureAppCheckConfigured
import com.example.model.AppLanguage
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.InlineDataPart
import com.google.firebase.ai.type.PublicPreviewAPI
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.ResponseModality
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.SpeechConfig
import com.google.firebase.ai.type.SpeechMetadata
import com.google.firebase.ai.type.Voice
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.job
import kotlinx.coroutines.withTimeout

interface AiTtsSynthesizer {
  suspend fun synthesizeToFile(
    text: String,
    language: AppLanguage,
    voiceId: String,
    highQuality: Boolean,
    targetFile: File,
  ): CloudTtsResult

  fun cancelActiveCall()
}

/**
 * Tracks per-model rate-limit / quota cooldowns so requests automatically skip limited models
 * and switch to healthy fallback models immediately.
 */
class ModelQuotaTracker(
  private val cooldownDurationMs: Long = DEFAULT_COOLDOWN_MS,
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) {
  private val cooldownUntil = ConcurrentHashMap<String, Long>()

  fun markRateLimited(modelName: String) {
    cooldownUntil[modelName] = clockMs() + cooldownDurationMs
  }

  fun isInCooldown(modelName: String): Boolean {
    val until = cooldownUntil[modelName] ?: return false
    if (clockMs() >= until) {
      cooldownUntil.remove(modelName, until)
      return false
    }
    return true
  }

  fun orderedCandidates(preferredOrder: List<String>): List<String> {
    val healthy = preferredOrder.filterNot { isInCooldown(it) }
    val cooled = preferredOrder.filter { isInCooldown(it) }
    return healthy + cooled
  }

  fun clear() {
    cooldownUntil.clear()
  }

  companion object {
    const val DEFAULT_COOLDOWN_MS = 90_000L
  }
}

class GeminiTtsClient(
  context: Context,
  private val clockMs: () -> Long = { System.currentTimeMillis() },
) : AiTtsSynthesizer {

  private val appContext = context.applicationContext
  private val activeJob = AtomicReference<Job?>(null)
  private val quotaTracker = ModelQuotaTracker(clockMs = clockMs)

  override fun cancelActiveCall() {
    activeJob.getAndSet(null)?.cancel()
  }

  @OptIn(PublicPreviewAPI::class)
  private fun createModel(
    modelName: String,
    voiceId: String,
    languageCode: String,
  ): GenerativeModel {
    val config = generationConfig {
      responseModalities = listOf(ResponseModality.AUDIO)
      speechConfig = SpeechConfig(
        voice = Voice(voiceId),
        languageCode = languageCode,
      )
    }
    return Firebase.ai.generativeModel(
      modelName = modelName,
      generationConfig = config,
    )
  }

  @OptIn(PublicPreviewAPI::class)
  override suspend fun synthesizeToFile(
    text: String,
    language: AppLanguage,
    voiceId: String,
    highQuality: Boolean,
    targetFile: File,
  ): CloudTtsResult {
    val cleanText = WavAudioNormalizer.sanitizeTextForSpeech(text)
    if (cleanText.isEmpty()) {
      return CloudTtsResult.Failure("Empty speech text")
    }

    ensureAppCheckConfigured(appContext)

    val job = currentCoroutineContext().job
    activeJob.set(job)

    val primaryModelName = if (highQuality) MODEL_STUDIO else MODEL_LITE
    val fallbackModelName = if (highQuality) MODEL_LITE else MODEL_STUDIO
    val candidateModels = quotaTracker.orderedCandidates(listOf(primaryModelName, fallbackModelName))
    val languageCode = if (language == AppLanguage.VI) "vi-VN" else "en-US"
    val stylePrompt = if (language == AppLanguage.VI) {
      "Natural, clear Vietnamese narrator, warm and steady pacing"
    } else {
      "Natural, clear accessibility narrator, steady pacing"
    }

    val prompt = content {
      text(cleanText, SpeechMetadata(style = stylePrompt))
    }

    return try {
      var chosenModel: String? = null
      var audioResult: Pair<ByteArray, String?>? = null
      var lastError: Exception? = null
      var sawRateLimit = false

      for ((index, modelName) in candidateModels.withIndex()) {
        val timeoutMs = if (index == 0) PRIMARY_TIMEOUT_MS else FALLBACK_TIMEOUT_MS
        try {
          audioResult = withTimeout(timeoutMs) {
            generateAudioBytes(
              createModel(modelName, voiceId, languageCode),
              prompt,
            )
          }
          chosenModel = modelName
          break
        } catch (e: TimeoutCancellationException) {
          currentCoroutineContext().ensureActive()
          lastError = e
          Log.w(TAG, "$modelName timed out after ${timeoutMs}ms; auto-switching", e)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          lastError = e
          val rateLimited = isRateLimitFailure(e)
          if (rateLimited) {
            sawRateLimit = true
            quotaTracker.markRateLimited(modelName)
          }
          if (!rateLimited && !isTransientAiFailure(e)) {
            throw e
          }
          Log.w(TAG, "$modelName transient/rate-limit failure; auto-switching", e)
        }
      }

      val (audioBytes, mimeType) = audioResult
        ?: return CloudTtsResult.Failure(
          reason = if (sawRateLimit) {
            "Gemini TTS rate-limited (auto-switched)"
          } else {
            lastError?.message ?: "Gemini TTS failed"
          },
          httpCode = if (sawRateLimit) 429 else null,
          isRateLimited = sawRateLimit,
        )

      if (audioBytes.isEmpty()) {
        return CloudTtsResult.Failure("Gemini TTS returned empty audio")
      }

      val playableBytes = WavAudioNormalizer.ensurePlayableWavBytes(audioBytes, mimeType)
      val parentDir = targetFile.parentFile
      if (parentDir != null && !parentDir.exists()) {
        parentDir.mkdirs()
      }
      val tempFile = File(parentDir, "${targetFile.name}.tmp")
      tempFile.writeBytes(playableBytes)
      if (tempFile.length() <= 0L) {
        tempFile.delete()
        return CloudTtsResult.Failure("Wrote 0-byte WAV file")
      }
      if (targetFile.exists()) {
        targetFile.delete()
      }
      if (!tempFile.renameTo(targetFile)) {
        tempFile.copyTo(targetFile, overwrite = true)
        tempFile.delete()
      }
      val modelTag = if (chosenModel != null && chosenModel != primaryModelName) {
        "$chosenModel (Auto-switch)"
      } else {
        chosenModel
      }
      CloudTtsResult.Success(targetFile, modelUsed = modelTag)
    } catch (_: CancellationException) {
      CloudTtsResult.Cancelled
    } catch (e: Exception) {
      val rateLimited = isRateLimitFailure(e)
      Log.w(TAG, "Gemini AI TTS failed: ${e.message}", e)
      CloudTtsResult.Failure(
        reason = e.message ?: "Gemini TTS error",
        httpCode = if (rateLimited) 429 else null,
        isRateLimited = rateLimited,
      )
    } finally {
      activeJob.compareAndSet(job, null)
    }
  }

  private suspend fun generateAudioBytes(
    model: GenerativeModel,
    prompt: com.google.firebase.ai.type.Content,
  ): Pair<ByteArray, String?> {
    val response = model.generateContent(prompt)
    val parts = response.candidates
      .firstOrNull()
      ?.content
      ?.parts
      .orEmpty()
      .filterIsInstance<InlineDataPart>()
      .filter { it.inlineData.isNotEmpty() }

    if (parts.isEmpty()) {
      return ByteArray(0) to null
    }
    if (parts.size == 1) {
      return parts.first().inlineData to parts.first().mimeType
    }

    val firstMime = parts.first().mimeType
    val buffer = ByteArrayOutputStream()
    parts.forEachIndexed { index, part ->
      val chunk = part.inlineData
      if (index > 0 && WavAudioNormalizer.hasRiffWaveHeader(chunk) && chunk.size > 44) {
        buffer.write(chunk, 44, chunk.size - 44)
      } else {
        buffer.write(chunk)
      }
    }
    val combined = buffer.toByteArray()
    if (WavAudioNormalizer.hasRiffWaveHeader(combined) && combined.size > 44) {
      val rawPcm = combined.copyOfRange(44, combined.size)
      return WavAudioNormalizer.wrapPcm16MonoAsWav(
        pcmBytes = rawPcm,
        sampleRateHz = WavAudioNormalizer.extractSampleRateHz(firstMime),
      ) to "audio/wav"
    }
    return combined to firstMime
  }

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

  companion object {
    private const val TAG = "GeminiTtsClient"
    const val MODEL_LITE = "gemini-3.8-flash-lite-tts"
    const val MODEL_STUDIO = "gemini-3.8-flash-tts"
    private const val PRIMARY_TIMEOUT_MS = 12_000L
    private const val FALLBACK_TIMEOUT_MS = 16_000L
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
