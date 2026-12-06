package com.example.security

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.example.BuildConfig
import com.example.model.AdGuardDnsMode
import com.example.model.AiTtsVoice
import com.example.model.ApiKeySource
import com.example.model.AppLanguage
import com.example.model.AssistMode
import com.example.model.CoordinatorConfig

interface KeyAndConfigStore {
  fun resolveEffectiveApiKey(): Pair<String?, ApiKeySource>
  fun loadConfig(): CoordinatorConfig
  fun saveConfig(config: CoordinatorConfig)
}

class ApiKeyStore(context: Context) : KeyAndConfigStore {

  private val appContext = context.applicationContext

  private val encryptedPrefs: SharedPreferences by lazy {
    createEncryptedPrefs()
  }

  private fun createEncryptedPrefs(): SharedPreferences {
    return try {
      val masterKey = MasterKey.Builder(appContext)
        .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
        .build()
      EncryptedSharedPreferences.create(
        appContext,
        PREFS_FILE_NAME,
        masterKey,
        EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
        EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
      )
    } catch (_: Exception) {
      // Fallback only if Keystore is unavailable (e.g., certain Robolectric JVM test runners)
      appContext.getSharedPreferences(FALLBACK_PREFS_FILE_NAME, Context.MODE_PRIVATE)
    }
  }

  fun saveUserApiKey(apiKey: String) {
    val trimmed = apiKey.trim()
    encryptedPrefs.edit().apply {
      if (trimmed.isEmpty()) {
        remove(KEY_OPENROUTER_API)
      } else {
        putString(KEY_OPENROUTER_API, trimmed)
      }
    }.apply()
  }

  fun clearUserApiKey() {
    encryptedPrefs.edit().remove(KEY_OPENROUTER_API).apply()
  }

  fun getUserApiKey(): String? {
    return encryptedPrefs.getString(KEY_OPENROUTER_API, null)?.trim()?.takeIf { it.isNotEmpty() }
  }

  override fun resolveEffectiveApiKey(): Pair<String?, ApiKeySource> {
    val stored = getUserApiKey()
    if (!stored.isNullOrBlank()) {
      return stored to ApiKeySource.ENCRYPTED_PREFS
    }
    val buildConfigKey = BuildConfig.OPENROUTER_API_KEY.trim()
    if (buildConfigKey.isNotEmpty() && buildConfigKey != PLACEHOLDER_KEY) {
      return buildConfigKey to ApiKeySource.BUILD_CONFIG
    }
    return null to ApiKeySource.NONE
  }

  override fun loadConfig(): CoordinatorConfig {
    val langName = encryptedPrefs.getString(KEY_LANGUAGE, AppLanguage.VI.name)
    val language = runCatching { AppLanguage.valueOf(langName ?: AppLanguage.VI.name) }
      .getOrDefault(AppLanguage.VI)
    val dnsModeName = encryptedPrefs.getString(KEY_ADGUARD_DNS_MODE, AdGuardDnsMode.STANDARD.name)
    val dnsMode = runCatching { AdGuardDnsMode.valueOf(dnsModeName ?: AdGuardDnsMode.STANDARD.name) }
      .getOrDefault(AdGuardDnsMode.STANDARD)
    val assistModeName = encryptedPrefs.getString(KEY_ASSIST_MODE, AssistMode.DEEP_ASSIST.name)
    val assistMode = runCatching { AssistMode.valueOf(assistModeName ?: AssistMode.DEEP_ASSIST.name) }
      .getOrDefault(AssistMode.DEEP_ASSIST)
    val aiVoiceName = encryptedPrefs.getString(KEY_AI_TTS_VOICE, AiTtsVoice.KORE.name)
    val aiVoice = runCatching { AiTtsVoice.valueOf(aiVoiceName ?: AiTtsVoice.KORE.name) }
      .getOrDefault(AiTtsVoice.KORE)
    return CoordinatorConfig(
      language = language,
      debounceMs = encryptedPrefs.getLong(KEY_DEBOUNCE_MS, 500L),
      freeAiTtsEnabled = encryptedPrefs.getBoolean(KEY_FREE_AI_TTS_ENABLED, true),
      aiTtsVoice = aiVoice,
      aiTtsHighQuality = encryptedPrefs.getBoolean(KEY_AI_TTS_HIGH_QUALITY, false),
      preferCloudTts = encryptedPrefs.getBoolean(KEY_PREFER_CLOUD, true),
      localSpeechRate = encryptedPrefs.getFloat(KEY_SPEECH_RATE, 1.0f),
      localPitch = encryptedPrefs.getFloat(KEY_SPEECH_PITCH, 1.0f),
      darkTheme = encryptedPrefs.getBoolean(KEY_DARK_THEME, true),
      splitLineReadingEnabled = encryptedPrefs.getBoolean(KEY_SPLIT_LINE_READING, true),
      aiImageReadingEnabled = encryptedPrefs.getBoolean(KEY_AI_IMAGE_READING, true),
      continuousArticleReading = encryptedPrefs.getBoolean(KEY_CONTINUOUS_ARTICLE_READING, true),
      redHighlightOverlayEnabled = encryptedPrefs.getBoolean(KEY_RED_HIGHLIGHT_OVERLAY, true),
      adGuardDnsEnabled = encryptedPrefs.getBoolean(KEY_ADGUARD_DNS_ENABLED, false),
      adGuardDnsMode = dnsMode,
      assistMode = assistMode,
      floatingSidebarEnabled = encryptedPrefs.getBoolean(KEY_FLOATING_SIDEBAR_ENABLED, true),
      touchExplorationEnabled = encryptedPrefs.getBoolean(KEY_TOUCH_EXPLORATION_ENABLED, false),
      sidebarOnRightEdge = encryptedPrefs.getBoolean(KEY_SIDEBAR_ON_RIGHT_EDGE, true),
    )
  }

  override fun saveConfig(config: CoordinatorConfig) {
    encryptedPrefs.edit()
      .putString(KEY_LANGUAGE, config.language.name)
      .putLong(KEY_DEBOUNCE_MS, config.debounceMs)
      .putBoolean(KEY_FREE_AI_TTS_ENABLED, config.freeAiTtsEnabled)
      .putString(KEY_AI_TTS_VOICE, config.aiTtsVoice.name)
      .putBoolean(KEY_AI_TTS_HIGH_QUALITY, config.aiTtsHighQuality)
      .putBoolean(KEY_PREFER_CLOUD, config.preferCloudTts)
      .putFloat(KEY_SPEECH_RATE, config.localSpeechRate)
      .putFloat(KEY_SPEECH_PITCH, config.localPitch)
      .putBoolean(KEY_DARK_THEME, config.darkTheme)
      .putBoolean(KEY_SPLIT_LINE_READING, config.splitLineReadingEnabled)
      .putBoolean(KEY_AI_IMAGE_READING, config.aiImageReadingEnabled)
      .putBoolean(KEY_CONTINUOUS_ARTICLE_READING, config.continuousArticleReading)
      .putBoolean(KEY_RED_HIGHLIGHT_OVERLAY, config.redHighlightOverlayEnabled)
      .putBoolean(KEY_ADGUARD_DNS_ENABLED, config.adGuardDnsEnabled)
      .putString(KEY_ADGUARD_DNS_MODE, config.adGuardDnsMode.name)
      .putString(KEY_ASSIST_MODE, config.assistMode.name)
      .putBoolean(KEY_FLOATING_SIDEBAR_ENABLED, config.floatingSidebarEnabled)
      .putBoolean(KEY_TOUCH_EXPLORATION_ENABLED, config.touchExplorationEnabled)
      .putBoolean(KEY_SIDEBAR_ON_RIGHT_EDGE, config.sidebarOnRightEdge)
      .apply()
  }

  companion object {
    private const val PREFS_FILE_NAME = "talkback_ai_secure_prefs"
    private const val FALLBACK_PREFS_FILE_NAME = "talkback_ai_fallback_prefs"
    private const val KEY_OPENROUTER_API = "openrouter_api_key"
    private const val KEY_LANGUAGE = "app_language"
    private const val KEY_DEBOUNCE_MS = "debounce_ms"
    private const val KEY_FREE_AI_TTS_ENABLED = "free_ai_tts_enabled"
    private const val KEY_AI_TTS_VOICE = "ai_tts_voice"
    private const val KEY_AI_TTS_HIGH_QUALITY = "ai_tts_high_quality"
    private const val KEY_PREFER_CLOUD = "prefer_cloud_tts"
    private const val KEY_SPEECH_RATE = "local_speech_rate"
    private const val KEY_SPEECH_PITCH = "local_pitch"
    private const val KEY_DARK_THEME = "dark_theme"
    private const val KEY_SPLIT_LINE_READING = "split_line_reading"
    private const val KEY_AI_IMAGE_READING = "ai_image_reading"
    private const val KEY_CONTINUOUS_ARTICLE_READING = "continuous_article_reading"
    private const val KEY_RED_HIGHLIGHT_OVERLAY = "red_highlight_overlay"
    private const val KEY_ADGUARD_DNS_ENABLED = "adguard_dns_enabled"
    private const val KEY_ADGUARD_DNS_MODE = "adguard_dns_mode"
    private const val KEY_ASSIST_MODE = "assist_mode"
    private const val KEY_FLOATING_SIDEBAR_ENABLED = "floating_sidebar_enabled"
    private const val KEY_TOUCH_EXPLORATION_ENABLED = "touch_exploration_enabled"
    private const val KEY_SIDEBAR_ON_RIGHT_EDGE = "sidebar_on_right_edge"
    const val PLACEHOLDER_KEY = "MY_OPENROUTER_API_KEY"
  }
}
