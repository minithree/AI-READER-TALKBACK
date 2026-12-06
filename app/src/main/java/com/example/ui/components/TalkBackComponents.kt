package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.AccessibilityNew
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Cached
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.RecordVoiceOver
import androidx.compose.material.icons.filled.StopCircle
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AppLanguage
import com.example.model.CoordinatorConfig
import com.example.model.SpeechPlaybackState
import com.example.model.SpeechSourceTier

@Composable
fun ServiceStatusHeroCard(
  isServiceEnabled: Boolean,
  playbackState: SpeechPlaybackState,
  language: AppLanguage,
  onEnableClick: () -> Unit,
  onStopSpeechClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isVi = language == AppLanguage.VI
  val transition = rememberInfiniteTransition(label = "pulse")
  val pulseScale by transition.animateFloat(
    initialValue = 0.92f,
    targetValue = 1.15f,
    animationSpec = infiniteRepeatable(
      animation = tween(900, easing = FastOutSlowInEasing),
      repeatMode = RepeatMode.Reverse,
    ),
    label = "pulseScale",
  )

  Card(
    modifier = modifier.fillMaxWidth(),
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(
      width = 1.dp,
      color = if (isServiceEnabled) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
      } else {
        MaterialTheme.colorScheme.outline
      },
    ),
  ) {
    Box(modifier = Modifier.fillMaxWidth()) {
      Image(
        painter = painterResource(id = R.drawable.img_voice_wave_hero_1796327909252),
        contentDescription = null,
        contentScale = ContentScale.Crop,
        modifier = Modifier
          .matchParentSize()
          .alpha(0.24f),
      )
      Box(
        modifier = Modifier
          .matchParentSize()
          .background(
            Brush.verticalGradient(
              colors = listOf(
                MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
              ),
            ),
          ),
      )

      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
              .size(44.dp)
              .scale(if (playbackState.isSpeaking || isServiceEnabled) pulseScale else 1f)
              .clip(CircleShape)
              .background(
                if (isServiceEnabled) {
                  MaterialTheme.colorScheme.primaryContainer
                } else {
                  MaterialTheme.colorScheme.secondaryContainer
                },
              ),
          ) {
            Icon(
              imageVector = if (playbackState.isSpeaking) {
                Icons.AutoMirrored.Filled.VolumeUp
              } else {
                Icons.Default.AccessibilityNew
              },
              contentDescription = null,
              tint = if (isServiceEnabled) {
                MaterialTheme.colorScheme.primary
              } else {
                MaterialTheme.colorScheme.secondary
              },
            )
          }

          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = if (isServiceEnabled) {
                stringResource(if (isVi) R.string.service_active_vi else R.string.service_active_en)
              } else {
                stringResource(if (isVi) R.string.service_inactive_vi else R.string.service_inactive_en)
              },
              style = MaterialTheme.typography.titleLarge,
              color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
              text = if (isServiceEnabled) {
                stringResource(if (isVi) R.string.service_active_desc_vi else R.string.service_active_desc_en)
              } else {
                stringResource(if (isVi) R.string.service_inactive_desc_vi else R.string.service_inactive_desc_en)
              },
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }

        AnimatedVisibility(visible = playbackState.isSpeaking && playbackState.currentText.isNotBlank()) {
          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.9f),
            shape = MaterialTheme.shapes.small,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              playbackState.activeTier?.let { tier ->
                SpeechTierBadge(tier = tier, language = language)
              }
              Text(
                text = playbackState.currentText,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(12.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Button(
            onClick = onEnableClick,
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .testTag("enable_service_button"),
          ) {
            Icon(
              imageVector = Icons.Default.AccessibilityNew,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
              text = if (isServiceEnabled) {
                stringResource(if (isVi) R.string.btn_open_settings_vi else R.string.btn_open_settings_en)
              } else {
                stringResource(if (isVi) R.string.btn_enable_service_vi else R.string.btn_enable_service_en)
              },
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }

          FilledTonalButton(
            onClick = onStopSpeechClick,
            colors = ButtonDefaults.filledTonalButtonColors(
              containerColor = MaterialTheme.colorScheme.errorContainer,
              contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .testTag("stop_speech_button"),
          ) {
            Icon(
              imageVector = Icons.Default.StopCircle,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
              text = stringResource(if (isVi) R.string.btn_stop_speech_vi else R.string.btn_stop_speech_en),
              maxLines = 1,
            )
          }
        }
      }
    }
  }
}

@Composable
fun PriorityPipelineStrip(
  activeTier: SpeechSourceTier?,
  config: CoordinatorConfig,
  modifier: Modifier = Modifier,
) {
  val isVi = config.language == AppLanguage.VI
  val openRouterSubtitle = when {
    isVi -> "Tắt (chỉ EN)"
    config.preferCloudTts -> "s3-pro:free"
    else -> "Off"
  }
  val geminiSubtitle = when {
    !config.freeAiTtsEnabled -> if (isVi) "Đang tắt" else "Off"
    config.aiTtsHighQuality -> "${config.aiTtsVoice.voiceName} • Studio"
    else -> "${config.aiTtsVoice.voiceName} • Free"
  }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    Text(
      text = stringResource(if (isVi) R.string.section_pipeline_vi else R.string.section_pipeline_en),
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onBackground,
    )
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      PipelineStepPill(
        title = stringResource(if (isVi) R.string.tier_cache_vi else R.string.tier_cache_en),
        subtitle = "WAV / MP3",
        icon = Icons.Default.Cached,
        isActive = activeTier == SpeechSourceTier.CACHE,
        accentColor = MaterialTheme.colorScheme.tertiary,
        modifier = Modifier.weight(1f),
      )
      PipelineStepPill(
        title = stringResource(if (isVi) R.string.tier_gemini_ai_vi else R.string.tier_gemini_ai_en),
        subtitle = geminiSubtitle,
        icon = Icons.Default.AutoAwesome,
        isActive = activeTier == SpeechSourceTier.GEMINI_AI,
        accentColor = MaterialTheme.colorScheme.primary,
        modifier = Modifier.weight(1f),
      )
    }
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      PipelineStepPill(
        title = stringResource(if (isVi) R.string.tier_openrouter_vi else R.string.tier_openrouter_en),
        subtitle = openRouterSubtitle,
        icon = Icons.Default.CloudQueue,
        isActive = activeTier == SpeechSourceTier.OPENROUTER,
        accentColor = MaterialTheme.colorScheme.outline,
        modifier = Modifier.weight(1f),
      )
      PipelineStepPill(
        title = stringResource(if (isVi) R.string.tier_local_vi else R.string.tier_local_en),
        subtitle = if (isVi) "Android VI" else "Android TTS",
        icon = Icons.Default.RecordVoiceOver,
        isActive = activeTier == SpeechSourceTier.LOCAL_TTS,
        accentColor = MaterialTheme.colorScheme.secondary,
        modifier = Modifier.weight(1f),
      )
    }
  }
}

@Composable
private fun PipelineStepPill(
  title: String,
  subtitle: String,
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  isActive: Boolean,
  accentColor: Color,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = MaterialTheme.shapes.medium,
    color = if (isActive) accentColor.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface,
    border = BorderStroke(
      width = if (isActive) 1.5.dp else 1.dp,
      color = if (isActive) accentColor else MaterialTheme.colorScheme.outline,
    ),
  ) {
    Column(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = null,
        tint = accentColor,
        modifier = Modifier.size(18.dp),
      )
      Text(
        text = title,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

@Composable
fun SpeechTierBadge(
  tier: SpeechSourceTier,
  language: AppLanguage,
) {
  val isVi = language == AppLanguage.VI
  val (label, bgColor, fgColor) = when (tier) {
    SpeechSourceTier.CACHE -> Triple(
      "CACHE",
      MaterialTheme.colorScheme.tertiaryContainer,
      MaterialTheme.colorScheme.onTertiaryContainer,
    )
    SpeechSourceTier.GEMINI_AI -> Triple(
      "AI VI FREE",
      MaterialTheme.colorScheme.primaryContainer,
      MaterialTheme.colorScheme.onPrimaryContainer,
    )
    SpeechSourceTier.OPENROUTER -> Triple(
      "OPENROUTER",
      MaterialTheme.colorScheme.primaryContainer,
      MaterialTheme.colorScheme.onPrimaryContainer,
    )
    SpeechSourceTier.LOCAL_TTS -> Triple(
      "LOCAL TTS",
      MaterialTheme.colorScheme.secondaryContainer,
      MaterialTheme.colorScheme.onSecondaryContainer,
    )
    SpeechSourceTier.INTERRUPTED -> Triple(
      if (isVi) "NGẮT ÂM" else "STOPPED",
      MaterialTheme.colorScheme.errorContainer,
      MaterialTheme.colorScheme.onErrorContainer,
    )
    SpeechSourceTier.DEBOUNCED -> Triple(
      "DEBOUNCE",
      MaterialTheme.colorScheme.surfaceVariant,
      MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }

  Surface(
    color = bgColor,
    shape = MaterialTheme.shapes.small,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      if (tier == SpeechSourceTier.DEBOUNCED) {
        Icon(
          imageVector = Icons.Default.DoNotDisturbOn,
          contentDescription = null,
          tint = fgColor,
          modifier = Modifier.size(12.dp),
        )
      }
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = fgColor,
      )
    }
  }
}

@Composable
fun AccessibilityDisclosureDialog(
  language: AppLanguage,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
) {
  val isVi = language == AppLanguage.VI
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = {
      Icon(
        imageVector = Icons.Outlined.Info,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
      )
    },
    title = {
      Text(
        text = stringResource(if (isVi) R.string.disclosure_title_vi else R.string.disclosure_title_en),
        style = MaterialTheme.typography.titleLarge,
      )
    },
    text = {
      Text(
        text = stringResource(if (isVi) R.string.disclosure_body_vi else R.string.disclosure_body_en),
        style = MaterialTheme.typography.bodyMedium,
      )
    },
    confirmButton = {
      Button(
        onClick = onConfirm,
        modifier = Modifier
          .minimumInteractiveComponentSize()
          .testTag("disclosure_confirm_button"),
      ) {
        Text(stringResource(if (isVi) R.string.btn_continue_settings_vi else R.string.btn_continue_settings_en))
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier
          .minimumInteractiveComponentSize()
          .testTag("disclosure_cancel_button"),
      ) {
        Text(stringResource(if (isVi) R.string.btn_cancel_vi else R.string.btn_cancel_en))
      }
    },
  )
}
