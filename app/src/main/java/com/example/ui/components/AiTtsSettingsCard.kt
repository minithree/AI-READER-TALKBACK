package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.model.AiTtsVoice
import com.example.model.AppLanguage
import com.example.model.CoordinatorConfig

@Composable
fun FreeAiTtsSettingsCard(
  config: CoordinatorConfig,
  onSetFreeAiTts: (Boolean) -> Unit,
  onSetAiTtsVoice: (AiTtsVoice) -> Unit,
  onSetAiTtsHighQuality: (Boolean) -> Unit,
  onTestAiVoice: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isVi = config.language == AppLanguage.VI
  val voices = AiTtsVoice.entries

  Card(
    modifier = modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(
      1.dp,
      if (config.freeAiTtsEnabled) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
      } else {
        MaterialTheme.colorScheme.outline
      },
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
            imageVector = Icons.Default.AutoAwesome,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
          )
          Column {
            Text(
              text = if (isVi) "AI TTS Tiếng Việt Miễn Phí" else "Free Multilingual AI TTS",
              style = MaterialTheme.typography.titleMedium,
            )
            Text(
              text = if (isVi) {
                "Gemini Audio • Không cần API Key • Tự động chuẩn Tiếng Việt"
              } else {
                "Gemini Audio • Zero API Key • Supports vi-VN & en-US"
              },
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        Switch(
          checked = config.freeAiTtsEnabled,
          onCheckedChange = onSetFreeAiTts,
          modifier = Modifier.testTag("free_ai_tts_switch"),
        )
      }

      Surface(
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.5f),
        shape = MaterialTheme.shapes.small,
      ) {
        Text(
          text = if (isVi) {
            "Đang bật trọn bộ giọng AI Tiếng Việt (vi-VN) miễn phí qua Firebase AI Logic và tự tải trước đoạn tiếp theo khi đọc báo. Model không hỗ trợ chuẩn Tiếng Việt (OpenRouter Fish S3) đã tự động tắt."
          } else {
            "Full AI speech synthesis is active at zero cost via Firebase AI Logic with background prefetching for continuous reading."
          },
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        )
      }

      if (config.freeAiTtsEnabled) {
        Text(
          text = if (isVi) "Tốc độ / Chất lượng AI:" else "AI Synthesis Profile:",
          style = MaterialTheme.typography.labelLarge,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          FilterChip(
            selected = !config.aiTtsHighQuality,
            onClick = { onSetAiTtsHighQuality(false) },
            label = {
              Text(
                text = if (isVi) "Nhanh (Flash-Lite)" else "Fast (Flash-Lite)",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            },
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .testTag("ai_tts_lite_chip"),
          )
          FilterChip(
            selected = config.aiTtsHighQuality,
            onClick = { onSetAiTtsHighQuality(true) },
            label = {
              Text(
                text = if (isVi) "Studio (Flash)" else "Studio (Flash)",
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            },
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .testTag("ai_tts_studio_chip"),
          )
        }

        Text(
          text = if (isVi) "Chọn giọng đọc AI Tiếng Việt:" else "Select AI Voice Persona:",
          style = MaterialTheme.typography.labelLarge,
        )

        voices.chunked(2).forEach { pair ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            pair.forEach { voice ->
              FilterChip(
                selected = config.aiTtsVoice == voice,
                onClick = { onSetAiTtsVoice(voice) },
                label = {
                  Text(
                    text = if (isVi) voice.labelVi else voice.labelEn,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                },
                modifier = Modifier
                  .weight(1f)
                  .minimumInteractiveComponentSize()
                  .testTag("ai_voice_chip_${voice.name.lowercase()}"),
              )
            }
          }
        }

        FilledTonalButton(
          onClick = onTestAiVoice,
          colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer,
            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
          ),
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .testTag("test_ai_voice_button"),
        ) {
          Icon(
            imageVector = Icons.Default.PlayArrow,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
          )
          Spacer(modifier = Modifier.width(8.dp))
          Text(
            text = if (isVi) {
              "Nghe thử giọng AI (${config.aiTtsVoice.voiceName})"
            } else {
              "Preview AI Voice (${config.aiTtsVoice.voiceName})"
            },
          )
        }
      }
    }
  }
}
