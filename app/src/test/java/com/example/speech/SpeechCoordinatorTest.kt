package com.example.speech

import com.example.model.ApiKeySource
import com.example.model.AppLanguage
import com.example.model.CoordinatorConfig
import com.example.model.SpeechSourceTier
import com.example.security.KeyAndConfigStore
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SpeechCoordinatorTest {

  private lateinit var tempCacheDir: File
  private lateinit var keyStore: FakeKeyStore
  private var fakeTimeMs = 10_000L

  private class FakeKeyStore : KeyAndConfigStore {
    var apiKey: String? = null
    var config: CoordinatorConfig = CoordinatorConfig()

    override fun resolveEffectiveApiKey(): Pair<String?, ApiKeySource> {
      return if (apiKey.isNullOrBlank()) {
        null to ApiKeySource.NONE
      } else {
        apiKey to ApiKeySource.ENCRYPTED_PREFS
      }
    }

    override fun loadConfig(): CoordinatorConfig = config

    override fun saveConfig(config: CoordinatorConfig) {
      this.config = config
    }
  }

  private class FakeMp3Player : Mp3AudioPlayer {
    var playedFiles = mutableListOf<File>()
    var stopCalls = 0
    override fun play(file: File, onComplete: () -> Unit, onError: () -> Unit): Boolean {
      playedFiles.add(file)
      return true
    }

    override fun stop() {
      stopCalls++
    }

    override fun release() {
      stop()
    }
  }

  private class FakeLocalTts : LocalTtsEngine {
    var spokenTexts = mutableListOf<String>()
    var stopCalls = 0
    override fun speak(
      text: String,
      language: AppLanguage,
      rate: Float,
      pitch: Float,
      onDone: () -> Unit,
    ) {
      spokenTexts.add(text)
      onDone()
    }

    override fun stop() {
      stopCalls++
    }

    override fun shutdown() {
      stop()
    }
  }

  @Before
  fun setup() {
    tempCacheDir = Files.createTempDirectory("speech_coord_test").toFile()
    keyStore = FakeKeyStore()
  }

  @After
  fun tearDown() {
    tempCacheDir.deleteRecursively()
  }

  @Test
  fun `cache hit plays mp3 immediately without calling local tts`() {
    val mp3Player = FakeMp3Player()
    val localTts = FakeLocalTts()
    val coordinator = SpeechCoordinator(
      cacheDir = tempCacheDir,
      apiKeyStore = keyStore,
      mp3Player = mp3Player,
      localTts = localTts,
      ioDispatcher = Dispatchers.Unconfined,
      clockMs = { fakeTimeMs },
    )

    val phrase = "Mở cài đặt"
    val cachedFile = File(tempCacheDir, Md5Hasher.cacheFileName(phrase))
    cachedFile.writeBytes(byteArrayOf(0x49, 0x44, 0x33, 0x03))

    coordinator.speak(phrase)

    assertEquals(1, mp3Player.playedFiles.size)
    assertEquals(cachedFile.name, mp3Player.playedFiles.first().name)
    assertTrue(localTts.spokenTexts.isEmpty())
    assertEquals(SpeechSourceTier.CACHE, coordinator.logs.value.first().tier)

    coordinator.shutdown()
  }

  @Test
  fun `missing api key falls back to local tts`() {
    val mp3Player = FakeMp3Player()
    val localTts = FakeLocalTts()
    val coordinator = SpeechCoordinator(
      cacheDir = tempCacheDir,
      apiKeyStore = keyStore,
      mp3Player = mp3Player,
      localTts = localTts,
      ioDispatcher = Dispatchers.Unconfined,
      clockMs = { fakeTimeMs },
    )

    coordinator.speak("Thông báo mới")

    assertTrue(mp3Player.playedFiles.isEmpty())
    assertEquals(listOf("Thông báo mới"), localTts.spokenTexts)
    assertEquals(SpeechSourceTier.LOCAL_TTS, coordinator.logs.value.first().tier)

    coordinator.shutdown()
  }

  @Test
  fun `identical phrase within 500ms is debounced`() {
    val mp3Player = FakeMp3Player()
    val localTts = FakeLocalTts()
    val coordinator = SpeechCoordinator(
      cacheDir = tempCacheDir,
      apiKeyStore = keyStore,
      mp3Player = mp3Player,
      localTts = localTts,
      ioDispatcher = Dispatchers.Unconfined,
      clockMs = { fakeTimeMs },
    )

    coordinator.speak("Nút quay lại")
    fakeTimeMs += 200L
    coordinator.speak("Nút quay lại")

    assertEquals(1, localTts.spokenTexts.size)
    assertEquals(SpeechSourceTier.DEBOUNCED, coordinator.logs.value.first().tier)

    fakeTimeMs += 400L
    coordinator.speak("Nút quay lại")
    assertEquals(2, localTts.spokenTexts.size)

    coordinator.shutdown()
  }

  @Test
  fun `onUtteranceFinished fires on natural completion and not after stop`() {
    var pendingOnComplete: (() -> Unit)? = null
    val controllablePlayer = object : Mp3AudioPlayer {
      override fun play(file: File, onComplete: () -> Unit, onError: () -> Unit): Boolean {
        pendingOnComplete = onComplete
        return true
      }

      override fun stop() = Unit
      override fun release() = Unit
    }
    val localTts = FakeLocalTts()
    val coordinator = SpeechCoordinator(
      cacheDir = tempCacheDir,
      apiKeyStore = keyStore,
      mp3Player = controllablePlayer,
      localTts = localTts,
      ioDispatcher = Dispatchers.Unconfined,
      clockMs = { fakeTimeMs },
    )

    val phrase1 = "Dòng một"
    File(tempCacheDir, Md5Hasher.cacheFileName(phrase1)).writeBytes(byteArrayOf(0x49, 0x44, 0x33))
    var finishedCount = 0
    coordinator.speak(phrase1, onUtteranceFinished = { finishedCount++ })
    pendingOnComplete?.invoke()
    assertEquals(1, finishedCount)

    val phrase2 = "Dòng hai"
    File(tempCacheDir, Md5Hasher.cacheFileName(phrase2)).writeBytes(byteArrayOf(0x49, 0x44, 0x33))
    var interruptedFinished = false
    coordinator.speak(phrase2, onUtteranceFinished = { interruptedFinished = true })
    coordinator.stop()
    pendingOnComplete?.invoke()
    assertFalse(interruptedFinished)

    coordinator.shutdown()
  }

  @Test
  fun `startReadingFromLine continuously reads from tapped line to end of article`() {
    val mp3Player = FakeMp3Player()
    val localTts = FakeLocalTts()
    val coordinator = SpeechCoordinator(
      cacheDir = tempCacheDir,
      apiKeyStore = keyStore,
      mp3Player = mp3Player,
      localTts = localTts,
      ioDispatcher = Dispatchers.Unconfined,
      clockMs = { fakeTimeMs },
    )

    val articleLines = listOf(
      "Đoạn mở đầu bài báo.",
      "Đoạn hai người dùng vừa chạm.",
      "Đoạn ba tiếp theo.",
      "Đoạn cuối cùng của bài.",
    )

    TalkBackEngine.startReadingFromLine(
      coordinator = coordinator,
      sourceApp = "Chrome",
      lines = articleLines,
      startIndex = 1,
      continuous = true,
      eventTypePrefix = "TOUCH_LINE",
    )

    assertEquals(
      listOf(
        "Đoạn hai người dùng vừa chạm.",
        "Đoạn ba tiếp theo.",
        "Đoạn cuối cùng của bài.",
      ),
      localTts.spokenTexts,
    )
    assertEquals(3, TalkBackEngine.readingSession.value.currentLineIndex)
    assertFalse(TalkBackEngine.readingSession.value.isAutoAdvancing)

    TalkBackEngine.clearReadingSession()
    coordinator.shutdown()
  }

  @Test
  fun `stopContinuousReading halts auto-advancing mid-article`() {
    val mp3Player = FakeMp3Player()
    val pendingCallbacks = mutableListOf<() -> Unit>()
    val spoken = mutableListOf<String>()
    val controllableTts = object : LocalTtsEngine {
      override fun speak(
        text: String,
        language: AppLanguage,
        rate: Float,
        pitch: Float,
        onDone: () -> Unit,
      ) {
        spoken.add(text)
        pendingCallbacks.add(onDone)
      }

      override fun stop() = Unit
      override fun shutdown() = Unit
    }
    val coordinator = SpeechCoordinator(
      cacheDir = tempCacheDir,
      apiKeyStore = keyStore,
      mp3Player = mp3Player,
      localTts = controllableTts,
      ioDispatcher = Dispatchers.Unconfined,
      clockMs = { fakeTimeMs },
    )

    val articleLines = listOf("Dòng 1", "Dòng 2", "Dòng 3")
    TalkBackEngine.startReadingFromLine(
      coordinator = coordinator,
      sourceApp = "VnExpress",
      lines = articleLines,
      startIndex = 0,
      continuous = true,
    )

    assertEquals(listOf("Dòng 1"), spoken)
    assertTrue(TalkBackEngine.readingSession.value.isAutoAdvancing)

    // Complete line 1 naturally -> advances to line 2
    pendingCallbacks.removeAt(0).invoke()
    assertEquals(listOf("Dòng 1", "Dòng 2"), spoken)
    assertEquals(1, TalkBackEngine.readingSession.value.currentLineIndex)

    // Stop mid-article -> even if pending callback fires, line 3 must NOT start
    TalkBackEngine.stopContinuousReading()
    coordinator.stop()
    pendingCallbacks.removeAt(0).invoke()

    assertEquals(listOf("Dòng 1", "Dòng 2"), spoken)
    assertFalse(TalkBackEngine.readingSession.value.isAutoAdvancing)

    TalkBackEngine.clearReadingSession()
    coordinator.shutdown()
  }

  @Test
  fun `long-press single chunk reading speaks only the pressed chunk`() {
    val mp3Player = FakeMp3Player()
    val localTts = FakeLocalTts()
    val coordinator = SpeechCoordinator(
      cacheDir = tempCacheDir,
      apiKeyStore = keyStore,
      mp3Player = mp3Player,
      localTts = localTts,
      ioDispatcher = Dispatchers.Unconfined,
      clockMs = { fakeTimeMs },
    )

    val chunks = listOf("Đoạn A", "Đoạn B đang ấn giữ", "Đoạn C")
    TalkBackEngine.startReadingFromLine(
      coordinator = coordinator,
      sourceApp = "Chrome",
      lines = chunks,
      startIndex = 1,
      continuous = false,
      eventTypePrefix = "LONG_PRESS_CHUNK",
    )

    assertEquals(listOf("Đoạn B đang ấn giữ"), localTts.spokenTexts)
    assertEquals(1, TalkBackEngine.readingSession.value.currentLineIndex)
    assertFalse(TalkBackEngine.readingSession.value.isAutoAdvancing)

    TalkBackEngine.clearReadingSession()
    coordinator.shutdown()
  }

  @Test
  fun `free gemini vietnamese ai tts works without api key and caches wav for replay`() {
    val mp3Player = FakeMp3Player()
    val localTts = FakeLocalTts()
    val synthCalls = mutableListOf<Triple<String, AppLanguage, String>>()
    val fakeGemini = object : AiTtsSynthesizer {
      override suspend fun synthesizeToFile(
        text: String,
        language: AppLanguage,
        voiceId: String,
        highQuality: Boolean,
        targetFile: File,
      ): CloudTtsResult {
        synthCalls.add(Triple(text, language, voiceId))
        val wav = WavAudioNormalizer.wrapPcm16MonoAsWav(byteArrayOf(1, 2, 3, 4))
        targetFile.writeBytes(wav)
        return CloudTtsResult.Success(targetFile)
      }

      override fun cancelActiveCall() = Unit
    }

    val coordinator = SpeechCoordinator(
      cacheDir = tempCacheDir,
      apiKeyStore = keyStore,
      mp3Player = mp3Player,
      localTts = localTts,
      ioDispatcher = Dispatchers.Unconfined,
      clockMs = { fakeTimeMs },
      geminiTtsClient = fakeGemini,
    )

    val phrase = "Xin chào giọng AI tiếng Việt miễn phí"
    coordinator.speak(phrase)

    assertEquals(1, synthCalls.size)
    assertEquals(AppLanguage.VI, synthCalls.first().second)
    assertEquals("Kore", synthCalls.first().third)
    assertEquals(1, mp3Player.playedFiles.size)
    assertTrue(mp3Player.playedFiles.first().name.endsWith(".wav"))
    assertTrue(localTts.spokenTexts.isEmpty())
    assertEquals(SpeechSourceTier.GEMINI_AI, coordinator.logs.value.first().tier)

    // Replay after debounce window hits WAV cache without re-synthesizing
    fakeTimeMs += 1_000L
    coordinator.speak(phrase)

    assertEquals(1, synthCalls.size)
    assertEquals(2, mp3Player.playedFiles.size)
    assertEquals(SpeechSourceTier.CACHE, coordinator.logs.value.first().tier)
    assertEquals(1, coordinator.cacheStats.value.fileCount)

    val deleted = coordinator.clearCache()
    assertEquals(1, deleted)
    assertEquals(0, coordinator.cacheStats.value.fileCount)

    coordinator.shutdown()
  }

  @Test
  fun `openrouter is skipped when language is vietnamese even if api key is saved`() {
    keyStore.apiKey = "sk-or-v1-test-key"
    keyStore.config = CoordinatorConfig(language = AppLanguage.VI, freeAiTtsEnabled = true)
    val mp3Player = FakeMp3Player()
    val localTts = FakeLocalTts()
    val failingGemini = object : AiTtsSynthesizer {
      override suspend fun synthesizeToFile(
        text: String,
        language: AppLanguage,
        voiceId: String,
        highQuality: Boolean,
        targetFile: File,
      ): CloudTtsResult = CloudTtsResult.Failure("Offline")

      override fun cancelActiveCall() = Unit
    }

    val coordinator = SpeechCoordinator(
      cacheDir = tempCacheDir,
      apiKeyStore = keyStore,
      openRouterClient = OpenRouterTtsClient(),
      mp3Player = mp3Player,
      localTts = localTts,
      ioDispatcher = Dispatchers.Unconfined,
      clockMs = { fakeTimeMs },
      geminiTtsClient = failingGemini,
    )

    coordinator.speak("Đọc báo tiếng Việt")

    // Did not call OpenRouter (no network error); fell back cleanly to Local TTS
    assertEquals(listOf("Đọc báo tiếng Việt"), localTts.spokenTexts)
    assertEquals(SpeechSourceTier.LOCAL_TTS, coordinator.logs.value.first().tier)
    assertEquals("Offline", coordinator.logs.value.first().detail)

    coordinator.shutdown()
  }

  @Test
  fun `continuous article reading prefetches next chunk into wav cache`() {
    val pendingCallbacks = mutableListOf<() -> Unit>()
    val playedTiers = mutableListOf<SpeechSourceTier?>()
    val synthTexts = mutableListOf<String>()
    val fakeGemini = object : AiTtsSynthesizer {
      override suspend fun synthesizeToFile(
        text: String,
        language: AppLanguage,
        voiceId: String,
        highQuality: Boolean,
        targetFile: File,
      ): CloudTtsResult {
        synthTexts.add(text)
        targetFile.writeBytes(WavAudioNormalizer.wrapPcm16MonoAsWav(byteArrayOf(5, 6, 7, 8)))
        return CloudTtsResult.Success(targetFile)
      }

      override fun cancelActiveCall() = Unit
    }
    val controllablePlayer = object : Mp3AudioPlayer {
      override fun play(file: File, onComplete: () -> Unit, onError: () -> Unit): Boolean {
        pendingCallbacks.add(onComplete)
        return true
      }

      override fun stop() = Unit
      override fun release() = Unit
    }

    val coordinator = SpeechCoordinator(
      cacheDir = tempCacheDir,
      apiKeyStore = keyStore,
      mp3Player = controllablePlayer,
      localTts = FakeLocalTts(),
      ioDispatcher = Dispatchers.Unconfined,
      clockMs = { fakeTimeMs },
      geminiTtsClient = fakeGemini,
    )

    val chunks = listOf("Đoạn đầu tiên.", "Đoạn thứ hai đã tải sẵn.")
    TalkBackEngine.startReadingFromLine(
      coordinator = coordinator,
      sourceApp = "VnExpress",
      lines = chunks,
      startIndex = 0,
      continuous = true,
    )
    playedTiers.add(coordinator.logs.value.first().tier)

    // Prefetch already synthesized chunk 2 while chunk 1 was playing
    assertEquals(listOf("Đoạn đầu tiên.", "Đoạn thứ hai đã tải sẵn."), synthTexts)

    pendingCallbacks.removeAt(0).invoke()
    playedTiers.add(coordinator.logs.value.first().tier)

    assertEquals(listOf(SpeechSourceTier.GEMINI_AI, SpeechSourceTier.CACHE), playedTiers)

    TalkBackEngine.clearReadingSession()
    coordinator.shutdown()
  }

  @Test
  fun `model quota tracker automatically skips rate-limited model until cooldown expires`() {
    var nowMs = 1_000L
    val tracker = ModelQuotaTracker(cooldownDurationMs = 30_000L, clockMs = { nowMs })
    val candidates = listOf(GeminiTtsClient.MODEL_LITE, GeminiTtsClient.MODEL_STUDIO)

    assertEquals(listOf(GeminiTtsClient.MODEL_LITE, GeminiTtsClient.MODEL_STUDIO), tracker.orderedCandidates(candidates))

    tracker.markRateLimited(GeminiTtsClient.MODEL_LITE)
    assertTrue(tracker.isInCooldown(GeminiTtsClient.MODEL_LITE))
    assertEquals(listOf(GeminiTtsClient.MODEL_STUDIO, GeminiTtsClient.MODEL_LITE), tracker.orderedCandidates(candidates))

    nowMs += 30_000L
    assertFalse(tracker.isInCooldown(GeminiTtsClient.MODEL_LITE))
    assertEquals(listOf(GeminiTtsClient.MODEL_LITE, GeminiTtsClient.MODEL_STUDIO), tracker.orderedCandidates(candidates))
  }

  @Test
  fun `rate limited ai tts automatically switches to local tts during cooldown and recovers afterwards`() {
    var geminiCallCount = 0
    var shouldRateLimit = true
    val controllableGemini = object : AiTtsSynthesizer {
      override suspend fun synthesizeToFile(
        text: String,
        language: AppLanguage,
        voiceId: String,
        highQuality: Boolean,
        targetFile: File,
      ): CloudTtsResult {
        geminiCallCount++
        return if (shouldRateLimit) {
          CloudTtsResult.Failure("Quota exceeded", httpCode = 429, isRateLimited = true)
        } else {
          targetFile.writeBytes(WavAudioNormalizer.wrapPcm16MonoAsWav(byteArrayOf(7, 8, 9, 10)))
          CloudTtsResult.Success(targetFile, modelUsed = GeminiTtsClient.MODEL_STUDIO)
        }
      }

      override fun cancelActiveCall() = Unit
    }

    val localTts = FakeLocalTts()
    val coordinator = SpeechCoordinator(
      cacheDir = tempCacheDir,
      apiKeyStore = keyStore,
      mp3Player = FakeMp3Player(),
      localTts = localTts,
      ioDispatcher = Dispatchers.Unconfined,
      clockMs = { fakeTimeMs },
      geminiTtsClient = controllableGemini,
    )

    // 1st call hits 429 -> enters cooldown & falls back to Local TTS
    coordinator.speak("Câu một bị giới hạn")
    assertEquals(1, geminiCallCount)
    assertEquals(SpeechSourceTier.LOCAL_TTS, coordinator.logs.value.first().tier)

    // 2nd call during cooldown skips Gemini completely and switches straight to Local TTS
    fakeTimeMs += 5_000L
    coordinator.speak("Câu hai trong thời gian chờ")
    assertEquals(1, geminiCallCount)
    assertEquals(SpeechSourceTier.LOCAL_TTS, coordinator.logs.value.first().tier)
    assertEquals("AI cooldown -> auto-switched", coordinator.logs.value.first().detail)

    // 3rd call after cooldown expires recovers back to Gemini AI TTS automatically
    shouldRateLimit = false
    fakeTimeMs += SpeechCoordinator.ENGINE_RATE_LIMIT_COOLDOWN_MS
    coordinator.speak("Câu ba tự phục hồi AI")
    assertEquals(2, geminiCallCount)
    assertEquals(SpeechSourceTier.GEMINI_AI, coordinator.logs.value.first().tier)

    coordinator.shutdown()
  }
}
