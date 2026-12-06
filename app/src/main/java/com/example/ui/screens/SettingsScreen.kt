package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AdGuardDnsMode
import com.example.model.AiTtsVoice
import com.example.model.ApiKeySource
import com.example.model.AppLanguage
import com.example.model.AssistMode
import com.example.ui.MainUiState
import com.example.ui.components.FreeAiTtsSettingsCard
import java.util.Locale
import kotlin.math.roundToInt

@Composable
fun SettingsScreen(
  uiState: MainUiState,
  onSaveApiKey: (String) -> Unit,
  onClearApiKey: () -> Unit,
  onClearCache: () -> Unit,
  onSetLanguage: (AppLanguage) -> Unit,
  onSetFreeAiTts: (Boolean) -> Unit,
  onSetAiTtsVoice: (AiTtsVoice) -> Unit,
  onSetAiTtsHighQuality: (Boolean) -> Unit,
  onTestAiVoice: () -> Unit,
  onSetPreferCloudTts: (Boolean) -> Unit,
  onSetSplitLineReading: (Boolean) -> Unit,
  onSetContinuousArticleReading: (Boolean) -> Unit,
  onSetRedHighlightOverlay: (Boolean) -> Unit,
  onSetAiImageReading: (Boolean) -> Unit,
  onSetDebounceMs: (Long) -> Unit,
  onSetSpeechRate: (Float) -> Unit,
  onSetPitch: (Float) -> Unit,
  onSetDarkTheme: (Boolean) -> Unit,
  onSetAssistMode: (AssistMode) -> Unit,
  onSetFloatingSidebar: (Boolean) -> Unit,
  onSetTouchExploration: (Boolean) -> Unit,
  onSetSidebarOnRightEdge: (Boolean) -> Unit,
  onToggleAdGuardDns: (Boolean) -> Unit,
  onSetAdGuardDnsMode: (AdGuardDnsMode) -> Unit,
  onOpenPrivateDnsSettings: () -> Unit,
  onCopyPrivateDnsHost: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val isVi = uiState.config.language == AppLanguage.VI
  val clipboardManager = LocalClipboardManager.current
  var keyInput by rememberSaveable { mutableStateOf("") }
  var keyVisible by rememberSaveable { mutableStateOf(false) }

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    item {
      FreeAiTtsSettingsCard(
        config = uiState.config,
        onSetFreeAiTts = onSetFreeAiTts,
        onSetAiTtsVoice = onSetAiTtsVoice,
        onSetAiTtsHighQuality = onSetAiTtsHighQuality,
        onTestAiVoice = onTestAiVoice,
      )
    }

    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Default.Key,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = stringResource(if (isVi) R.string.settings_api_title_vi else R.string.settings_api_title_en),
              style = MaterialTheme.typography.titleMedium,
            )
          }

          val keyStatusLabel = when {
            isVi -> "Đã tắt tự động cho Tiếng Việt (chỉ dùng cho English; Tiếng Việt dùng Gemini AI Free ở trên)"
            uiState.apiKeySource == ApiKeySource.ENCRYPTED_PREFS ->
              "Source: EncryptedSharedPreferences (${uiState.maskedApiKey})"
            uiState.apiKeySource == ApiKeySource.BUILD_CONFIG ->
              "Source: BuildConfig Secret (${uiState.maskedApiKey})"
            else ->
              "Optional — no OpenRouter key saved (Gemini AI Free & Local TTS active)"
          }

          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.small,
          ) {
            Text(
              text = keyStatusLabel,
              style = MaterialTheme.typography.labelMedium,
              color = if (uiState.apiKeySource == ApiKeySource.NONE) {
                MaterialTheme.colorScheme.secondary
              } else {
                MaterialTheme.colorScheme.tertiary
              },
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            )
          }

          OutlinedTextField(
            value = keyInput,
            onValueChange = { keyInput = it },
            placeholder = {
              Text(stringResource(if (isVi) R.string.settings_api_hint_vi else R.string.settings_api_hint_en))
            },
            visualTransformation = if (keyVisible) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = {
              IconButton(
                onClick = { keyVisible = !keyVisible },
                modifier = Modifier.testTag("api_key_visibility_toggle"),
              ) {
                Icon(
                  imageVector = if (keyVisible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                  contentDescription = if (isVi) "Hiện hoặc ẩn API Key" else "Toggle API key visibility",
                )
              }
            },
            singleLine = true,
            modifier = Modifier
              .fillMaxWidth()
              .testTag("api_key_input"),
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Button(
              onClick = {
                if (keyInput.isNotBlank()) {
                  onSaveApiKey(keyInput)
                  keyInput = ""
                }
              },
              enabled = keyInput.isNotBlank(),
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("save_api_key_button"),
            ) {
              Icon(Icons.Default.Save, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(stringResource(if (isVi) R.string.btn_save_key_vi else R.string.btn_save_key_en))
            }

            OutlinedButton(
              onClick = onClearApiKey,
              enabled = uiState.apiKeySource == ApiKeySource.ENCRYPTED_PREFS,
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("clear_api_key_button"),
            ) {
              Text(stringResource(if (isVi) R.string.btn_clear_key_vi else R.string.btn_clear_key_en))
            }
          }
        }
      }
    }

    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Default.Storage,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.tertiary,
            )
            Text(
              text = stringResource(if (isVi) R.string.settings_cache_title_vi else R.string.settings_cache_title_en),
              style = MaterialTheme.typography.titleMedium,
            )
          }

          val kb = uiState.cacheStats.totalBytes / 1024.0
          val formattedSize = String.format(Locale.US, "%.1f KB", kb)
          Text(
            text = if (isVi) {
              "${uiState.cacheStats.fileCount} tệp tts_*.wav / .mp3  •  $formattedSize"
            } else {
              "${uiState.cacheStats.fileCount} tts_*.wav / .mp3 files  •  $formattedSize"
            },
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )

          OutlinedButton(
            onClick = onClearCache,
            modifier = Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .testTag("clear_cache_button"),
          ) {
            Icon(Icons.Default.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(if (isVi) R.string.btn_clear_cache_vi else R.string.btn_clear_cache_en))
          }
        }
      }
    }

    item {
      val cfg = uiState.config
      val isDeep = cfg.assistMode == AssistMode.DEEP_ASSIST
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Default.TouchApp,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Text(
              text = if (isVi) "Chế độ Chỉ đọc & Hỗ trợ sâu" else "Read-Only & Deep Assist",
              style = MaterialTheme.typography.titleMedium,
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            FilterChip(
              selected = !isDeep,
              onClick = { onSetAssistMode(AssistMode.READ_ONLY) },
              label = { Text(if (isVi) "Chỉ đọc (Mượt)" else "Read-Only") },
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("settings_mode_read_only"),
            )
            FilterChip(
              selected = isDeep,
              onClick = { onSetAssistMode(AssistMode.DEEP_ASSIST) },
              label = { Text(if (isVi) "Hỗ trợ sâu" else "Deep Assist") },
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("settings_mode_deep_assist"),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (isVi) "Thanh bên cảm ứng nổi" else "Floating Edge Sidebar",
                style = MaterialTheme.typography.bodyLarge,
              )
              Text(
                text = if (isVi) {
                  "Kéo dọc cạnh màn hình để đọc trang, cuộn đọc, mô tả ảnh AI, lùi/Home"
                } else {
                  "Draggable edge bar for Read Page, Scroll & Read, AI Vision, Back/Home"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = cfg.floatingSidebarEnabled && isDeep,
              onCheckedChange = { enabled ->
                if (enabled && !isDeep) onSetAssistMode(AssistMode.DEEP_ASSIST)
                onSetFloatingSidebar(enabled)
              },
              modifier = Modifier.testTag("settings_floating_sidebar_switch"),
            )
          }

          if (cfg.floatingSidebarEnabled && isDeep) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              FilterChip(
                selected = !cfg.sidebarOnRightEdge,
                onClick = { onSetSidebarOnRightEdge(false) },
                label = { Text(if (isVi) "Thanh bên Trái" else "Left Edge") },
                modifier = Modifier
                  .weight(1f)
                  .minimumInteractiveComponentSize(),
              )
              FilterChip(
                selected = cfg.sidebarOnRightEdge,
                onClick = { onSetSidebarOnRightEdge(true) },
                label = { Text(if (isVi) "Thanh bên Phải" else "Right Edge") },
                modifier = Modifier
                  .weight(1f)
                  .minimumInteractiveComponentSize(),
              )
            }
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (isVi) "Khám phá bằng chạm (Touch Exploration)" else "Touch Exploration Mode",
                style = MaterialTheme.typography.bodyLarge,
              )
              Text(
                text = if (isVi) {
                  "Tắt để cuộn 1 ngón không giật lag; chỉ bật khi cần thao tác chạm TalkBack"
                } else {
                  "Keep OFF for lag-free 1-finger scrolling; enable for TalkBack touch explore"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = cfg.touchExplorationEnabled,
              onCheckedChange = onSetTouchExploration,
              modifier = Modifier.testTag("settings_touch_exploration_switch"),
            )
          }
        }
      }
    }

    item {
      val adGuardActive = uiState.adBlockStats.isVpnActive || uiState.config.adGuardDnsEnabled
      val mode = uiState.config.adGuardDnsMode
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(
          1.dp,
          if (adGuardActive) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline,
        ),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              modifier = Modifier.weight(1f),
            ) {
              Icon(
                imageVector = Icons.Default.Shield,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.tertiary,
              )
              Column {
                Text(
                  text = if (isVi) "Xóa quảng cáo qua AdGuard DNS" else "AdGuard DNS Ad Blocker",
                  style = MaterialTheme.typography.titleMedium,
                )
                Text(
                  text = if (adGuardActive) {
                    if (isVi) {
                      "Đang lọc DNS cục bộ (${uiState.adBlockStats.blockedCount} đã chặn)"
                    } else {
                      "Local DNS shield active (${uiState.adBlockStats.blockedCount} blocked)"
                    }
                  } else {
                    if (isVi) {
                      "VPN nội bộ chỉ lọc truy vấn DNS (dns.adguard.com)"
                    } else {
                      "DNS-only local VPN using dns.adguard.com"
                    }
                  },
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            Switch(
              checked = adGuardActive,
              onCheckedChange = onToggleAdGuardDns,
              modifier = Modifier.testTag("adguard_dns_switch"),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            FilterChip(
              selected = mode == AdGuardDnsMode.STANDARD,
              onClick = { onSetAdGuardDnsMode(AdGuardDnsMode.STANDARD) },
              label = { Text(if (isVi) "AdGuard Mặc định" else "AdGuard Default") },
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("adguard_mode_standard"),
            )
            FilterChip(
              selected = mode == AdGuardDnsMode.FAMILY,
              onClick = { onSetAdGuardDnsMode(AdGuardDnsMode.FAMILY) },
              label = { Text(if (isVi) "AdGuard Gia đình" else "AdGuard Family") },
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("adguard_mode_family"),
            )
          }

          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.small,
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              Text(
                text = if (isVi) {
                  "Private DNS hệ thống (Android 9+): dns.adguard.com hoặc ${mode.privateDnsHost}"
                } else {
                  "System Private DNS (Android 9+): dns.adguard.com or ${mode.privateDnsHost}"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                OutlinedButton(
                  onClick = {
                    clipboardManager.setText(AnnotatedString(mode.privateDnsHost))
                    onCopyPrivateDnsHost(mode.privateDnsHost)
                  },
                  modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("copy_adguard_host_button"),
                ) {
                  Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(if (isVi) "Sao chép DNS" else "Copy DNS")
                }
                OutlinedButton(
                  onClick = onOpenPrivateDnsSettings,
                  modifier = Modifier
                    .weight(1f)
                    .minimumInteractiveComponentSize()
                    .testTag("open_private_dns_settings_button"),
                ) {
                  Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(modifier = Modifier.width(6.dp))
                  Text(if (isVi) "Cài đặt DNS" else "DNS Settings")
                }
              }
            }
          }
        }
      }
    }

    item {
      Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
      ) {
        Column(
          modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp),
          verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
          Text(
            text = stringResource(if (isVi) R.string.settings_voice_title_vi else R.string.settings_voice_title_en),
            style = MaterialTheme.typography.titleMedium,
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            FilterChip(
              selected = uiState.config.language == AppLanguage.VI,
              onClick = { onSetLanguage(AppLanguage.VI) },
              label = { Text("Tiếng Việt") },
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("language_vi_button"),
            )
            FilterChip(
              selected = uiState.config.language == AppLanguage.EN,
              onClick = { onSetLanguage(AppLanguage.EN) },
              label = { Text("English") },
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("language_en_button"),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (isVi) "Tách đọc dòng chạm (Báo / Web)" else "Split Touch-Line Reading (News/Web)",
                style = MaterialTheme.typography.bodyLarge,
              )
              Text(
                text = if (isVi) {
                  "Tách đoạn dài thành từng câu/dòng khi chạm hoặc vuốt"
                } else {
                  "Split long paragraphs into line-by-line reading"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = uiState.config.splitLineReadingEnabled,
              onCheckedChange = onSetSplitLineReading,
              modifier = Modifier.testTag("split_line_reading_switch"),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (isVi) "Đọc liên tục hết bài / đoạn" else "Continuous Article Reading",
                style = MaterialTheme.typography.bodyLarge,
              )
              Text(
                text = if (isVi) {
                  "Chạm vào dòng nào sẽ đọc từ dòng đó cho đến hết bài đăng"
                } else {
                  "Start from the tapped line and read until the end of the post"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = uiState.config.continuousArticleReading,
              onCheckedChange = onSetContinuousArticleReading,
              modifier = Modifier.testTag("continuous_article_reading_switch"),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (isVi) "Khung đỏ phân cách đoạn nhỏ" else "Red Chunk Highlight Frame",
                style = MaterialTheme.typography.bodyLarge,
              )
              Text(
                text = if (isVi) {
                  "Kẻ viền đỏ nổi bật quanh đoạn văn nhỏ đang đọc trên Chrome/báo"
                } else {
                  "Draw a red border around the active small paragraph on screen"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = uiState.config.redHighlightOverlayEnabled,
              onCheckedChange = onSetRedHighlightOverlay,
              modifier = Modifier.testTag("red_highlight_overlay_switch"),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (isVi) "Đọc hình ảnh bằng Gemini AI" else "AI Image Vision Description",
                style = MaterialTheme.typography.bodyLarge,
              )
              Text(
                text = if (isVi) {
                  "Phân tích vùng ảnh khi chạm vào ảnh (Firebase AI Logic)"
                } else {
                  "Describe focused images via Firebase AI Logic"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = uiState.config.aiImageReadingEnabled,
              onCheckedChange = onSetAiImageReading,
              modifier = Modifier.testTag("ai_image_reading_switch"),
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = if (isVi) "OpenRouter AI TTS (Chỉ hỗ trợ EN)" else "OpenRouter AI TTS (English fallback)",
                style = MaterialTheme.typography.bodyLarge,
              )
              Text(
                text = if (isVi) {
                  "fish-audio/s3-pro:free — đã tắt vì không hỗ trợ Tiếng Việt"
                } else {
                  "fish-audio/s3-pro:free (optional secondary cloud engine)"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Switch(
              checked = !isVi && uiState.config.preferCloudTts,
              enabled = !isVi,
              onCheckedChange = onSetPreferCloudTts,
              modifier = Modifier.testTag("prefer_cloud_switch"),
            )
          }

          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
              text = if (isVi) {
                "Chống lặp tức thì (Debounce): ${uiState.config.debounceMs}ms"
              } else {
                "Anti-Repeat Debounce: ${uiState.config.debounceMs}ms"
              },
              style = MaterialTheme.typography.bodyMedium,
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              listOf(300L, 500L, 800L).forEach { ms ->
                FilterChip(
                  selected = uiState.config.debounceMs == ms,
                  onClick = { onSetDebounceMs(ms) },
                  label = { Text("${ms}ms") },
                  modifier = Modifier.minimumInteractiveComponentSize(),
                )
              }
            }
          }

          Column {
            val rateDisplay = (uiState.config.localSpeechRate * 10).roundToInt() / 10f
            Text(
              text = if (isVi) "Tốc độ TTS cục bộ: ${rateDisplay}x" else "Local TTS Speed: ${rateDisplay}x",
              style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
              value = uiState.config.localSpeechRate,
              onValueChange = onSetSpeechRate,
              valueRange = 0.6f..1.8f,
            )
          }

          Column {
            val pitchDisplay = (uiState.config.localPitch * 10).roundToInt() / 10f
            Text(
              text = if (isVi) "Cao độ TTS cục bộ: ${pitchDisplay}x" else "Local TTS Pitch: ${pitchDisplay}x",
              style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
              value = uiState.config.localPitch,
              onValueChange = onSetPitch,
              valueRange = 0.6f..1.6f,
            )
          }

          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(
              text = if (isVi) "Giao diện tối tương phản cao" else "High-Contrast Dark Theme",
              style = MaterialTheme.typography.bodyLarge,
            )
            Switch(
              checked = uiState.config.darkTheme,
              onCheckedChange = onSetDarkTheme,
              modifier = Modifier.testTag("dark_theme_switch"),
            )
          }
        }
      }
    }
  }
}
