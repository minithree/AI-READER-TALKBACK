package com.example.ui

import android.accessibilityservice.AccessibilityServiceInfo
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.util.Log
import android.view.accessibility.AccessibilityManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.accessibility.ArticleLineSplitter
import com.example.accessibility.NodeDescriptionBuilder
import com.example.accessibility.NodeSnapshot
import com.example.accessibility.TalkBackAiAccessibilityService
import com.example.adblock.AdGuardDnsVpnService
import com.example.model.AdBlockStats
import com.example.model.AdGuardDnsMode
import com.example.model.AiTtsVoice
import com.example.model.ApiKeySource
import com.example.model.AppLanguage
import com.example.model.AssistMode
import com.example.model.CacheStats
import com.example.model.CoordinatorConfig
import com.example.model.ImageAnalysisUiState
import com.example.model.NodeSemantics
import com.example.model.ReadingLineSession
import com.example.model.SpeechLogEntry
import com.example.model.SpeechPlaybackState
import com.example.speech.TalkBackEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
  val isServiceEnabled: Boolean = false,
  val isServiceBound: Boolean = false,
  val config: CoordinatorConfig = CoordinatorConfig(),
  val playbackState: SpeechPlaybackState = SpeechPlaybackState(),
  val logs: List<SpeechLogEntry> = emptyList(),
  val cacheStats: CacheStats = CacheStats(),
  val apiKeySource: ApiKeySource = ApiKeySource.NONE,
  val maskedApiKey: String = "",
  val lastSemantics: NodeSemantics? = null,
  val readingSession: ReadingLineSession = ReadingLineSession(),
  val imageAnalysisState: ImageAnalysisUiState = ImageAnalysisUiState.Idle,
  val adBlockStats: AdBlockStats = AdBlockStats(),
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

  private val appContext = application.applicationContext
  private val keyStore = TalkBackEngine.getApiKeyStore(appContext)
  private val coordinator = TalkBackEngine.getCoordinator(appContext)
  private val imageAnalyzer = TalkBackEngine.getImageAnalyzer()

  private val _isServiceEnabledInSettings = MutableStateFlow(checkAccessibilityServiceEnabled())
  private val _apiKeyState = MutableStateFlow(readApiKeyMeta())
  private val _lastSandboxSemantics = MutableStateFlow<NodeSemantics?>(null)
  private var imageJob: Job? = null
  private var dnsProbeJob: Job? = null

  private val _snackbarMessages = MutableSharedFlow<String>(extraBufferCapacity = 4)
  val snackbarMessages: SharedFlow<String> = _snackbarMessages.asSharedFlow()

  val uiState: StateFlow<MainUiState> = combine(
    _isServiceEnabledInSettings,
    TalkBackEngine.serviceConnected,
    coordinator.config,
    coordinator.playbackState,
    coordinator.logs,
    coordinator.cacheStats,
    _apiKeyState,
    _lastSandboxSemantics,
    TalkBackEngine.readingSession,
    TalkBackEngine.imageAnalysisState,
    TalkBackEngine.adBlockStats,
  ) { values ->
    val settingsEnabled = values[0] as Boolean
    val bound = values[1] as Boolean
    val config = values[2] as CoordinatorConfig
    val playback = values[3] as SpeechPlaybackState
    @Suppress("UNCHECKED_CAST")
    val logs = values[4] as List<SpeechLogEntry>
    val cache = values[5] as CacheStats
    @Suppress("UNCHECKED_CAST")
    val keyMeta = values[6] as Pair<ApiKeySource, String>
    val sandboxSemantics = values[7] as NodeSemantics?
    val readingSession = values[8] as ReadingLineSession
    val imageAnalysis = values[9] as ImageAnalysisUiState
    val adBlockStats = values[10] as AdBlockStats

    MainUiState(
      isServiceEnabled = settingsEnabled || bound,
      isServiceBound = bound,
      config = config,
      playbackState = playback,
      logs = logs,
      cacheStats = cache,
      apiKeySource = keyMeta.first,
      maskedApiKey = keyMeta.second,
      lastSemantics = playback.lastSemantics ?: sandboxSemantics,
      readingSession = readingSession,
      imageAnalysisState = imageAnalysis,
      adBlockStats = adBlockStats,
    )
  }.stateIn(
    scope = viewModelScope,
    started = SharingStarted.WhileSubscribed(5_000),
    initialValue = MainUiState(
      isServiceEnabled = _isServiceEnabledInSettings.value,
      config = coordinator.config.value,
      cacheStats = coordinator.cacheStats.value,
      apiKeySource = _apiKeyState.value.first,
      maskedApiKey = _apiKeyState.value.second,
      readingSession = TalkBackEngine.readingSession.value,
      imageAnalysisState = TalkBackEngine.imageAnalysisState.value,
      adBlockStats = TalkBackEngine.adBlockStats.value,
    ),
  )

  init {
    val cfg = coordinator.config.value
    if (cfg.adGuardDnsEnabled && VpnService.prepare(appContext) == null) {
      AdGuardDnsVpnService.start(appContext, cfg.adGuardDnsMode)
    }
  }

  fun refreshServiceStatus() {
    _isServiceEnabledInSettings.value = checkAccessibilityServiceEnabled()
    coordinator.refreshCacheStats()
    _apiKeyState.value = readApiKeyMeta()
  }

  fun testNodeSnapshot(snapshot: NodeSnapshot, eventType: String = "SANDBOX") {
    val lang = coordinator.config.value.language
    val semantics = NodeDescriptionBuilder.buildFromSnapshot(snapshot, lang) ?: return
    _lastSandboxSemantics.value = semantics
    coordinator.speak(
      text = semantics.composedPhrase,
      sourceApp = "TalkBack Sandbox",
      eventType = eventType,
      semantics = semantics,
    )
  }

  fun tapArticleLine(lines: List<String>, index: Int, sourceApp: String = "Bài báo / Web") {
    if (lines.isEmpty() || index !in lines.indices) return
    TalkBackEngine.startReadingFromLine(
      coordinator = coordinator,
      sourceApp = sourceApp,
      lines = lines,
      startIndex = index,
      continuous = coordinator.config.value.continuousArticleReading,
      eventTypePrefix = "TOUCH_LINE",
    )
  }

  fun longPressArticleChunk(lines: List<String>, index: Int, sourceApp: String = "Bài báo / Web") {
    if (lines.isEmpty() || index !in lines.indices) return
    TalkBackEngine.startReadingFromLine(
      coordinator = coordinator,
      sourceApp = sourceApp,
      lines = lines,
      startIndex = index,
      continuous = false,
      eventTypePrefix = "LONG_PRESS_CHUNK",
    )
  }

  fun stepReadingLine(delta: Int) {
    TalkBackEngine.stepReadingLine(coordinator = coordinator, delta = delta)
  }

  fun analyzePickedImageUri(uri: Uri) {
    imageJob?.cancel()
    imageJob = viewModelScope.launch {
      TalkBackEngine.updateImageAnalysisState(ImageAnalysisUiState.Loading)
      try {
        val bitmap = withContext(Dispatchers.IO) { decodeBitmapFromUri(uri) }
        if (bitmap == null) {
          TalkBackEngine.updateImageAnalysisState(
            ImageAnalysisUiState.Error("Unable to decode selected image."),
          )
          return@launch
        }
        runVisionAndSpeak(bitmap = bitmap, sourceApp = "Photo Picker")
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e(TAG, "Failed to analyze picked image", e)
        TalkBackEngine.updateImageAnalysisState(
          ImageAnalysisUiState.Error(e.localizedMessage ?: "Image analysis failed."),
        )
      }
    }
  }

  fun analyzeDrawableImage(drawableResId: Int) {
    imageJob?.cancel()
    imageJob = viewModelScope.launch {
      TalkBackEngine.updateImageAnalysisState(ImageAnalysisUiState.Loading)
      try {
        val bitmap = withContext(Dispatchers.IO) {
          BitmapFactory.decodeResource(appContext.resources, drawableResId)
        }
        if (bitmap == null) {
          TalkBackEngine.updateImageAnalysisState(
            ImageAnalysisUiState.Error("Unable to load sample image."),
          )
          return@launch
        }
        runVisionAndSpeak(bitmap = bitmap, sourceApp = "TalkBack Sandbox")
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e(TAG, "Failed to analyze sample image", e)
        TalkBackEngine.updateImageAnalysisState(
          ImageAnalysisUiState.Error(e.localizedMessage ?: "Image analysis failed."),
        )
      }
    }
  }

  private suspend fun runVisionAndSpeak(bitmap: Bitmap, sourceApp: String) {
    val language = coordinator.config.value.language
    try {
      val description = withContext(Dispatchers.IO) {
        imageAnalyzer.describeImage(
          bitmap = bitmap,
          language = language,
          onStreamChunk = { partial ->
            TalkBackEngine.updateImageAnalysisState(ImageAnalysisUiState.Streaming(partial))
          },
        )
      }
      if (description.isNotBlank()) {
        TalkBackEngine.updateImageAnalysisState(ImageAnalysisUiState.Success(description))
        val prefix = if (language == AppLanguage.VI) "Mô tả ảnh: " else "Image: "
        coordinator.speak(
          text = "$prefix$description",
          sourceApp = sourceApp,
          eventType = "AI_IMAGE_READ",
        )
      } else {
        TalkBackEngine.updateImageAnalysisState(
          ImageAnalysisUiState.Error("Model returned an empty image description."),
        )
      }
    } finally {
      bitmap.recycle()
    }
  }

  private fun decodeBitmapFromUri(uri: Uri): Bitmap? {
    return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val source = ImageDecoder.createSource(appContext.contentResolver, uri)
      ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
        val maxSide = maxOf(info.size.width, info.size.height)
        if (maxSide > 1024) {
          val scale = 1024f / maxSide.toFloat()
          decoder.setTargetSize(
            (info.size.width * scale).toInt().coerceAtLeast(1),
            (info.size.height * scale).toInt().coerceAtLeast(1),
          )
        }
      }
    } else {
      appContext.contentResolver.openInputStream(uri)?.use { stream ->
        BitmapFactory.decodeStream(stream)
      }
    }
  }

  fun speakCustomPhrase(phrase: String) {
    val trimmed = phrase.trim()
    if (trimmed.isEmpty()) return
    val config = coordinator.config.value
    if (config.splitLineReadingEnabled && trimmed.length >= 75) {
      val chunks = ArticleLineSplitter.splitIntoSmallParagraphChunks(trimmed)
      if (chunks.size > 1) {
        tapArticleLine(chunks, 0, sourceApp = "Custom Article")
        return
      }
    }
    coordinator.speak(
      text = trimmed,
      sourceApp = "TalkBack Sandbox",
      eventType = "CUSTOM_INPUT",
    )
  }

  fun triggerDebounceTest(phrase: String) {
    val target = phrase.trim().ifEmpty {
      if (coordinator.config.value.language == AppLanguage.VI) {
        "Kiểm tra chống lặp 500 mili giây"
      } else {
        "Testing 500 millisecond debounce"
      }
    }
    viewModelScope.launch {
      coordinator.speak(target, sourceApp = "TalkBack Sandbox", eventType = "DEBOUNCE_TEST_1")
      delay(80L)
      coordinator.speak(target, sourceApp = "TalkBack Sandbox", eventType = "DEBOUNCE_TEST_2")
    }
  }

  fun stopSpeech() {
    imageJob?.cancel()
    TalkBackEngine.stopContinuousReading()
    coordinator.stop()
  }

  fun clearLogs() {
    coordinator.clearLogs()
  }

  fun clearCache() {
    val deleted = coordinator.clearCache()
    val lang = coordinator.config.value.language
    val msg = if (lang == AppLanguage.VI) {
      "Đã xóa $deleted tệp âm thanh (WAV/MP3) trong cacheDir"
    } else {
      "Deleted $deleted cached audio (WAV/MP3) files"
    }
    _snackbarMessages.tryEmit(msg)
  }

  fun saveApiKey(rawKey: String) {
    keyStore.saveUserApiKey(rawKey)
    _apiKeyState.value = readApiKeyMeta()
    val lang = coordinator.config.value.language
    val msg = if (lang == AppLanguage.VI) {
      "Đã lưu OpenRouter API Key (EncryptedSharedPreferences)"
    } else {
      "Saved OpenRouter API Key securely"
    }
    _snackbarMessages.tryEmit(msg)
  }

  fun clearApiKey() {
    keyStore.clearUserApiKey()
    _apiKeyState.value = readApiKeyMeta()
    val lang = coordinator.config.value.language
    val msg = if (lang == AppLanguage.VI) {
      "Đã xóa API Key do người dùng lưu"
    } else {
      "Cleared stored user API Key"
    }
    _snackbarMessages.tryEmit(msg)
  }

  fun setLanguage(language: AppLanguage) {
    coordinator.updateConfig { it.copy(language = language) }
  }

  fun setFreeAiTtsEnabled(enabled: Boolean) {
    coordinator.updateConfig { it.copy(freeAiTtsEnabled = enabled) }
  }

  fun setAiTtsVoice(voice: AiTtsVoice) {
    coordinator.updateConfig { it.copy(aiTtsVoice = voice) }
  }

  fun setAiTtsHighQuality(highQuality: Boolean) {
    coordinator.updateConfig { it.copy(aiTtsHighQuality = highQuality) }
  }

  fun testVietnameseAiVoice() {
    val cfg = coordinator.config.value
    val sample = if (cfg.language == AppLanguage.VI) {
      "Xin chào, tôi là giọng đọc AI tiếng Việt miễn phí ${cfg.aiTtsVoice.voiceName} của TalkBack AI."
    } else {
      "Hello, this is ${cfg.aiTtsVoice.voiceName}, the free Gemini AI accessibility voice."
    }
    coordinator.speak(
      text = sample,
      sourceApp = "TalkBack AI",
      eventType = "VOICE_PREVIEW",
      bypassDebounce = true,
    )
  }

  fun setPreferCloudTts(enabled: Boolean) {
    coordinator.updateConfig { it.copy(preferCloudTts = enabled) }
  }

  fun setSplitLineReadingEnabled(enabled: Boolean) {
    coordinator.updateConfig { it.copy(splitLineReadingEnabled = enabled) }
  }

  fun setContinuousArticleReading(enabled: Boolean) {
    coordinator.updateConfig { it.copy(continuousArticleReading = enabled) }
  }

  fun setRedHighlightOverlayEnabled(enabled: Boolean) {
    coordinator.updateConfig { it.copy(redHighlightOverlayEnabled = enabled) }
  }

  fun setAiImageReadingEnabled(enabled: Boolean) {
    coordinator.updateConfig { it.copy(aiImageReadingEnabled = enabled) }
  }

  fun setDebounceMs(debounceMs: Long) {
    coordinator.updateConfig { it.copy(debounceMs = debounceMs) }
  }

  fun setLocalSpeechRate(rate: Float) {
    coordinator.updateConfig { it.copy(localSpeechRate = rate) }
  }

  fun setLocalPitch(pitch: Float) {
    coordinator.updateConfig { it.copy(localPitch = pitch) }
  }

  fun setDarkTheme(darkTheme: Boolean) {
    coordinator.updateConfig { it.copy(darkTheme = darkTheme) }
  }

  fun setAssistMode(mode: AssistMode) {
    coordinator.updateConfig { cfg ->
      cfg.copy(
        assistMode = mode,
        touchExplorationEnabled = if (mode == AssistMode.READ_ONLY) false else cfg.touchExplorationEnabled,
        floatingSidebarEnabled = if (mode == AssistMode.DEEP_ASSIST) true else cfg.floatingSidebarEnabled,
      )
    }
  }

  fun setFloatingSidebarEnabled(enabled: Boolean) {
    coordinator.updateConfig { it.copy(floatingSidebarEnabled = enabled) }
  }

  fun setTouchExplorationEnabled(enabled: Boolean) {
    coordinator.updateConfig { cfg ->
      cfg.copy(
        assistMode = if (enabled) AssistMode.DEEP_ASSIST else cfg.assistMode,
        touchExplorationEnabled = enabled,
      )
    }
  }

  fun setSidebarOnRightEdge(rightEdge: Boolean) {
    coordinator.updateConfig { it.copy(sidebarOnRightEdge = rightEdge) }
  }

  fun prepareAdGuardVpnIntent(): Intent? {
    return runCatching { VpnService.prepare(appContext) }.getOrNull()
  }

  fun enableAdGuardDnsAfterPermission() {
    val mode = coordinator.config.value.adGuardDnsMode
    coordinator.updateConfig { it.copy(adGuardDnsEnabled = true) }
    AdGuardDnsVpnService.start(appContext, mode)
    val isVi = coordinator.config.value.language == AppLanguage.VI
    _snackbarMessages.tryEmit(
      if (isVi) {
        "Đã bật chặn quảng cáo qua AdGuard DNS (${mode.privateDnsHost})"
      } else {
        "AdGuard DNS ad blocker enabled (${mode.privateDnsHost})"
      },
    )
  }

  fun disableAdGuardDns() {
    coordinator.updateConfig { it.copy(adGuardDnsEnabled = false) }
    AdGuardDnsVpnService.stop(appContext)
    val isVi = coordinator.config.value.language == AppLanguage.VI
    _snackbarMessages.tryEmit(
      if (isVi) {
        "Đã tắt bộ lọc AdGuard DNS"
      } else {
        "AdGuard DNS ad blocker disabled"
      },
    )
  }

  fun setAdGuardDnsMode(mode: AdGuardDnsMode) {
    coordinator.updateConfig { it.copy(adGuardDnsMode = mode) }
    if (coordinator.config.value.adGuardDnsEnabled && prepareAdGuardVpnIntent() == null) {
      AdGuardDnsVpnService.start(appContext, mode)
    }
  }

  fun runAdGuardDnsProbe() {
    dnsProbeJob?.cancel()
    dnsProbeJob = viewModelScope.launch {
      val mode = coordinator.config.value.adGuardDnsMode
      val isVi = coordinator.config.value.language == AppLanguage.VI
      val resolver = TalkBackEngine.getDnsResolver()

      val (adResult, newsResult) = withContext(Dispatchers.IO) {
        val ad = resolver.probeDomain("doubleclick.net", mode)
        val news = resolver.probeDomain("vnexpress.net", mode)
        ad to news
      }

      TalkBackEngine.recordDnsQuery(
        domain = "doubleclick.net",
        blocked = adResult.isBlockedByAdGuard,
        resolverUsed = adResult.resolverUsed,
        latencyMs = adResult.latencyMs,
      )
      TalkBackEngine.recordDnsQuery(
        domain = "vnexpress.net",
        blocked = newsResult.isBlockedByAdGuard,
        resolverUsed = newsResult.resolverUsed,
        latencyMs = newsResult.latencyMs,
      )

      val summary = if (isVi) {
        "doubleclick.net: ${if (adResult.isBlockedByAdGuard) "ĐÃ CHẶN (0.0.0.0)" else "Không chặn"} (${adResult.latencyMs}ms) • " +
          "vnexpress.net: ${if (!newsResult.isBlockedByAdGuard && newsResult.responsePayload != null) "CHO PHÉP" else "Lỗi"} (${newsResult.latencyMs}ms) • ${adResult.resolverUsed}"
      } else {
        "doubleclick.net: ${if (adResult.isBlockedByAdGuard) "BLOCKED (0.0.0.0)" else "Allowed"} (${adResult.latencyMs}ms) • " +
          "vnexpress.net: ${if (!newsResult.isBlockedByAdGuard && newsResult.responsePayload != null) "ALLOWED" else "Error"} (${newsResult.latencyMs}ms) • ${adResult.resolverUsed}"
      }
      TalkBackEngine.setAdGuardProbeSummary(summary)
    }
  }

  fun clearAdBlockStats() {
    TalkBackEngine.clearAdBlockStats()
  }

  private fun readApiKeyMeta(): Pair<ApiKeySource, String> {
    val (key, source) = keyStore.resolveEffectiveApiKey()
    val masked = when {
      key.isNullOrBlank() -> ""
      key.length <= 10 -> "••••••"
      else -> "${key.take(6)}••••${key.takeLast(4)}"
    }
    return source to masked
  }

  private fun checkAccessibilityServiceEnabled(): Boolean {
    val am = appContext.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
      ?: return false
    val expectedComponent = ComponentName(appContext, TalkBackAiAccessibilityService::class.java)
    val enabledServices = am.getEnabledAccessibilityServiceList(
      AccessibilityServiceInfo.FEEDBACK_ALL_MASK,
    )
    return enabledServices.any { info ->
      val resolveInfo = info.resolveInfo?.serviceInfo ?: return@any false
      ComponentName(resolveInfo.packageName, resolveInfo.name) == expectedComponent
    }
  }

  companion object {
    private const val TAG = "MainViewModel"
  }
}
