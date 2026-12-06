package com.example.model

enum class AppLanguage {
  VI,
  EN,
}

enum class AssistMode {
  READ_ONLY,
  DEEP_ASSIST,
}

enum class SpeechSourceTier {
  CACHE,
  GEMINI_AI,
  OPENROUTER,
  LOCAL_TTS,
  INTERRUPTED,
  DEBOUNCED,
}

enum class AiTtsVoice(
  val voiceName: String,
  val labelVi: String,
  val labelEn: String,
) {
  KORE("Kore", "Kore (Nữ • Trầm ấm)", "Kore (Female • Firm)"),
  AOEDE("Aoede", "Aoede (Nữ • Tự nhiên)", "Aoede (Female • Breezy)"),
  ZEPHYR("Zephyr", "Zephyr (Nữ • Sáng rõ)", "Zephyr (Female • Bright)"),
  CHARON("Charon", "Charon (Nam • Bản tin)", "Charon (Male • Informative)"),
  PUCK("Puck", "Puck (Nam • Nhanh nhẹn)", "Puck (Male • Upbeat)"),
  FENRIR("Fenrir", "Fenrir (Nam • Truyền cảm)", "Fenrir (Male • Expressive)"),
}

enum class ApiKeySource {
  ENCRYPTED_PREFS,
  BUILD_CONFIG,
  NONE,
}

enum class AdGuardDnsMode(
  val dohUrl: String,
  val primaryIp: String,
  val secondaryIp: String,
  val privateDnsHost: String,
) {
  STANDARD(
    dohUrl = "https://dns.adguard-dns.com/dns-query",
    primaryIp = "94.140.14.14",
    secondaryIp = "94.140.15.15",
    privateDnsHost = "dns.adguard-dns.com",
  ),
  FAMILY(
    dohUrl = "https://family.adguard-dns.com/dns-query",
    primaryIp = "94.140.14.15",
    secondaryIp = "94.140.15.16",
    privateDnsHost = "family.adguard-dns.com",
  ),
}

data class NodeSemantics(
  val label: String,
  val roleLabel: String?,
  val stateLabel: String?,
  val actionHint: String?,
  val composedPhrase: String,
  val isImageNode: Boolean = false,
)

data class SpeechLogEntry(
  val id: Long,
  val timestampMs: Long,
  val sourceApp: String,
  val eventType: String,
  val spokenText: String,
  val tier: SpeechSourceTier,
  val latencyMs: Long,
  val cacheKey: String?,
  val detail: String? = null,
)

data class CoordinatorConfig(
  val language: AppLanguage = AppLanguage.VI,
  val debounceMs: Long = 500L,
  val freeAiTtsEnabled: Boolean = true,
  val aiTtsVoice: AiTtsVoice = AiTtsVoice.KORE,
  val aiTtsHighQuality: Boolean = false,
  val preferCloudTts: Boolean = true,
  val localSpeechRate: Float = 1.0f,
  val localPitch: Float = 1.0f,
  val darkTheme: Boolean = true,
  val splitLineReadingEnabled: Boolean = true,
  val aiImageReadingEnabled: Boolean = true,
  val continuousArticleReading: Boolean = true,
  val redHighlightOverlayEnabled: Boolean = true,
  val adGuardDnsEnabled: Boolean = false,
  val adGuardDnsMode: AdGuardDnsMode = AdGuardDnsMode.STANDARD,
  val assistMode: AssistMode = AssistMode.DEEP_ASSIST,
  val floatingSidebarEnabled: Boolean = true,
  val touchExplorationEnabled: Boolean = false,
  val sidebarOnRightEdge: Boolean = true,
)

data class ChunkBounds(
  val left: Int,
  val top: Int,
  val right: Int,
  val bottom: Int,
) {
  val width: Int get() = (right - left).coerceAtLeast(0)
  val height: Int get() = (bottom - top).coerceAtLeast(0)
  val isEmpty: Boolean get() = width <= 0 || height <= 0
}

data class ReadingChunk(
  val text: String,
  val bounds: ChunkBounds? = null,
)

data class DnsQueryLogEntry(
  val id: Long,
  val timestampMs: Long,
  val domain: String,
  val blocked: Boolean,
  val resolverUsed: String,
  val latencyMs: Long,
)

data class AdBlockStats(
  val isVpnActive: Boolean = false,
  val totalQueries: Long = 0L,
  val blockedCount: Long = 0L,
  val recentEvents: List<DnsQueryLogEntry> = emptyList(),
  val lastProbeSummary: String? = null,
)

data class CacheStats(
  val fileCount: Int = 0,
  val totalBytes: Long = 0L,
)

data class SpeechPlaybackState(
  val isSpeaking: Boolean = false,
  val currentText: String = "",
  val activeTier: SpeechSourceTier? = null,
  val lastSemantics: NodeSemantics? = null,
)

data class ReadingLineSession(
  val sourceApp: String = "",
  val lines: List<String> = emptyList(),
  val chunks: List<ReadingChunk> = emptyList(),
  val currentLineIndex: Int = 0,
  val isAutoAdvancing: Boolean = false,
) {
  val hasLines: Boolean get() = lines.isNotEmpty()
  val currentLine: String? get() = lines.getOrNull(currentLineIndex)
  val currentChunk: ReadingChunk? get() = chunks.getOrNull(currentLineIndex)
}

sealed interface ImageAnalysisUiState {
  data object Idle : ImageAnalysisUiState
  data object Loading : ImageAnalysisUiState
  data class Streaming(val text: String) : ImageAnalysisUiState
  data class Success(val text: String) : ImageAnalysisUiState
  data class Error(val message: String) : ImageAnalysisUiState
}
