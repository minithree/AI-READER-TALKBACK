package com.example.speech

import android.content.Context
import com.example.adblock.AdGuardDnsResolver
import com.example.ai.ImageDescriptionAnalyzer
import com.example.model.AdBlockStats
import com.example.model.DnsQueryLogEntry
import com.example.model.ImageAnalysisUiState
import com.example.model.NodeSemantics
import com.example.model.ReadingChunk
import com.example.model.ReadingLineSession
import com.example.security.ApiKeyStore
import java.util.concurrent.atomic.AtomicLong
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

object TalkBackEngine {

  @Volatile private var keyStoreInstance: ApiKeyStore? = null
  @Volatile private var coordinatorInstance: SpeechCoordinator? = null
  @Volatile private var imageAnalyzerInstance: ImageDescriptionAnalyzer? = null
  @Volatile private var dnsResolverInstance: AdGuardDnsResolver? = null

  private val readingSessionToken = AtomicLong(0L)
  private val dnsLogIdCounter = AtomicLong(1L)

  private val _serviceConnected = MutableStateFlow(false)
  val serviceConnected: StateFlow<Boolean> = _serviceConnected.asStateFlow()

  private val _readingSession = MutableStateFlow(ReadingLineSession())
  val readingSession: StateFlow<ReadingLineSession> = _readingSession.asStateFlow()

  private val _imageAnalysisState = MutableStateFlow<ImageAnalysisUiState>(ImageAnalysisUiState.Idle)
  val imageAnalysisState: StateFlow<ImageAnalysisUiState> = _imageAnalysisState.asStateFlow()

  private val _adBlockStats = MutableStateFlow(AdBlockStats())
  val adBlockStats: StateFlow<AdBlockStats> = _adBlockStats.asStateFlow()

  fun getApiKeyStore(context: Context): ApiKeyStore {
    return keyStoreInstance ?: synchronized(this) {
      keyStoreInstance ?: ApiKeyStore(context.applicationContext).also { keyStoreInstance = it }
    }
  }

  fun getCoordinator(context: Context): SpeechCoordinator {
    return coordinatorInstance ?: synchronized(this) {
      coordinatorInstance ?: createCoordinator(context.applicationContext).also {
        coordinatorInstance = it
      }
    }
  }

  fun getImageAnalyzer(): ImageDescriptionAnalyzer {
    return imageAnalyzerInstance ?: synchronized(this) {
      imageAnalyzerInstance ?: ImageDescriptionAnalyzer().also { imageAnalyzerInstance = it }
    }
  }

  fun getDnsResolver(): AdGuardDnsResolver {
    return dnsResolverInstance ?: synchronized(this) {
      dnsResolverInstance ?: AdGuardDnsResolver().also { dnsResolverInstance = it }
    }
  }

  private fun createCoordinator(appContext: Context): SpeechCoordinator {
    val store = getApiKeyStore(appContext)
    return SpeechCoordinator(
      cacheDir = appContext.cacheDir,
      apiKeyStore = store,
      openRouterClient = OpenRouterTtsClient(),
      mp3Player = AndroidMp3AudioPlayer(),
      localTts = AndroidLocalTtsEngine(appContext),
      geminiTtsClient = GeminiTtsClient(appContext),
    )
  }

  fun setServiceConnected(connected: Boolean) {
    _serviceConnected.value = connected
  }

  /**
   * Starts reading [lines] (or small-paragraph [chunks]) from [startIndex]. When [continuous] is
   * true, completing each chunk automatically advances to the next until the end of the article.
   */
  fun startReadingFromLine(
    coordinator: SpeechCoordinator,
    sourceApp: String,
    lines: List<String>,
    startIndex: Int,
    continuous: Boolean,
    eventTypePrefix: String = "LINE",
    semantics: NodeSemantics? = null,
    chunks: List<ReadingChunk> = lines.map { ReadingChunk(it) },
  ) {
    if (lines.isEmpty()) return
    val normalizedChunks = if (chunks.size == lines.size) chunks else lines.map { ReadingChunk(it) }
    val safeIndex = startIndex.coerceIn(0, lines.lastIndex)
    val sessionToken = readingSessionToken.incrementAndGet()

    speakSessionLine(
      coordinator = coordinator,
      sessionToken = sessionToken,
      sourceApp = sourceApp,
      lines = lines,
      chunks = normalizedChunks,
      index = safeIndex,
      continuous = continuous,
      eventTypePrefix = eventTypePrefix,
      semantics = semantics,
    )
  }

  private fun speakSessionLine(
    coordinator: SpeechCoordinator,
    sessionToken: Long,
    sourceApp: String,
    lines: List<String>,
    chunks: List<ReadingChunk>,
    index: Int,
    continuous: Boolean,
    eventTypePrefix: String,
    semantics: NodeSemantics?,
  ) {
    if (readingSessionToken.get() != sessionToken || index !in lines.indices) {
      return
    }
    val hasMore = continuous && (index + 1 < lines.size)
    _readingSession.value = ReadingLineSession(
      sourceApp = sourceApp,
      lines = lines,
      chunks = chunks,
      currentLineIndex = index,
      isAutoAdvancing = hasMore,
    )

    coordinator.speak(
      text = lines[index],
      sourceApp = sourceApp,
      eventType = "${eventTypePrefix}_${index + 1}/${lines.size}",
      semantics = semantics,
      bypassDebounce = true,
      onUtteranceFinished = {
        if (readingSessionToken.get() == sessionToken && _readingSession.value.isAutoAdvancing) {
          val nextIndex = index + 1
          if (nextIndex < lines.size) {
            speakSessionLine(
              coordinator = coordinator,
              sessionToken = sessionToken,
              sourceApp = sourceApp,
              lines = lines,
              chunks = chunks,
              index = nextIndex,
              continuous = true,
              eventTypePrefix = eventTypePrefix,
              semantics = semantics,
            )
          } else {
            _readingSession.value = _readingSession.value.copy(isAutoAdvancing = false)
          }
        }
      },
    )

    if (hasMore) {
      coordinator.prefetch(lines[index + 1])
    }
  }

  fun stepReadingLine(
    coordinator: SpeechCoordinator,
    delta: Int,
  ): Boolean {
    val current = _readingSession.value
    if (!current.hasLines) return false
    val nextIndex = current.currentLineIndex + delta
    if (nextIndex !in current.lines.indices) return false
    val continuous = coordinator.config.value.continuousArticleReading
    startReadingFromLine(
      coordinator = coordinator,
      sourceApp = current.sourceApp,
      lines = current.lines,
      startIndex = nextIndex,
      continuous = continuous,
      eventTypePrefix = "LINE",
      chunks = current.chunks,
    )
    return true
  }

  fun stopContinuousReading() {
    readingSessionToken.incrementAndGet()
    val current = _readingSession.value
    if (current.isAutoAdvancing) {
      _readingSession.value = current.copy(isAutoAdvancing = false)
    }
  }

  fun clearReadingSession() {
    readingSessionToken.incrementAndGet()
    _readingSession.value = ReadingLineSession()
  }

  fun updateImageAnalysisState(state: ImageAnalysisUiState) {
    _imageAnalysisState.value = state
  }

  fun setAdGuardVpnActive(active: Boolean) {
    _adBlockStats.update { it.copy(isVpnActive = active) }
  }

  fun recordDnsQuery(
    domain: String,
    blocked: Boolean,
    resolverUsed: String,
    latencyMs: Long,
  ) {
    val entry = DnsQueryLogEntry(
      id = dnsLogIdCounter.getAndIncrement(),
      timestampMs = System.currentTimeMillis(),
      domain = domain,
      blocked = blocked,
      resolverUsed = resolverUsed,
      latencyMs = latencyMs,
    )
    _adBlockStats.update { current ->
      val updatedEvents = if (blocked) {
        (listOf(entry) + current.recentEvents).take(30)
      } else {
        (listOf(entry) + current.recentEvents).take(30)
      }
      current.copy(
        totalQueries = current.totalQueries + 1L,
        blockedCount = if (blocked) current.blockedCount + 1L else current.blockedCount,
        recentEvents = updatedEvents,
      )
    }
  }

  fun setAdGuardProbeSummary(summary: String?) {
    _adBlockStats.update { it.copy(lastProbeSummary = summary) }
  }

  fun clearAdBlockStats() {
    _adBlockStats.update { current ->
      current.copy(
        totalQueries = 0L,
        blockedCount = 0L,
        recentEvents = emptyList(),
        lastProbeSummary = null,
      )
    }
  }

  fun shutdownOnServiceDestroy() {
    setServiceConnected(false)
    clearReadingSession()
    val oldCoordinator = synchronized(this) {
      coordinatorInstance.also { coordinatorInstance = null }
    }
    if (oldCoordinator != null) {
      CoroutineScope(Dispatchers.IO).launch {
        oldCoordinator.shutdown()
      }
    }
  }
}
