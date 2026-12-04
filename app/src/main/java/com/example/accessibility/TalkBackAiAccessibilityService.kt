package com.example.accessibility

import android.accessibilityservice.AccessibilityGestureEvent
import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Rect
import android.os.Build
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.model.AppLanguage
import com.example.model.ImageAnalysisUiState
import com.example.speech.SpeechCoordinator
import com.example.speech.TalkBackEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class TalkBackAiAccessibilityService : AccessibilityService() {

  private var coordinator: SpeechCoordinator? = null
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var imageAnalysisJob: Job? = null
  private var overlayObserverJob: Job? = null
  private var overlayController: RedChunkOverlayController? = null
  @Volatile private var lastHoverY: Int? = null
  @Volatile private var lastHoverEventAtMs: Long = 0L
  @Volatile private var lastForegroundAppPackage: String? = null

  override fun onServiceConnected() {
    super.onServiceConnected()
    TalkBackEngine.setServiceConnected(true)
    val overlay = RedChunkOverlayController(this).also { it.attachIfNeeded() }
    overlayController = overlay

    serviceScope.launch(Dispatchers.IO) {
      val engine = TalkBackEngine.getCoordinator(applicationContext)
      coordinator = engine
      startOverlayObserver(engine)

      val lang = engine.config.value.language
      val greeting = if (lang == AppLanguage.VI) {
        "TalkBack AI đã sẵn sàng"
      } else {
        "TalkBack AI is ready"
      }
      engine.speak(
        text = greeting,
        sourceApp = "TalkBack AI",
        eventType = "SERVICE_CONNECTED",
      )
    }
  }

  private fun startOverlayObserver(engine: SpeechCoordinator) {
    overlayObserverJob?.cancel()
    overlayObserverJob = serviceScope.launch {
      combine(
        TalkBackEngine.readingSession,
        engine.playbackState,
        engine.config,
      ) { session, playback, cfg ->
        Triple(session, playback, cfg)
      }.collect { (session, playback, cfg) ->
        val chunkBounds = session.currentChunk?.bounds
        val showOverlay = cfg.redHighlightOverlayEnabled &&
          session.hasLines &&
          chunkBounds != null &&
          !chunkBounds.isEmpty &&
          (playback.isSpeaking || session.isAutoAdvancing)
        if (showOverlay) {
          val label = if (cfg.language == AppLanguage.VI) {
            "Đoạn ${session.currentLineIndex + 1}/${session.lines.size}"
          } else {
            "Part ${session.currentLineIndex + 1}/${session.lines.size}"
          }
          overlayController?.showChunkBounds(chunkBounds, label)
        } else {
          overlayController?.hide()
        }
      }
    }
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event == null) return
    val engine = coordinator ?: TalkBackEngine.getCoordinator(applicationContext).also {
      coordinator = it
    }
    val config = engine.config.value
    val language = config.language
    val packageName = event.packageName?.toString().orEmpty()
    val ownPackageName = applicationContext.packageName.orEmpty()
    val session = TalkBackEngine.readingSession.value
    val isActivelyReading = session.hasLines &&
      (engine.playbackState.value.isSpeaking || session.isAutoAdvancing)

    if (WindowAnnouncementFilter.shouldIgnoreOwnAppEvent(
        packageName = packageName,
        ownPackageName = ownPackageName,
        eventType = event.eventType,
        isActivelyReading = isActivelyReading,
      )
    ) {
      return
    }

    if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
      WindowAnnouncementFilter.isExternalTrackablePackage(packageName, ownPackageName)
    ) {
      lastForegroundAppPackage = packageName
    }

    val appLabel = resolveFriendlyAppName(packageName)

    when (event.eventType) {
      AccessibilityEvent.TYPE_VIEW_HOVER_ENTER -> {
        val now = android.os.SystemClock.uptimeMillis()
        if (now - lastHoverEventAtMs < HOVER_THROTTLE_MS) return
        lastHoverEventAtMs = now
        val hoverNode = event.source ?: return
        try {
          val rect = Rect()
          hoverNode.getBoundsInScreen(rect)
          if (!rect.isEmpty) {
            lastHoverY = rect.centerY()
          }
        } finally {
          @Suppress("DEPRECATION")
          hoverNode.recycle()
        }
      }

      AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED,
      AccessibilityEvent.TYPE_VIEW_FOCUSED,
      AccessibilityEvent.TYPE_VIEW_LONG_CLICKED,
      AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> {
        val isLongPressEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED ||
          event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
        val source = event.source ?: return
        try {
          val nodeBounds = Rect()
          source.getBoundsInScreen(nodeBounds)
          val semantics = NodeDescriptionBuilder.build(source, language)
          val eventLabel = when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> "LONG_PRESS"
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> "TEXT_HOLD"
            AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED -> "A11Y_FOCUS"
            else -> "VIEW_FOCUS"
          }

          if (semantics == null) {
            // If focus/long-press landed on a browser/WebView container with child paragraphs, split into chunks
            if ((event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED || isLongPressEvent) &&
              config.splitLineReadingEnabled &&
              source.childCount > 0 &&
              ArticleLineSplitter.isArticleOrWebContext(
                packageName = packageName,
                className = source.className?.toString(),
                rawText = "web_container_placeholder",
              )
            ) {
              val isSocial = ArticleLineSplitter.isSocialFeedPackage(packageName)
              val root = rootInActiveWindow
              val queue = try {
                ArticleLineSplitter.collectArticleQueueFromFocus(
                  sourceNode = source,
                  sourceText = "",
                  sourceBounds = nodeBounds,
                  touchY = lastHoverY,
                  rootNode = root,
                  includeFollowingNodes = !isLongPressEvent && config.continuousArticleReading,
                  filterAdNoise = config.adGuardDnsEnabled,
                  isSocialContext = isSocial,
                )
              } finally {
                if (root != null) {
                  @Suppress("DEPRECATION")
                  root.recycle()
                }
              }
              if (queue.lines.isNotEmpty()) {
                TalkBackEngine.startReadingFromLine(
                  coordinator = engine,
                  sourceApp = appLabel,
                  lines = queue.lines,
                  startIndex = queue.startIndex,
                  continuous = !isLongPressEvent && config.continuousArticleReading,
                  eventTypePrefix = if (isLongPressEvent) "LONG_PRESS_CHUNK" else "ARTICLE_CHUNK",
                  chunks = queue.chunks,
                )
              }
            }
            return
          }

          if (semantics.isImageNode) {
            if (isLongPressEvent) return
            TalkBackEngine.clearReadingSession()
            val initialPhrase = if (semantics.label.isNotBlank()) {
              semantics.composedPhrase
            } else if (language == AppLanguage.VI) {
              "Hình ảnh, đang đọc nội dung"
            } else {
              "Image, analyzing"
            }
            engine.speak(
              text = initialPhrase,
              sourceApp = appLabel,
              eventType = eventLabel,
              semantics = semantics,
            )
            if (config.aiImageReadingEnabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
              analyzeFocusedImageNode(nodeBounds, appLabel, language, engine)
            }
            return
          }

          val rawBodyText = semantics.label.ifBlank { semantics.composedPhrase }
          val isSocial = ArticleLineSplitter.isSocialFeedPackage(packageName)
          val isArticleOrWeb = ArticleLineSplitter.isArticleOrWebContext(
            packageName = packageName,
            className = source.className?.toString(),
            rawText = rawBodyText,
          )
          // Ignore selection change noise in editable text inputs unless it's an article/web/social paragraph
          if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED &&
            (source.isEditable || !isArticleOrWeb)
          ) {
            return
          }

          val shouldSplitLines = config.splitLineReadingEnabled && isArticleOrWeb

          if (shouldSplitLines) {
            val root = rootInActiveWindow
            val queue = try {
              ArticleLineSplitter.collectArticleQueueFromFocus(
                sourceNode = source,
                sourceText = rawBodyText,
                sourceBounds = nodeBounds,
                touchY = lastHoverY,
                rootNode = root,
                includeFollowingNodes = !isLongPressEvent && config.continuousArticleReading,
                filterAdNoise = config.adGuardDnsEnabled,
                isSocialContext = isSocial,
              )
            } finally {
              if (root != null) {
                @Suppress("DEPRECATION")
                root.recycle()
              }
            }

            val isArticleBody = isLongPressEvent ||
              queue.lines.size > 1 ||
              (isSocial && rawBodyText.length >= 14 && !ArticleLineSplitter.isSocialUiNoise(rawBodyText)) ||
              (rawBodyText.length >= 40 && semantics.roleLabel == null)
            if (isArticleBody && queue.lines.isNotEmpty()) {
              TalkBackEngine.startReadingFromLine(
                coordinator = engine,
                sourceApp = appLabel,
                lines = queue.lines,
                startIndex = queue.startIndex,
                continuous = !isLongPressEvent && config.continuousArticleReading,
                eventTypePrefix = if (isLongPressEvent) "LONG_PRESS_CHUNK" else "ARTICLE_CHUNK",
                semantics = semantics,
                chunks = queue.chunks,
              )
              return
            }
          }

          if (isLongPressEvent && rawBodyText.length < 20) return

          TalkBackEngine.clearReadingSession()
          engine.speak(
            text = semantics.composedPhrase,
            sourceApp = appLabel,
            eventType = eventLabel,
            semantics = semantics,
          )
        } finally {
          @Suppress("DEPRECATION")
          source.recycle()
        }
      }

      AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
        val eventTexts = event.text.mapNotNull { it?.toString()?.trim() }
        if (WindowAnnouncementFilter.shouldIgnoreWindowChange(
            packageName = packageName,
            ownPackageName = ownPackageName,
            className = event.className?.toString(),
            lastForegroundPackage = lastForegroundAppPackage,
            isActivelyReading = isActivelyReading,
            eventTexts = eventTexts,
          )
        ) {
          return
        }
        if (WindowAnnouncementFilter.isExternalTrackablePackage(packageName, ownPackageName)) {
          lastForegroundAppPackage = packageName
        }
        TalkBackEngine.clearReadingSession()
        val windowTitle = extractWindowTitle(event)
        if (!windowTitle.isNullOrBlank()) {
          val announcement = if (language == AppLanguage.VI) {
            "Màn hình $windowTitle"
          } else {
            "Screen $windowTitle"
          }
          engine.speak(
            text = announcement,
            sourceApp = appLabel,
            eventType = "WINDOW_CHANGED",
          )
        }
      }
    }
  }

  private fun analyzeFocusedImageNode(
    nodeBounds: Rect,
    appLabel: String,
    language: AppLanguage,
    engine: SpeechCoordinator,
  ) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R || nodeBounds.isEmpty) return

    imageAnalysisJob?.cancel()
    TalkBackEngine.updateImageAnalysisState(ImageAnalysisUiState.Loading)

    takeScreenshot(
      Display.DEFAULT_DISPLAY,
      mainExecutor,
      object : TakeScreenshotCallback {
        override fun onSuccess(screenshot: ScreenshotResult) {
          val hardwareBuffer = screenshot.hardwareBuffer
          val colorSpace = screenshot.colorSpace
          val hwBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, colorSpace)
          val softFull = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
          hwBitmap?.recycle()
          hardwareBuffer.close()

          if (softFull == null) {
            TalkBackEngine.updateImageAnalysisState(
              ImageAnalysisUiState.Error("Screenshot bitmap unavailable"),
            )
            return
          }

          val clamped = Rect(
            nodeBounds.left.coerceIn(0, softFull.width - 1),
            nodeBounds.top.coerceIn(0, softFull.height - 1),
            nodeBounds.right.coerceIn(1, softFull.width),
            nodeBounds.bottom.coerceIn(1, softFull.height),
          )
          val cropped = if (clamped.width() >= 12 && clamped.height() >= 12) {
            Bitmap.createBitmap(softFull, clamped.left, clamped.top, clamped.width(), clamped.height())
          } else {
            softFull.copy(Bitmap.Config.ARGB_8888, false)
          }
          softFull.recycle()

          imageAnalysisJob = serviceScope.launch(Dispatchers.IO) {
            try {
              val description = TalkBackEngine.getImageAnalyzer().describeImage(
                bitmap = cropped,
                language = language,
                onStreamChunk = { partial ->
                  TalkBackEngine.updateImageAnalysisState(ImageAnalysisUiState.Streaming(partial))
                },
              )
              if (description.isNotBlank()) {
                TalkBackEngine.updateImageAnalysisState(ImageAnalysisUiState.Success(description))
                val prefix = if (language == AppLanguage.VI) "Mô tả ảnh: " else "Image: "
                engine.speak(
                  text = "$prefix$description",
                  sourceApp = appLabel,
                  eventType = "AI_IMAGE_READ",
                )
              } else {
                TalkBackEngine.updateImageAnalysisState(
                  ImageAnalysisUiState.Error("Empty AI image description"),
                )
              }
            } catch (e: CancellationException) {
              throw e
            } catch (e: Exception) {
              Log.e(TAG, "AI image description failed", e)
              TalkBackEngine.updateImageAnalysisState(
                ImageAnalysisUiState.Error(e.localizedMessage ?: "AI image analysis failed"),
              )
            } finally {
              cropped.recycle()
            }
          }
        }

        override fun onFailure(errorCode: Int) {
          Log.w(TAG, "takeScreenshot failed with code $errorCode")
          TalkBackEngine.updateImageAnalysisState(
            ImageAnalysisUiState.Error("Screenshot capture unavailable (code $errorCode)"),
          )
        }
      },
    )
  }

  override fun onGesture(gestureEvent: AccessibilityGestureEvent): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
      return handleGestureId(gestureEvent.gestureId)
    }
    return super.onGesture(gestureEvent)
  }

  @Deprecated("Deprecated in Java")
  override fun onGesture(gestureId: Int): Boolean {
    return handleGestureId(gestureId) || super.onGesture(gestureId)
  }

  private fun handleGestureId(gestureId: Int): Boolean {
    val engine = coordinator
    return when (gestureId) {
      GESTURE_SWIPE_RIGHT -> {
        if (engine == null || !TalkBackEngine.stepReadingLine(engine, +1)) {
          TalkBackEngine.clearReadingSession()
          moveFocus(forward = true)
        }
        true
      }
      GESTURE_SWIPE_LEFT -> {
        if (engine == null || !TalkBackEngine.stepReadingLine(engine, -1)) {
          TalkBackEngine.clearReadingSession()
          moveFocus(forward = false)
        }
        true
      }
      GESTURE_SWIPE_DOWN, GESTURE_2_FINGER_SINGLE_TAP -> {
        imageAnalysisJob?.cancel()
        TalkBackEngine.stopContinuousReading()
        engine?.stop()
        true
      }
      else -> false
    }
  }

  private fun moveFocus(forward: Boolean) {
    val root = rootInActiveWindow ?: return
    val focusableNodes = mutableListOf<AccessibilityNodeInfo>()
    try {
      collectFocusableNodes(root, focusableNodes)
      if (focusableNodes.isEmpty()) return

      val currentIdx = focusableNodes.indexOfFirst { it.isAccessibilityFocused }
      val nextIdx = when {
        currentIdx == -1 -> if (forward) 0 else focusableNodes.lastIndex
        forward -> (currentIdx + 1) % focusableNodes.size
        else -> (currentIdx - 1 + focusableNodes.size) % focusableNodes.size
      }
      focusableNodes[nextIdx].performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
    } finally {
      focusableNodes.forEach { node ->
        if (node !== root) {
          @Suppress("DEPRECATION")
          node.recycle()
        }
      }
      @Suppress("DEPRECATION")
      root.recycle()
    }
  }

  private fun collectFocusableNodes(
    node: AccessibilityNodeInfo,
    out: MutableList<AccessibilityNodeInfo>,
  ) {
    if (!node.isVisibleToUser) return
    val hasContent = !node.contentDescription.isNullOrBlank() || !node.text.isNullOrBlank()
    if ((node.isFocusable || node.isClickable) && hasContent) {
      out.add(node)
    }
    for (i in 0 until node.childCount) {
      val child = node.getChild(i) ?: continue
      collectFocusableNodes(child, out)
      if (!out.contains(child)) {
        @Suppress("DEPRECATION")
        child.recycle()
      }
    }
  }

  private fun extractWindowTitle(event: AccessibilityEvent): String? {
    val eventText = event.text
      .mapNotNull { it?.toString()?.trim() }
      .firstOrNull { it.isNotBlank() }
    if (!eventText.isNullOrBlank()) return eventText

    val root = rootInActiveWindow
    if (root != null) {
      try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
          val paneTitle = root.paneTitle?.toString()?.trim()
          if (!paneTitle.isNullOrBlank()) return paneTitle
        }
      } finally {
        @Suppress("DEPRECATION")
        root.recycle()
      }
    }
    val pkg = event.packageName?.toString().orEmpty()
    return resolveFriendlyAppName(pkg).takeIf { it.isNotBlank() }
  }

  private fun resolveFriendlyAppName(packageName: String): String {
    if (packageName.isBlank()) return "Android"
    return when {
      packageName.contains("zalo", ignoreCase = true) -> "Zalo"
      packageName.contains("chrome", ignoreCase = true) -> "Chrome"
      packageName.contains("twitter", ignoreCase = true) -> "X"
      packageName.contains("barcelona", ignoreCase = true) ||
        packageName.contains("threads", ignoreCase = true) -> "Threads"
      packageName.contains("settings", ignoreCase = true) -> "Settings"
      packageName.contains("launcher", ignoreCase = true) -> "Launcher"
      packageName == applicationContext.packageName -> "TalkBack AI"
      else -> {
        runCatching {
          val appInfo = packageManager.getApplicationInfo(packageName, 0)
          packageManager.getApplicationLabel(appInfo).toString()
        }.getOrElse { packageName.substringAfterLast('.') }
      }
    }
  }

  override fun onInterrupt() {
    imageAnalysisJob?.cancel()
    TalkBackEngine.stopContinuousReading()
    overlayController?.hide()
    coordinator?.stop()
  }

  override fun onDestroy() {
    imageAnalysisJob?.cancel()
    overlayObserverJob?.cancel()
    overlayController?.destroyImmediate()
    overlayController = null
    serviceScope.cancel()
    TalkBackEngine.shutdownOnServiceDestroy()
    coordinator = null
    super.onDestroy()
  }

  companion object {
    private const val TAG = "TalkBackAiService"
    private const val HOVER_THROTTLE_MS = 45L
  }
}
