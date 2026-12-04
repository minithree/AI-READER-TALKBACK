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
}
