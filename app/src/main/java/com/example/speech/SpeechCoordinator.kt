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
          onComplete()
        }
        setOnErrorListener { _, _, _ ->
          onError()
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
  @Volatile private var isReady = false
  @Volatile private var pendingUtterance: (() -> Unit)? = null
  @Volatile private var currentDoneCallback: (() -> Unit)? = null

  private var tts: TextToSpeech? = TextToSpeech(appContext) { status ->
    if (status == TextToSpeech.SUCCESS) {
      isReady = true
      tts?.setOnUtteranceProgressListener(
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
) {

  private var scope = CoroutineScope(SupervisorJob() + ioDispatcher)
  private var activeJob: Job? = null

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

    // Interrupt any active HTTP request, MediaPlayer, or local TTS before starting
    stopInternal(recordInterrupt = false)

    if (!scope.coroutineContext[Job]!!.isActive) {
      scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    }

    val utteranceToken = utteranceTokenCounter.incrementAndGet()
    val cacheFileName = Md5Hasher.cacheFileName(normalized)
    val cacheFile = File(cacheDir, cacheFileName)

    _playbackState.value = SpeechPlaybackState(
      isSpeaking = true,
      currentText = normalized,
      activeTier = null,
      lastSemantics = semantics,
    )

    val notifyDoneIfActive = {
      if (utteranceTokenCounter.get() == utteranceToken) {
        _playbackState.update { state ->
          if (state.currentText == normalized) state.copy(isSpeaking = false) else state
        }
        onUtteranceFinished?.invoke()
      }
    }

    activeJob = scope.launch {
      val startedAt = clockMs()
      try {
        // Step 1: Local MD5 Cache
        if (cacheFile.exists() && cacheFile.length() > 0L) {
          val played = playCachedFile(
            file = cacheFile,
            text = normalized,
            tier = SpeechSourceTier.CACHE,
            sourceApp = sourceApp,
            eventType = eventType,
            cacheFileName = cacheFileName,
            latencyMs = clockMs() - startedAt,
            detail = "Hit ${cacheFile.length()} B",
            onFinished = notifyDoneIfActive,
          )
          if (played) return@launch
          runCatching { cacheFile.delete() }
          refreshCacheStats()
        }

        // Step 2: OpenRouter API (fish-audio/s3-pro:free)
        val (apiKey, _) = apiKeyStore.resolveEffectiveApiKey()
        var fallbackReason = if (!currentConfig.preferCloudTts) {
          "Cloud TTS disabled"
        } else if (apiKey.isNullOrBlank()) {
          "Missing API key"
        } else {
          ""
        }

        if (currentConfig.preferCloudTts && !apiKey.isNullOrBlank()) {
          when (val result = openRouterClient.synthesizeToFile(apiKey, normalized, cacheFile)) {
            is CloudTtsResult.Cancelled -> return@launch
            is CloudTtsResult.Success -> {
              refreshCacheStats()
              val played = playCachedFile(
                file = result.file,
                text = normalized,
                tier = SpeechSourceTier.OPENROUTER,
                sourceApp = sourceApp,
                eventType = eventType,
                cacheFileName = cacheFileName,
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
              fallbackReason = result.reason
            }
          }
        }

        // Step 3: Fallback Android TextToSpeech locally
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
            cacheKey = cacheFileName,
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
    stopInternal(recordInterrupt = true)
  }

  private fun stopInternal(recordInterrupt: Boolean) {
    utteranceTokenCounter.incrementAndGet()
    val wasSpeaking = _playbackState.value.isSpeaking
    val prevText = _playbackState.value.currentText
    activeJob?.cancel()
    activeJob = null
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
      name.startsWith("tts_") && (name.endsWith(".mp3") || name.endsWith(".mp3.tmp"))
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
      name.startsWith("tts_") && name.endsWith(".mp3")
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
    stopInternal(recordInterrupt = false)
    scope.cancel()
    mp3Player.release()
    localTts.shutdown()
  }

  companion object {
    private const val MAX_LOG_ENTRIES = 60
  }
}
