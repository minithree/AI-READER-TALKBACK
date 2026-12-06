package com.example.speech

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import com.example.model.AppLanguage
import com.example.model.CacheStats
import com.example.model.CoordinatorConfig
import com.example.model.NodeSemantics
import com.example.model.SpeechLogEntry
import com.example.model.SpeechPlaybackState
import com.example.model.SpeechSourceTier
import com.example.security.KeyAndConfigStore
import java.io.File
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

interface Mp3AudioPlayer {
  fun play(file: File, onComplete: () -> Unit, onError: () -> Unit): Boolean
  fun stop()
  fun release()
}

interface LocalTtsEngine {
  fun speak(text: String, language: AppLanguage, rate: Float, pitch: Float, onDone: () -> Unit)
  fun stop()
  fun shutdown()
}

class AndroidMp3AudioPlayer : Mp3AudioPlayer {
  private var mediaPlayer: MediaPlayer? = null

  @Synchronized
  override fun play(file: File, onComplete: () -> Unit, onError: () -> Unit): Boolean {
    stop()
    val finished = AtomicBoolean(false)
    return try {
      val player = MediaPlayer().apply {
        setAudioAttributes(
          AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
            .build(),
        )
        setDataSource(file.absolutePath)
        setOnCompletionListener {
          if (finished.compareAndSet(false, true)) {
            onComplete()
          }
        }
        setOnErrorListener { _, _, _ ->
          if (finished.compareAndSet(false, true)) {
            onError()
          }
          true
        }
        prepare()
        start()
      }
      mediaPlayer = player
      true
    } catch (_: Exception) {
      stop()
      false
    }
  }

  @Synchronized
  override fun stop() {
    mediaPlayer?.let { player ->
      runCatching { player.setOnCompletionListener(null) }
      runCatching { player.setOnErrorListener(null) }
      runCatching {
        if (player.isPlaying) {
          player.stop()
        }
      }
      runCatching { player.reset() }
      runCatching { player.release() }
    }
    mediaPlayer = null
  }

  @Synchronized
  override fun release() {
    stop()
  }
}

class AndroidLocalTtsEngine(context: Context) : LocalTtsEngine {
  private val appContext = context.applicationContext
  private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
  @Volatile private var isReady = false
  @Volatile private var isShutDown = false
  @Volatile private var pendingUtterance: (() -> Unit)? = null
  @Volatile private var currentDoneCallback: (() -> Unit)? = null
  @Volatile private var tts: TextToSpeech? = null

  init {
    val initTts = {
      if (!isShutDown) {
        var created: TextToSpeech? = null
        created = TextToSpeech(appContext) { status ->
          if (status == TextToSpeech.SUCCESS && !isShutDown) {
            isReady = true
            created?.setOnUtteranceProgressListener(
              object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) = Unit
                override fun onDone(utteranceId: String?) {
                  val cb = currentDoneCallback
                  currentDoneCallback = null
                  cb?.invoke()
                }

                @Deprecated("Deprecated in Java")
                override fun onError(utteranceId: String?) {
                  val cb = currentDoneCallback
                  currentDoneCallback = null
                  cb?.invoke()
                }

                override fun onError(utteranceId: String?, errorCode: Int) {
                  val cb = currentDoneCallback
                  currentDoneCallback = null
                  cb?.invoke()
                }
              },
            )
            pendingUtterance?.invoke()
            pendingUtterance = null
          }
        }
        tts = created
      }
    }
    if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
      initTts()
    } else {
      mainHandler.post(initTts)
    }
  }

  override fun speak(
    text: String,
    language: AppLanguage,
    rate: Float,
    pitch: Float,
    onDone: () -> Unit,
  ) {
    val runSpeak: () -> Unit = {
      val engine = tts
      if (engine != null && isReady) {
        val targetLocale = if (language == AppLanguage.VI) Locale("vi", "VN") else Locale.US
        val availability = engine.isLanguageAvailable(targetLocale)
        if (availability >= TextToSpeech.LANG_AVAILABLE) {
          engine.language = targetLocale
        } else if (language == AppLanguage.VI &&
          engine.isLanguageAvailable(Locale("vi")) >= TextToSpeech.LANG_AVAILABLE
        ) {
          engine.language = Locale("vi")
        } else {
          engine.language = Locale.getDefault()
        }
        engine.setSpeechRate(rate.coerceIn(0.5f, 2.0f))
        engine.setPitch(pitch.coerceIn(0.5f, 2.0f))
        currentDoneCallback = onDone
        val utteranceId = UUID.randomUUID().toString()
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, utteranceId)
      } else {
        onDone()
      }
    }

    if (isReady) {
      runSpeak()
    } else {
      pendingUtterance = runSpeak
    }
  }

  override fun stop() {
    pendingUtterance = null
    currentDoneCallback = null
    runCatching { tts?.stop() }
  }

  override fun shutdown() {
    isShutDown = true
    mainHandler.removeCallbacksAndMessages(null)
    stop()
    val engine = tts
    tts = null
    isReady = false
    if (engine != null) {
      if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
        Thread({ runCatching { engine.shutdown() } }, "TalkBackTtsShutdown").start()
      } else {
        runCatching { engine.shutdown() }
      }
    }
  }
}

class SpeechCoordinator(
  private val cacheDir: File,
  private val apiKeyStore: KeyAndConfigStore,
  private val openRouterClient: OpenRouterTtsClient = OpenRouterTtsClient(),
  private val mp3Player: Mp3AudioPlayer,
  private val localTts: LocalTtsEngine,
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
  private val clockMs: () -> Long = { System.currentTimeMillis() },
  private val geminiTtsClient: AiTtsSynthesizer? = null,
) {

  private var scope = CoroutineScope(SupervisorJob() + ioDispatcher)
  private var activeJob: Job? = null
  private var prefetchJob: Job? = null
  @Volatile private var inFlightPrefetchKey: String? = null
  @Volatile private var geminiRateLimitUntilMs: Long = 0L
  @Volatile private var openRouterRateLimitUntilMs: Long = 0L

  private val logIdCounter = AtomicLong(1L)
  private val utteranceTokenCounter = AtomicLong(0L)
  private val debounceLock = Any()
  private var lastSpokenText: String? = null
  private var lastSpokenAtMs: Long = 0L

  private val _config = MutableStateFlow(apiKeyStore.loadConfig())
  val config: StateFlow<CoordinatorConfig> = _config.asStateFlow()

  private val _playbackState = MutableStateFlow(SpeechPlaybackState())
  val playbackState: StateFlow<SpeechPlaybackState> = _playbackState.asStateFlow()

  private val _logs = MutableStateFlow<List<SpeechLogEntry>>(emptyList())
  val logs: StateFlow<List<SpeechLogEntry>> = _logs.asStateFlow()

  private val _cacheStats = MutableStateFlow(CacheStats())
  val cacheStats: StateFlow<CacheStats> = _cacheStats.asStateFlow()

  init {
    scope.launch {
      _cacheStats.value = computeCacheStats()
    }
  }

  fun updateConfig(transform: (CoordinatorConfig) -> CoordinatorConfig) {
    val updated = transform(_config.value)
    _config.value = updated
    apiKeyStore.saveConfig(updated)
  }

  fun prefetch(text: String) {
    val synthesizer = geminiTtsClient ?: return
    val currentConfig = _config.value
    if (!currentConfig.freeAiTtsEnabled) return
    if (clockMs() < geminiRateLimitUntilMs) return
    val normalized = text.trim()
    if (normalized.isEmpty()) return

    val languageCode = if (currentConfig.language == AppLanguage.VI) "vi-VN" else "en-US"
    val voiceId = currentConfig.aiTtsVoice.voiceName
    val aiCacheFileName = Md5Hasher.aiCacheFileName(
      text = normalized,
      voiceName = voiceId,
      languageCode = languageCode,
      highQuality = currentConfig.aiTtsHighQuality,
    )
    val aiCacheFile = File(cacheDir, aiCacheFileName)
    if (aiCacheFile.exists() && aiCacheFile.length() > MIN_WAV_BYTES) return
    if (inFlightPrefetchKey == aiCacheFileName && prefetchJob?.isActive == true) return

    if (!scope.coroutineContext[Job]!!.isActive) {
      scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    }

    prefetchJob?.cancel()
    inFlightPrefetchKey = aiCacheFileName
    prefetchJob = scope.launch {
      try {
        val res = synthesizer.synthesizeToFile(
          text = normalized,
          language = currentConfig.language,
          voiceId = voiceId,
          highQuality = currentConfig.aiTtsHighQuality,
          targetFile = aiCacheFile,
        )
        if (res is CloudTtsResult.Success) {
          refreshCacheStats()
        }
      } catch (_: CancellationException) {
        // Prefetch aborted intentionally
      } finally {
        if (inFlightPrefetchKey == aiCacheFileName) {
          inFlightPrefetchKey = null
        }
      }
    }
  }

  fun speak(
    text: String,
    sourceApp: String = "TalkBack AI",
    eventType: String = "FOCUS",
    semantics: NodeSemantics? = null,
    bypassDebounce: Boolean = false,
    onUtteranceFinished: (() -> Unit)? = null,
  ) {
    val normalized = text.trim()
    if (normalized.isEmpty()) return

    val now = clockMs()
    val currentConfig = _config.value
    synchronized(debounceLock) {
      if (!bypassDebounce &&
        normalized == lastSpokenText &&
        (now - lastSpokenAtMs) < currentConfig.debounceMs
      ) {
        appendLog(
          SpeechLogEntry(
            id = logIdCounter.getAndIncrement(),
            timestampMs = now,
            sourceApp = sourceApp,
            eventType = eventType,
            spokenText = normalized,
            tier = SpeechSourceTier.DEBOUNCED,
            latencyMs = 0L,
            cacheKey = Md5Hasher.cacheFileName(normalized),
            detail = "${now - lastSpokenAtMs}ms < ${currentConfig.debounceMs}ms",
          ),
        )
        return
      }
      lastSpokenText = normalized
      lastSpokenAtMs = now
    }

    val languageCode = if (currentConfig.language == AppLanguage.VI) "vi-VN" else "en-US"
    val voiceId = currentConfig.aiTtsVoice.voiceName
    val aiCacheFileName = Md5Hasher.aiCacheFileName(
      text = normalized,
      voiceName = voiceId,
      languageCode = languageCode,
      highQuality = currentConfig.aiTtsHighQuality,
    )
    val aiCacheFile = File(cacheDir, aiCacheFileName)
    val legacyCacheFileName = Md5Hasher.cacheFileName(normalized)
    val legacyCacheFile = File(cacheDir, legacyCacheFileName)

    // Interrupt any active HTTP request, MediaPlayer, or local TTS before starting
    stopInternal(recordInterrupt = false, preservePrefetchKey = aiCacheFileName)

    if (!scope.coroutineContext[Job]!!.isActive) {
      scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    }

    val utteranceToken = utteranceTokenCounter.incrementAndGet()

    _playbackState.value = SpeechPlaybackState(
      isSpeaking = true,
      currentText = normalized,
      activeTier = null,
      lastSemantics = semantics,
    )

    val notifyDoneIfActive = {
      if (utteranceTokenCounter.get() == utteranceToken) {
        scope.launch {
          if (utteranceTokenCounter.get() == utteranceToken) {
            _playbackState.update { state ->
              if (state.currentText == normalized) state.copy(isSpeaking = false) else state
            }
            onUtteranceFinished?.invoke()
          }
        }
      }
    }

    activeJob = scope.launch {
      val startedAt = clockMs()
      try {
        // Join matching prefetch if it was already synthesizing this exact phrase
        val matchingPrefetch = if (inFlightPrefetchKey == aiCacheFileName) prefetchJob else null
        matchingPrefetch?.join()

        // Step 1: Local MD5 Cache (AI WAV cache or legacy MP3 cache)
        if (currentConfig.freeAiTtsEnabled && aiCacheFile.exists() && aiCacheFile.length() > MIN_WAV_BYTES) {
          val played = playCachedFile(
            file = aiCacheFile,
            text = normalized,
            tier = SpeechSourceTier.CACHE,
            sourceApp = sourceApp,
            eventType = eventType,
            cacheFileName = aiCacheFileName,
            latencyMs = clockMs() - startedAt,
            detail = "AI WAV (${aiCacheFile.length()} B)",
            onFinished = notifyDoneIfActive,
          )
          if (played) return@launch
          runCatching { aiCacheFile.delete() }
          refreshCacheStats()
        }

        if (legacyCacheFile.exists() && legacyCacheFile.length() > 0L) {
          val played = playCachedFile(
            file = legacyCacheFile,
            text = normalized,
            tier = SpeechSourceTier.CACHE,
            sourceApp = sourceApp,
            eventType = eventType,
            cacheFileName = legacyCacheFileName,
            latencyMs = clockMs() - startedAt,
            detail = "Hit ${legacyCacheFile.length()} B",
            onFinished = notifyDoneIfActive,
          )
          if (played) return@launch
          runCatching { legacyCacheFile.delete() }
          refreshCacheStats()
        }

        var fallbackReason = ""

        // Step 2: Free Gemini AI TTS (supports Vietnamese vi-VN & English en-US, zero API key)
        val geminiCoolingDown = clockMs() < geminiRateLimitUntilMs
        if (geminiTtsClient != null && currentConfig.freeAiTtsEnabled && !geminiCoolingDown) {
          when (
            val result = geminiTtsClient.synthesizeToFile(
              text = normalized,
              language = currentConfig.language,
              voiceId = voiceId,
              highQuality = currentConfig.aiTtsHighQuality,
              targetFile = aiCacheFile,
            )
          ) {
            is CloudTtsResult.Cancelled -> return@launch
            is CloudTtsResult.Success -> {
              geminiRateLimitUntilMs = 0L
              refreshCacheStats()
              val defaultModelTag = if (currentConfig.aiTtsHighQuality) {
                GeminiTtsClient.MODEL_STUDIO
              } else {
                GeminiTtsClient.MODEL_LITE
              }
              val effectiveModel = result.modelUsed ?: defaultModelTag
              val played = playCachedFile(
                file = result.file,
                text = normalized,
                tier = SpeechSourceTier.GEMINI_AI,
                sourceApp = sourceApp,
                eventType = eventType,
                cacheFileName = aiCacheFileName,
                latencyMs = clockMs() - startedAt,
                detail = "$effectiveModel • $voiceId ($languageCode)",
                onFinished = notifyDoneIfActive,
              )
              if (played) return@launch
              runCatching { result.file.delete() }
              refreshCacheStats()
              fallbackReason = "AI WAV decode error"
            }
            is CloudTtsResult.Failure -> {
              if (result.isRateLimited) {
                geminiRateLimitUntilMs = clockMs() + ENGINE_RATE_LIMIT_COOLDOWN_MS
                fallbackReason = "AI rate-limited -> auto-switched"
              } else {
                fallbackReason = result.reason
              }
            }
          }
        } else if (!currentConfig.freeAiTtsEnabled) {
          fallbackReason = "Free AI TTS disabled"
        } else if (geminiCoolingDown) {
          fallbackReason = "AI cooldown -> auto-switched"
        }

        // Step 3: OpenRouter API (fish-audio/s3-pro:free) — disabled automatically for VI (unsupported)
        val (apiKey, _) = apiKeyStore.resolveEffectiveApiKey()
        val openRouterSupportedForLanguage = currentConfig.language != AppLanguage.VI
        val openRouterCoolingDown = clockMs() < openRouterRateLimitUntilMs
        if (!openRouterSupportedForLanguage) {
          if (fallbackReason.isBlank()) {
            fallbackReason = "OpenRouter disabled for VI"
          }
        } else if (openRouterCoolingDown) {
          if (fallbackReason.isBlank()) {
            fallbackReason = "OpenRouter cooldown -> Local TTS"
          }
        } else if (currentConfig.preferCloudTts && !apiKey.isNullOrBlank()) {
          when (val result = openRouterClient.synthesizeToFile(apiKey, normalized, legacyCacheFile)) {
            is CloudTtsResult.Cancelled -> return@launch
            is CloudTtsResult.Success -> {
              openRouterRateLimitUntilMs = 0L
              refreshCacheStats()
              val played = playCachedFile(
                file = result.file,
                text = normalized,
                tier = SpeechSourceTier.OPENROUTER,
                sourceApp = sourceApp,
                eventType = eventType,
                cacheFileName = legacyCacheFileName,
                latencyMs = clockMs() - startedAt,
                detail = OpenRouterTtsClient.MODEL_ID,
                onFinished = notifyDoneIfActive,
              )
              if (played) return@launch
              runCatching { result.file.delete() }
              refreshCacheStats()
              fallbackReason = "MediaPlayer decode error"
            }
            is CloudTtsResult.Failure -> {
              if (result.isRateLimited) {
                openRouterRateLimitUntilMs = clockMs() + ENGINE_RATE_LIMIT_COOLDOWN_MS
                fallbackReason = "OpenRouter rate-limited -> Local TTS"
              } else {
                fallbackReason = result.reason
              }
            }
          }
        } else if (fallbackReason.isBlank()) {
          fallbackReason = if (!currentConfig.preferCloudTts) {
            "Cloud TTS disabled"
          } else {
            "Missing API key"
          }
        }

        // Step 4: Fallback Android TextToSpeech locally
        if (utteranceTokenCounter.get() != utteranceToken) return@launch

        _playbackState.update {
          it.copy(isSpeaking = true, activeTier = SpeechSourceTier.LOCAL_TTS)
        }
        appendLog(
          SpeechLogEntry(
            id = logIdCounter.getAndIncrement(),
            timestampMs = clockMs(),
            sourceApp = sourceApp,
            eventType = eventType,
            spokenText = normalized,
            tier = SpeechSourceTier.LOCAL_TTS,
            latencyMs = clockMs() - startedAt,
            cacheKey = legacyCacheFileName,
            detail = fallbackReason,
          ),
        )
        localTts.speak(
          text = normalized,
          language = currentConfig.language,
          rate = currentConfig.localSpeechRate,
          pitch = currentConfig.localPitch,
        ) {
          notifyDoneIfActive()
        }
      } catch (_: CancellationException) {
        // Interrupted intentionally by stop()
      }
    }
  }

  private fun playCachedFile(
    file: File,
    text: String,
    tier: SpeechSourceTier,
    sourceApp: String,
    eventType: String,
    cacheFileName: String,
    latencyMs: Long,
    detail: String,
    onFinished: () -> Unit,
  ): Boolean {
    _playbackState.update { it.copy(isSpeaking = true, activeTier = tier) }
    val started = mp3Player.play(
      file = file,
      onComplete = onFinished,
      onError = onFinished,
    )
    if (started) {
      appendLog(
        SpeechLogEntry(
          id = logIdCounter.getAndIncrement(),
          timestampMs = clockMs(),
          sourceApp = sourceApp,
          eventType = eventType,
          spokenText = text,
          tier = tier,
          latencyMs = latencyMs,
          cacheKey = cacheFileName,
          detail = detail,
        ),
      )
    }
    return started
  }

  fun stop() {
    stopInternal(recordInterrupt = true, preservePrefetchKey = null)
  }

  private fun stopInternal(
    recordInterrupt: Boolean,
    preservePrefetchKey: String?,
  ) {
    utteranceTokenCounter.incrementAndGet()
    val wasSpeaking = _playbackState.value.isSpeaking
    val prevText = _playbackState.value.currentText
    activeJob?.cancel()
    activeJob = null
    if (preservePrefetchKey == null || inFlightPrefetchKey != preservePrefetchKey) {
      prefetchJob?.cancel()
      prefetchJob = null
      inFlightPrefetchKey = null
      geminiTtsClient?.cancelActiveCall()
    }
    openRouterClient.cancelActiveCall()
    mp3Player.stop()
    localTts.stop()
    _playbackState.update { it.copy(isSpeaking = false, activeTier = null) }

    if (recordInterrupt && wasSpeaking && prevText.isNotBlank()) {
      appendLog(
        SpeechLogEntry(
          id = logIdCounter.getAndIncrement(),
          timestampMs = clockMs(),
          sourceApp = "System",
          eventType = "INTERRUPT",
          spokenText = prevText,
          tier = SpeechSourceTier.INTERRUPTED,
          latencyMs = 0L,
          cacheKey = null,
          detail = "stop() invoked",
        ),
      )
    }
  }

  fun clearCache(): Int {
    val files = cacheDir.listFiles { _, name ->
      name.startsWith("tts_") &&
        (name.endsWith(".mp3") || name.endsWith(".mp3.tmp") ||
          name.endsWith(".wav") || name.endsWith(".wav.tmp"))
    } ?: emptyArray()
    var deleted = 0
    files.forEach { file ->
      if (file.delete()) deleted++
    }
    refreshCacheStats()
    return deleted
  }

  fun refreshCacheStats() {
    _cacheStats.value = computeCacheStats()
  }

  private fun computeCacheStats(): CacheStats {
    val files = cacheDir.listFiles { _, name ->
      name.startsWith("tts_") && (name.endsWith(".mp3") || name.endsWith(".wav"))
    } ?: emptyArray()
    val totalBytes = files.sumOf { it.length() }
    return CacheStats(fileCount = files.size, totalBytes = totalBytes)
  }

  fun clearLogs() {
    _logs.value = emptyList()
  }

  private fun appendLog(entry: SpeechLogEntry) {
    _logs.update { current ->
      (listOf(entry) + current).take(MAX_LOG_ENTRIES)
    }
  }

  fun shutdown() {
    stopInternal(recordInterrupt = false, preservePrefetchKey = null)
    scope.cancel()
    mp3Player.release()
    localTts.shutdown()
  }

  companion object {
    private const val MAX_LOG_ENTRIES = 60
    private const val MIN_WAV_BYTES = 44L
    const val ENGINE_RATE_LIMIT_COOLDOWN_MS = 45_000L
  }
}
