package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.CheckBox
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.accessibility.ArticleLineSplitter
import com.example.accessibility.NodeSnapshot
import com.example.model.AppLanguage
import com.example.model.ImageAnalysisUiState
import com.example.model.NodeSemantics
import com.example.ui.MainUiState

@Composable
fun SandboxScreen(
  uiState: MainUiState,
  onTestNodeSnapshot: (NodeSnapshot, String) -> Unit,
  onTapArticleLine: (List<String>, Int) -> Unit,
  onLongPressArticleChunk: (List<String>, Int) -> Unit,
  onStepReadingLine: (Int) -> Unit,
  onAnalyzeImageUri: (Uri) -> Unit,
  onAnalyzeSampleDrawable: (Int) -> Unit,
  onSpeakCustomPhrase: (String) -> Unit,
  onTriggerDebounceTest: (String) -> Unit,
  onStopSpeech: () -> Unit,
  onTestAdGuardDns: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isVi = uiState.config.language == AppLanguage.VI
  var switchChecked by rememberSaveable { mutableStateOf(true) }
  var checkboxChecked by rememberSaveable { mutableStateOf(false) }
  var editSampleText by rememberSaveable {
    mutableStateOf(if (isVi) "Tìm kiếm tin nhắn Zalo" else "Search Chrome tabs")
  }
  var customPhrase by rememberSaveable {
    mutableStateOf(
      if (isVi) {
        "Xin chào, đây là giọng nói trợ năng TalkBack AI."
      } else {
        "Hello, this is TalkBack AI accessibility voice."
      },
    )
  }

  val sampleArticleRaw = if (isVi) {
    "Siết chương trình quốc tế để học sinh lớp 1-9 học đủ tiếng Việt và lịch sử.\n\nBộ Giáo dục và Đào tạo đề xuất không dạy chương trình quốc tế ở bậc mầm non và từ lớp 1 đến lớp 9 để các em nắm vững tiếng Việt và lịch sử dân tộc.\n\nDự thảo Nghị định mới đang được trình Bộ Tư pháp thẩm định, hướng tới chuẩn hóa lộ trình học song ngữ ở bậc phổ thông."
  } else {
    "Tighten the international curriculum to ensure students in grades 1-9 learn enough Vietnamese and history.\n\nThe Ministry of Education and Training proposes not teaching international programs in preschool and grades 1-9 so children can transfer to public schools more easily.\n\nThe draft Decree has been submitted to the Ministry of Justice for appraisal and applies to private schools at primary and middle levels."
  }
  val articleLines = remember(sampleArticleRaw) {
    ArticleLineSplitter.splitIntoSmallParagraphChunks(sampleArticleRaw)
  }

  val photoPickerLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.PickVisualMedia(),
    onResult = { uri -> uri?.let(onAnalyzeImageUri) },
  )

  LazyColumn(
    modifier = modifier.fillMaxSize(),
    contentPadding = PaddingValues(16.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    item {
      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = stringResource(if (isVi) R.string.sandbox_title_vi else R.string.sandbox_title_en),
          style = MaterialTheme.typography.headlineSmall,
          color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
          text = stringResource(if (isVi) R.string.sandbox_subtitle_vi else R.string.sandbox_subtitle_en),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    item {
      val isMatchingSession = uiState.readingSession.lines == articleLines
      NewsWebTouchLineCard(
        lines = articleLines,
        activeIndex = if (isMatchingSession) {
          uiState.readingSession.currentLineIndex
        } else {
          -1
        },
        isAutoAdvancing = isMatchingSession && uiState.readingSession.isAutoAdvancing,
        language = uiState.config.language,
        onTapLine = { idx -> onTapArticleLine(articleLines, idx) },
        onLongPressLine = { idx -> onLongPressArticleChunk(articleLines, idx) },
        onStepLine = onStepReadingLine,
        onStopReading = onStopSpeech,
      )
    }

    item {
      AdGuardDnsTestCard(
        uiState = uiState,
        onRunProbe = onTestAdGuardDns,
      )
    }

    item {
      AiImageReaderCard(
        imageAnalysisState = uiState.imageAnalysisState,
        language = uiState.config.language,
        onPickPhotoClick = {
          photoPickerLauncher.launch(
            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
          )
        },
        onAnalyzeSampleClick = {
          onAnalyzeSampleDrawable(R.drawable.img_voice_wave_hero_1796327909252)
        },
      )
    }

    item {
      NodeSemanticsInspectorCard(
        semantics = uiState.lastSemantics,
        language = uiState.config.language,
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
          Text(
            text = if (isVi) "Phần tử UI mẫu (NodeDescriptionBuilder)" else "Sample UI Nodes",
            style = MaterialTheme.typography.titleMedium,
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Button(
              onClick = {
                onTestNodeSnapshot(
                  NodeSnapshot(
                    text = if (isVi) "Gửi tin nhắn" else "Send message",
                    className = "android.widget.Button",
                    isEnabled = true,
                    isClickable = true,
                  ),
                  "SANDBOX_BUTTON",
                )
              },
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("sandbox_button_primary"),
            ) {
              Icon(
                imageVector = Icons.AutoMirrored.Filled.Send,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(if (isVi) "Gửi tin nhắn" else "Send")
            }

            OutlinedButton(
              onClick = {
                onTestNodeSnapshot(
                  NodeSnapshot(
                    text = if (isVi) "Xóa tài khoản" else "Delete account",
                    className = "android.widget.Button",
                    isEnabled = false,
                    isClickable = true,
                  ),
                  "SANDBOX_DISABLED",
                )
              },
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("sandbox_button_disabled"),
            ) {
              Icon(
                imageVector = Icons.Default.Block,
                contentDescription = null,
                modifier = Modifier.size(18.dp),
              )
              Spacer(modifier = Modifier.width(6.dp))
              Text(if (isVi) "Nút vô hiệu" else "Disabled")
            }
          }

          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .clickable {
                switchChecked = !switchChecked
                onTestNodeSnapshot(
                  NodeSnapshot(
                    text = if (isVi) "Đọc màn hình tự động" else "Auto screen narration",
                    className = "android.widget.Switch",
                    isCheckable = true,
                    isChecked = switchChecked,
                    isEnabled = true,
                    isClickable = true,
                  ),
                  "SANDBOX_SWITCH",
                )
              }
              .testTag("sandbox_switch"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = if (isVi) "Công tắc: Đọc màn hình tự động" else "Switch: Auto screen narration",
                  style = MaterialTheme.typography.bodyLarge,
                )
                Text(
                  text = if (switchChecked) {
                    if (isVi) "Trạng thái: Đã bật" else "State: On"
                  } else {
                    if (isVi) "Trạng thái: Đã tắt" else "State: Off"
                  },
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Switch(checked = switchChecked, onCheckedChange = null)
            }
          }

          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .clickable {
                checkboxChecked = !checkboxChecked
                onTestNodeSnapshot(
                  NodeSnapshot(
                    text = if (isVi) "Ưu tiên Cache cục bộ" else "Prefer local MP3 cache",
                    className = "android.widget.CheckBox",
                    isCheckable = true,
                    isChecked = checkboxChecked,
                    isEnabled = true,
                    isClickable = true,
                  ),
                  "SANDBOX_CHECKBOX",
                )
              }
              .testTag("sandbox_checkbox"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 8.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f),
              ) {
                Icon(
                  imageVector = Icons.Default.CheckBox,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                )
                Text(
                  text = if (isVi) "Hộp kiểm: Ưu tiên Cache cục bộ" else "Checkbox: Prefer local cache",
                  style = MaterialTheme.typography.bodyLarge,
                )
              }
              Checkbox(checked = checkboxChecked, onCheckedChange = null)
            }
          }

          Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .clickable {
                onTestNodeSnapshot(
                  NodeSnapshot(
                    contentDescription = if (isVi) {
                      "Sóng âm minh họa TalkBack AI"
                    } else {
                      "TalkBack AI acoustic wave banner"
                    },
                    text = "Ignored raw text",
                    className = "android.widget.ImageView",
                    isEnabled = true,
                    isClickable = true,
                  ),
                  "SANDBOX_IMAGE",
                )
              }
              .testTag("sandbox_image_card"),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Image(
                painter = painterResource(id = R.drawable.img_voice_wave_hero_1796327909252),
                contentDescription = if (isVi) "Sóng âm minh họa TalkBack AI" else "TalkBack AI wave art",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                  .size(width = 76.dp, height = 48.dp)
                  .clip(MaterialTheme.shapes.small),
              )
              Column(modifier = Modifier.weight(1f)) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                  Icon(
                    imageVector = Icons.Default.Image,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(16.dp),
                  )
                  Text(
                    text = if (isVi) "Hình ảnh (contentDescription > text)" else "Image (contentDescription > text)",
                    style = MaterialTheme.typography.labelLarge,
                  )
                }
                Text(
                  text = if (isVi) "Chạm để kiểm tra ưu tiên contentDescription" else "Tap to test contentDescription priority",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }

          OutlinedTextField(
            value = editSampleText,
            onValueChange = { editSampleText = it },
            label = { Text(if (isVi) "Hộp văn bản mẫu" else "Sample EditText") },
            trailingIcon = {
              FilledTonalButton(
                onClick = {
                  onTestNodeSnapshot(
                    NodeSnapshot(
                      text = editSampleText,
                      className = "android.widget.EditText",
                      isEnabled = true,
                      isClickable = true,
                      isEditable = true,
                    ),
                    "SANDBOX_EDITTEXT",
                  )
                },
                modifier = Modifier
                  .padding(end = 6.dp)
                  .minimumInteractiveComponentSize()
                  .testTag("sandbox_edit_text"),
              ) {
                Icon(
                  imageVector = Icons.Default.Edit,
                  contentDescription = if (isVi) "Đọc hộp văn bản" else "Narrate text box",
                  modifier = Modifier.size(16.dp),
                )
              }
            },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
          )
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
          Text(
            text = stringResource(if (isVi) R.string.sandbox_custom_label_vi else R.string.sandbox_custom_label_en),
            style = MaterialTheme.typography.titleMedium,
          )
          OutlinedTextField(
            value = customPhrase,
            onValueChange = { customPhrase = it },
            placeholder = {
              Text(stringResource(if (isVi) R.string.sandbox_custom_placeholder_vi else R.string.sandbox_custom_placeholder_en))
            },
            modifier = Modifier
              .fillMaxWidth()
              .testTag("sandbox_custom_input"),
            minLines = 2,
            maxLines = 3,
          )
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Button(
              onClick = { onSpeakCustomPhrase(customPhrase) },
              modifier = Modifier
                .weight(1f)
                .minimumInteractiveComponentSize()
                .testTag("sandbox_speak_button"),
            ) {
              Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
              Spacer(modifier = Modifier.width(6.dp))
              Text(stringResource(if (isVi) R.string.btn_speak_now_vi else R.string.btn_speak_now_en))
            }
            FilledTonalButton(
              onClick = onStopSpeech,
              modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("sandbox_stop_button"),
            ) {
              Icon(Icons.Default.Stop, contentDescription = if (isVi) "Ngắt âm" else "Stop", modifier = Modifier.size(18.dp))
            }
          }
          OutlinedButton(
            onClick = { onTriggerDebounceTest(customPhrase) },
            modifier = Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .testTag("sandbox_debounce_button"),
          ) {
            Icon(Icons.Default.Speed, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(if (isVi) R.string.btn_test_debounce_vi else R.string.btn_test_debounce_en))
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun NewsWebTouchLineCard(
  lines: List<String>,
  activeIndex: Int,
  isAutoAdvancing: Boolean,
  language: AppLanguage,
  onTapLine: (Int) -> Unit,
  onLongPressLine: (Int) -> Unit,
  onStepLine: (Int) -> Unit,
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
        .padding(16.dp),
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
          )
          Text(
            text = if (isVi) "Ấn giữ để tô đỏ & đọc đoạn" else "Hold to Highlight Red & Read",
            style = MaterialTheme.typography.titleMedium,
          )
        }
        if (isAutoAdvancing) {
          Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = MaterialTheme.shapes.small,
          ) {
            Text(
              text = if (isVi) "Đang tự đọc tiếp" else "Auto-reading",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            )
          }
        }
      }

      Text(
        text = if (isVi) {
          "Các đoạn văn được phân cách bằng khoảng trắng. Ấn giữ vào đoạn nào để tô đỏ và đọc đoạn đó (hoặc chạm để đọc liên tục)."
        } else {
          "Paragraphs are separated by blank space. Long-press any paragraph to highlight it red and read it (or tap to read continuously)."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      lines.forEachIndexed { index, line ->
        val selected = index == activeIndex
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
              onClick = { onTapLine(index) },
              onLongClick = {
                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                onLongPressLine(index)
              },
            )
            .testTag("sandbox_article_line_$index"),
        ) {
          Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
          ) {
            if (selected) {
              Text(
                text = if (isVi) "Đoạn ${index + 1}/${lines.size} • Đang tô đỏ & đọc" else "Part ${index + 1}/${lines.size} • Active",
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

      if (activeIndex >= 0) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          OutlinedButton(
            onClick = { onStepLine(-1) },
            enabled = activeIndex > 0,
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .testTag("sandbox_prev_line_button"),
          ) {
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = null)
            Spacer(modifier = Modifier.width(4.dp))
            Text(if (isVi) "Trước" else "Prev")
          }
          OutlinedButton(
            onClick = onStopReading,
            modifier = Modifier
              .minimumInteractiveComponentSize()
              .testTag("sandbox_stop_reading_button"),
          ) {
            Icon(
              imageVector = Icons.Default.Stop,
              contentDescription = if (isVi) "Dừng đọc bài" else "Stop reading",
              modifier = Modifier.size(18.dp),
            )
          }
          FilledTonalButton(
            onClick = { onStepLine(+1) },
            enabled = activeIndex + 1 < lines.size,
            modifier = Modifier
              .weight(1f)
              .minimumInteractiveComponentSize()
              .testTag("sandbox_next_line_button"),
          ) {
            Text(if (isVi) "Tiếp" else "Next")
            Spacer(modifier = Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
          }
        }
      }
    }
  }
}

@Composable
private fun AdGuardDnsTestCard(
  uiState: MainUiState,
  onRunProbe: () -> Unit,
) {
  val isVi = uiState.config.language == AppLanguage.VI
  val probeSummary = uiState.adBlockStats.lastProbeSummary

  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Icon(
          imageVector = Icons.Default.Shield,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.tertiary,
        )
        Text(
          text = if (isVi) "Kiểm tra AdGuard DNS (Chặn quảng cáo)" else "Test AdGuard DNS Ad Blocking",
          style = MaterialTheme.typography.titleMedium,
        )
      }

      Text(
        text = if (isVi) {
          "Gửi truy vấn DNS thực tế tới ${uiState.config.adGuardDnsMode.privateDnsHost} để kiểm tra chặn tên miền quảng cáo (doubleclick.net) và giữ nguyên trang báo (vnexpress.net)."
        } else {
          "Run a live DNS-over-HTTPS query to ${uiState.config.adGuardDnsMode.privateDnsHost} verifying ad blocking (doubleclick.net) vs news resolution (vnexpress.net)."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      FilledTonalButton(
        onClick = onRunProbe,
        modifier = Modifier
          .fillMaxWidth()
          .minimumInteractiveComponentSize()
          .testTag("sandbox_test_adguard_dns_button"),
      ) {
        Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(modifier = Modifier.width(8.dp))
        Text(if (isVi) "Kiểm tra AdGuard DNS ngay" else "Run AdGuard DNS Probe")
      }

      if (!probeSummary.isNullOrBlank()) {
        Surface(
          color = MaterialTheme.colorScheme.tertiaryContainer,
          shape = MaterialTheme.shapes.small,
        ) {
          Text(
            text = probeSummary,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            modifier = Modifier
              .fillMaxWidth()
              .padding(12.dp),
          )
        }
      }
    }
  }
}

@Composable
private fun AiImageReaderCard(
  imageAnalysisState: ImageAnalysisUiState,
  language: AppLanguage,
  onPickPhotoClick: () -> Unit,
  onAnalyzeSampleClick: () -> Unit,
) {
  val isVi = language == AppLanguage.VI
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.tertiary.copy(alpha = 0.55f)),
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
          imageVector = Icons.Default.AutoAwesome,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.tertiary,
        )
        Text(
          text = if (isVi) "Đọc mô tả hình ảnh bằng AI" else "AI Image Vision Reader",
          style = MaterialTheme.typography.titleMedium,
        )
      }

      Text(
        text = if (isVi) {
          "Khi lướt web/đọc báo trên Android 11+, dịch vụ tự chụp vùng ảnh đang chạm và dùng Gemini AI mô tả bằng giọng nói."
        } else {
          "While browsing on Android 11+, the service crops the focused image region and reads a Gemini AI description aloud."
        },
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Button(
          onClick = onPickPhotoClick,
          modifier = Modifier
            .weight(1f)
            .minimumInteractiveComponentSize()
            .testTag("sandbox_pick_image_button"),
        ) {
          Icon(Icons.Default.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(if (isVi) "Chọn ảnh đọc" else "Pick Photo")
        }

        FilledTonalButton(
          onClick = onAnalyzeSampleClick,
          modifier = Modifier
            .weight(1f)
            .minimumInteractiveComponentSize()
            .testTag("sandbox_analyze_sample_image_button"),
        ) {
          Icon(Icons.Default.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(modifier = Modifier.width(6.dp))
          Text(if (isVi) "Đọc ảnh mẫu" else "Sample AI")
        }
      }

      when (imageAnalysisState) {
        is ImageAnalysisUiState.Idle -> Unit
        is ImageAnalysisUiState.Loading -> {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          Text(
            text = if (isVi) "Đang gửi ảnh tới Gemini AI..." else "Analyzing image with Gemini AI...",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        is ImageAnalysisUiState.Streaming -> {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          Text(
            text = imageAnalysisState.text,
            style = MaterialTheme.typography.bodyMedium,
          )
        }
        is ImageAnalysisUiState.Success -> {
          Surface(
            color = MaterialTheme.colorScheme.tertiaryContainer,
            shape = MaterialTheme.shapes.small,
          ) {
            Text(
              text = imageAnalysisState.text,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onTertiaryContainer,
              modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            )
          }
        }
        is ImageAnalysisUiState.Error -> {
          Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = MaterialTheme.shapes.small,
          ) {
            Text(
              text = imageAnalysisState.message,
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onErrorContainer,
              modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            )
          }
        }
      }
    }
  }
}

@Composable
private fun NodeSemanticsInspectorCard(
  semantics: NodeSemantics?,
  language: AppLanguage,
) {
  val isVi = language == AppLanguage.VI
  Card(
    modifier = Modifier.fillMaxWidth(),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(14.dp),
      verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
      Text(
        text = stringResource(if (isVi) R.string.sandbox_last_parsed_vi else R.string.sandbox_last_parsed_en),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
      )
      if (semantics == null) {
        Text(
          text = if (isVi) {
            "Chạm một phần tử bên dưới để xem nhãn, vai trò, trạng thái và gợi ý thao tác."
          } else {
            "Tap any sample node below to inspect label, role, state, and action hint."
          },
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      } else {
        Text(
          text = "\"${semantics.composedPhrase}\"",
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = "label=${semantics.label} | role=${semantics.roleLabel ?: "-"} | state=${semantics.stateLabel ?: "-"} | hint=${semantics.actionHint ?: "-"}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
