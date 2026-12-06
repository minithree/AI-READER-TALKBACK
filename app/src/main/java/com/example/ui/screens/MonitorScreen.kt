package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Science
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.AppLanguage
import com.example.model.AssistMode
import com.example.model.ImageAnalysisUiState
import com.example.model.ReadingLineSession
import com.example.model.SpeechLogEntry
import com.example.ui.MainUiState
import com.example.ui.components.PriorityPipelineStrip
import com.example.ui.components.ServiceStatusHeroCard
import com.example.ui.components.SpeechTierBadge
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun MonitorScreen(
  uiState: MainUiState,
  onEnableServiceClick: () -> Unit,
  onStopSpeechClick: () -> Unit,
  onClearLogsClick: () -> Unit,
  onOpenSandboxClick: () -> Unit,
  onStepReadingLine: (Int) -> Unit,
  onSelectReadingLine: (Int) -> Unit,
  onLongPressReadingLine: (Int) -> Unit,
  onToggleAdGuardDns: (Boolean) -> Unit,
  onSetAssistMode: (AssistMode) -> Unit,
  onSetFloatingSidebar: (Boolean) -> Unit,
  onSetTouchExploration: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
) {
  val isVi = uiState.config.language == AppLanguage.VI

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    item {
      ServiceStatusHeroCard(
        isServiceEnabled = uiState.isServiceEnabled,
        playbackState = uiState.playbackState,
        language = uiState.config.language,
        onEnableClick = onEnableServiceClick,
        onStopSpeechClick = onStopSpeechClick,
      )
    }

    item {
      PriorityPipelineStrip(
        activeTier = uiState.playbackState.activeTier,
        config = uiState.config,
      )
    }

    item {
      AssistModeCard(
        uiState = uiState,
        onSetAssistMode = onSetAssistMode,
        onSetFloatingSidebar = onSetFloatingSidebar,
        onSetTouchExploration = onSetTouchExploration,
      )
    }

    item {
      AdGuardDnsStatusCard(
        uiState = uiState,
        onToggle = onToggleAdGuardDns,
      )
    }

    if (uiState.readingSession.hasLines) {
      item {
        ActiveReadingSessionCard(
          session = uiState.readingSession,
          language = uiState.config.language,
          onStepLine = onStepReadingLine,
          onSelectLine = onSelectReadingLine,
          onLongPressLine = onLongPressReadingLine,
          onStopReading = onStopSpeechClick,
        )
      }
    }

    if (uiState.imageAnalysisState !is ImageAnalysisUiState.Idle) {
      item {
        ActiveImageVisionCard(
          state = uiState.imageAnalysisState,
          language = uiState.config.language,
        )
      }
    }

    item {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = stringResource(if (isVi) R.string.section_live_events_vi else R.string.section_live_events_en),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onBackground,
        )
        if (uiState.logs.isNotEmpty()) {
          TextButton(
            onClick = onClearLogsClick,
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .testTag("clear_logs_button"),
          ) {
            Icon(
              imageVector = Icons.Default.DeleteSweep,
              contentDescription = null,
              modifier = Modifier.size(18.dp),
            )
            Spacer(modifier = Modifier.size(6.dp))
            Text(stringResource(if (isVi) R.string.btn_clear_logs_vi else R.string.btn_clear_logs_en))
          }
        }
      }
    }

    if (uiState.logs.isEmpty()) {
      item {
        Card(
          modifier = Modifier.fillMaxWidth(),
          colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Icon(
              imageVector = Icons.Default.GraphicEq,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(40.dp),
            )
            Text(
              text = stringResource(if (isVi) R.string.empty_logs_title_vi else R.string.empty_logs_title_en),
              style = MaterialTheme.typography.titleMedium,
              textAlign = TextAlign.Center,
            )
            Text(
              text = stringResource(if (isVi) R.string.empty_logs_desc_vi else R.string.empty_logs_desc_en),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(4.dp))
            FilledTonalButton(
              onClick = onOpenSandboxClick,
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("empty_open_sandbox_button"),
            ) {
              Icon(
                imageVector = Icons.Default.Science,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.size(8.dp))
              Text(stringResource(if (isVi) R.string.nav_sandbox_vi else R.string.nav_sandbox_en))
            }
          }
        }
      }
    } else {
      items(uiState.logs, key = { it.id }) { entry ->
        SpeechLogCard(entry = entry, language = uiState.config.language)
      }
    }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ActiveReadingSessionCard(
  session: ReadingLineSession,
  language: AppLanguage,
  onStepLine: (Int) -> Unit,
  onSelectLine: (Int) -> Unit,
  onLongPressLine: (Int) -> Unit,
  onStopReading: () -> Unit,
) {
  val isVi = language == AppLanguage.VI
  val haptic = LocalHapticFeedback.current
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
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
            imageVector = Icons.Default.Article,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(18.dp),
          )
          Text(
            text = if (isVi) {
              "Đoạn đang đọc (${session.sourceApp})"
            } else {
              "Article Reader (${session.sourceApp})"
            },
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          if (session.isAutoAdvancing) {
            Surface(
              color = MaterialTheme.colorScheme.errorContainer,
              shape = MaterialTheme.shapes.small,
            ) {
              Text(
                text = if (isVi) "Đang tự đọc tiếp…" else "Auto-reading…",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
              )
            }
          }
          Text(
            text = "${session.currentLineIndex + 1}/${session.lines.size}",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.error,
          )
        }
      }

      session.lines.forEachIndexed { idx, line ->
        val selected = idx == session.currentLineIndex
        Surface(
          color = if (selected) {
            MaterialTheme.colorScheme.errorContainer
          } else {
            MaterialTheme.colorScheme.surface
          },
          shape = MaterialTheme.shapes.small,
          border = if (selected) {
            BorderStroke(2.dp, MaterialTheme.colorScheme.error)
          } else {
            null
          },
          modifier = Modifier
            .fillMaxWidth()
            .minimumInteractiveComponentSize()
            .combinedClickable(
              onClick = { onSelectLine(idx) },
              onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongPressLine(idx)
              },
            ),
        ) {
          Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
          ) {
            if (selected) {
              Text(
                text = if (isVi) "Đoạn ${idx + 1} • Đang tô đỏ & đọc" else "Part ${idx + 1} • Active",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.error,
              )
            }
            Text(
              text = line,
              style = MaterialTheme.typography.bodyMedium,
              color = if (selected) {
                MaterialTheme.colorScheme.onErrorContainer
              } else {
                MaterialTheme.colorScheme.onSurface
              },
            )
          }
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        OutlinedButton(
          onClick = { onStepLine(-1) },
          enabled = session.currentLineIndex > 0,
          modifier = Modifier
            .weight(1f)
            .minimumInteractiveComponentSize()
            .testTag("monitor_prev_line_button"),
        ) {
          Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null)
          Spacer(modifier = Modifier.width(4.dp))
          Text(if (isVi) "Trước" else "Prev")
        }
        if (session.isAutoAdvancing) {
          OutlinedButton(
            onClick = onStopReading,
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .testTag("monitor_stop_reading_button"),
          ) {
            Icon(
              imageVector = Icons.Default.Stop,
              contentDescription = if (isVi) "Tạm dừng đọc" else "Stop reading",
              modifier = Modifier.size(18.dp),
            )
          }
        }
        FilledTonalButton(
          onClick = { onStepLine(+1) },
          enabled = session.currentLineIndex + 1 < session.lines.size,
          modifier = Modifier
            .weight(1f)
            .minimumInteractiveComponentSize()
            .testTag("monitor_next_line_button"),
        ) {
          Text(if (isVi) "Tiếp" else "Next")
          Spacer(modifier = Modifier.width(4.dp))
          Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
      }
    }
  }
}

@Composable
private fun ActiveImageVisionCard(
  state: ImageAnalysisUiState,
  language: AppLanguage,
) {
  val isVi = language == AppLanguage.VI
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Default.AutoAwesome,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.tertiary,
          modifier = Modifier.size(18.dp),
        )
        Text(
          text = if (isVi) "Đọc hình ảnh bằng AI" else "AI Image Reader",
          style = MaterialTheme.typography.titleMedium,
        )
      }

      when (state) {
        is ImageAnalysisUiState.Idle -> Unit
        is ImageAnalysisUiState.Loading -> {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          Text(
            text = if (isVi) "Đang phân tích hình ảnh..." else "Analyzing image...",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        is ImageAnalysisUiState.Streaming -> {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          Text(text = state.text, style = MaterialTheme.typography.bodyLarge)
        }
        is ImageAnalysisUiState.Success -> {
          Text(text = state.text, style = MaterialTheme.typography.bodyLarge)
        }
        is ImageAnalysisUiState.Error -> {
          Text(
            text = state.message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
          )
        }
      }
    }
  }
}

@Composable
private fun SpeechLogCard(
  entry: SpeechLogEntry,
  language: AppLanguage,
) {
  val timeFormatter = remember { SimpleDateFormat("HH:mm:ss", Locale.getDefault()) }
  val timeLabel = remember(entry.timestampMs) { timeFormatter.format(Date(entry.timestampMs)) }

  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.weight(1f),
        ) {
          SpeechTierBadge(tier = entry.tier, language = language)
          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.small,
          ) {
            Text(
              text = "${entry.sourceApp} • ${entry.eventType}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
        }
        Text(
          text = "$timeLabel (${entry.latencyMs}ms)",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Text(
        text = entry.spokenText,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
      )

      val metaLine = listOfNotNull(
        entry.cacheKey,
        entry.detail?.takeIf { it.isNotBlank() },
      ).joinToString("  •  ")

      if (metaLine.isNotBlank()) {
        Text(
          text = metaLine,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
  }
}

@Composable
private fun AdGuardDnsStatusCard(
  uiState: MainUiState,
  onToggle: (Boolean) -> Unit,
) {
  val isVi = uiState.config.language == AppLanguage.VI
  val stats = uiState.adBlockStats
  val isActive = stats.isVpnActive || uiState.config.adGuardDnsEnabled
  val blockedDomains = remember(stats.recentEvents) {
    stats.recentEvents.filter { it.blocked }.take(3)
  }

  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(
      1.dp,
      if (isActive) MaterialTheme.colorScheme.tertiary.copy(alpha = 0.65f) else MaterialTheme.colorScheme.outline,
    ),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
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
            tint = if (isActive) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Column {
            Text(
              text = if (isVi) "Chặn quảng cáo AdGuard DNS" else "AdGuard DNS Ad Shield",
              style = MaterialTheme.typography.titleMedium,
            )
            Text(
              text = "${uiState.config.adGuardDnsMode.privateDnsHost} • ${stats.blockedCount} / ${stats.totalQueries}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
        Switch(
          checked = isActive,
          onCheckedChange = onToggle,
          modifier = Modifier.testTag("monitor_adguard_switch"),
        )
      }

      if (blockedDomains.isNotEmpty()) {
        Text(
          text = if (isVi) {
            "Đã chặn gần đây: ${blockedDomains.joinToString(", ") { it.domain }}"
          } else {
            "Recently blocked: ${blockedDomains.joinToString(", ") { it.domain }}"
          },
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.tertiary,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      } else {
        Text(
          text = if (isVi) {
            "Bật để lọc quảng cáo qua DNS AdGuard (dns.adguard.com) khi đọc báo và lướt web."
          } else {
            "Enable to filter web and news ads through AdGuard DNS (dns.adguard.com)."
          },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}

@Composable
private fun AssistModeCard(
  uiState: MainUiState,
  onSetAssistMode: (AssistMode) -> Unit,
  onSetFloatingSidebar: (Boolean) -> Unit,
  onSetTouchExploration: (Boolean) -> Unit,
) {
  val isVi = uiState.config.language == AppLanguage.VI
  val cfg = uiState.config
  val isDeep = cfg.assistMode == AssistMode.DEEP_ASSIST

  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(
      1.dp,
      if (isDeep) MaterialTheme.colorScheme.primary.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outline,
    ),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = if (isDeep) Icons.Default.TouchApp else Icons.Default.Tune,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
        )
        Column {
          Text(
            text = if (isVi) "Chế độ hoạt động" else "Assist Mode",
            style = MaterialTheme.typography.titleMedium,
          )
          Text(
            text = if (isDeep) {
              if (isVi) {
                "Hỗ trợ sâu: Thanh bên cảm ứng, cuộn đọc, đọc ảnh AI & điều hướng"
              } else {
                "Deep Assist: Floating sidebar, scroll-read, AI vision & navigation"
              }
            } else {
              if (isVi) {
                "Chỉ đọc siêu nhẹ: Không can thiệp cảm ứng, giảm nóng máy & lag"
              } else {
                "Read-Only Lite: Native touch scrolling, minimal CPU & heat"
              }
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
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
            .testTag("assist_mode_read_only_chip"),
        )
        FilterChip(
          selected = isDeep,
          onClick = { onSetAssistMode(AssistMode.DEEP_ASSIST) },
          label = { Text(if (isVi) "Hỗ trợ sâu" else "Deep Assist") },
          modifier = Modifier
            .weight(1f)
            .minimumInteractiveComponentSize()
            .testTag("assist_mode_deep_assist_chip"),
        )
      }

      if (isDeep) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = if (isVi) "Thanh bên cảm ứng nổi" else "Floating Edge Sidebar",
              style = MaterialTheme.typography.bodyMedium,
            )
            Text(
              text = if (isVi) {
                "Thanh cạnh màn hình: Đọc trang, Cuộn & Đọc, Ảnh AI, Lùi/Home"
              } else {
                "Edge bar: Read Page, Scroll & Read, AI Vision, Back/Home"
              },
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = cfg.floatingSidebarEnabled,
            onCheckedChange = onSetFloatingSidebar,
            modifier = Modifier.testTag("monitor_floating_sidebar_switch"),
          )
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = if (isVi) "Khám phá chạm (TalkBack)" else "Touch Exploration Mode",
              style = MaterialTheme.typography.bodyMedium,
            )
            Text(
              text = if (isVi) {
                "Tắt để lướt 1 ngón mượt mà & bật/tắt lối tắt không giật lag"
              } else {
                "Keep OFF for smooth 1-finger scrolling & instant shortcut toggle"
              },
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(
            checked = cfg.touchExplorationEnabled,
            onCheckedChange = onSetTouchExploration,
            modifier = Modifier.testTag("monitor_touch_explore_switch"),
          )
        }
      }
    }
  }
}
