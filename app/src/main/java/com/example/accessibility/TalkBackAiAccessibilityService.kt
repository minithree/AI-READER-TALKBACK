package com.example.accessibility

import android.accessibilityservice.AccessibilityGestureEvent
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import android.util.Log
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.model.AppLanguage
import com.example.model.AssistMode
import com.example.model.CoordinatorConfig
import com.example.model.ImageAnalysisUiState
import com.example.speech.SpeechCoordinator
import com.example.speech.TalkBackEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class TalkBackAiAccessibilityService : AccessibilityService(), FloatingAssistSidebarController.Callbacks {

  private var coordinator: SpeechCoordinator? = null
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
  private var imageAnalysisJob: Job? = null
  private var overlayObserverJob: Job? = null
  private var configObserverJob: Job? = null
  private var scrollReadJob: Job? = null
  private var overlayController: RedChunkOverlayController? = null
  private var sidebarController: FloatingAssistSidebarController? = null
  @Volatile private var lastHoverY: Int? = null
  @Volatile private var lastHoverEventAtMs: Long = 0L
  @Volatile private var lastForegroundAppPackage: String? = null
  @Volatile private var lastTouchExploreApplied: Boolean? = null

  private data class OverlayRenderKey(
    val show: Boolean,
    val bounds: com.example.model.ChunkBounds?,
    val label: String?,
  )

  private data class SidebarRenderKey(
    val visible: Boolean,
    val language: AppLanguage,
    val assistMode: AssistMode,
    val isSpeaking: Boolean,
    val touchExplore: Boolean,
    val rightEdge: Boolean,
  )

  override fun onServiceConnected() {
    super.onServiceConnected()
    TalkBackEngine.setServiceConnected(true)
    overlayController = RedChunkOverlayController(this).also { it.attachIfNeeded() }
    sidebarController = FloatingAssistSidebarController(this, this)

    serviceScope.launch(Dispatchers.IO) {
      val engine = TalkBackEngine.getCoordinator(applicationContext)
      coordinator = engine
      startOverlayObserver(engine)
      startConfigAndSidebarObserver(engine)

      val lang = engine.config.value.language
      val greeting = if (lang == AppLanguage.VI) {
        "TalkBack AI sẵn sàng"
      } else {
        "TalkBack AI ready"
      }
      engine.speak(
        text = greeting,
        sourceApp = "TalkBack AI",
        eventType = "SERVICE_CONNECTED",
      )
    }
  }

  private fun startConfigAndSidebarObserver(engine: SpeechCoordinator) {
    configObserverJob?.cancel()
    configObserverJob = serviceScope.launch {
      combine(
        engine.config,
        engine.playbackState.map { it.isSpeaking }.distinctUntilChanged(),
      ) { cfg, isSpeaking ->
        val showSidebar = cfg.floatingSidebarEnabled && cfg.assistMode == AssistMode.DEEP_ASSIST
        val touchExploreActive = cfg.assistMode == AssistMode.DEEP_ASSIST && cfg.touchExplorationEnabled
        Triple(cfg, showSidebar, SidebarRenderKey(
          visible = showSidebar,
          language = cfg.language,
          assistMode = cfg.assistMode,
          isSpeaking = isSpeaking,
          touchExplore = touchExploreActive,
          rightEdge = cfg.sidebarOnRightEdge,
        ))
      }.distinctUntilChanged().collect { (cfg, _, sidebarKey) ->
        applyDynamicServiceFlags(cfg)
        sidebarController?.updateState(
          visible = sidebarKey.visible,
          language = sidebarKey.language,
          assistMode = sidebarKey.assistMode,
          isSpeaking = sidebarKey.isSpeaking,
          touchExplorationEnabled = sidebarKey.touchExplore,
          rightEdge = sidebarKey.rightEdge,
        )
      }
    }
  }

  private fun applyDynamicServiceFlags(cfg: CoordinatorConfig) {
    val wantTouchExplore = cfg.assistMode == AssistMode.DEEP_ASSIST && cfg.touchExplorationEnabled
    if (lastTouchExploreApplied == wantTouchExplore) return
    lastTouchExploreApplied = wantTouchExplore

    runCatching {
      val info = serviceInfo ?: return@runCatching
      var flags = info.flags and AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE.inv()
      flags = flags and AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS.inv()
      if (wantTouchExplore) {
        flags = flags or AccessibilityServiceInfo.FLAG_REQUEST_TOUCH_EXPLORATION_MODE
      }
      info.flags = flags
      serviceInfo = info
    }.onFailure { e ->
      Log.w(TAG, "Unable to update serviceInfo flags", e)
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
        val chunkBounds = session.currentChunk?.bounds
        val showOverlay = cfg.redHighlightOverlayEnabled &&
          session.hasLines &&
          chunkBounds != null &&
          !chunkBounds.isEmpty &&
          (playback.isSpeaking || session.isAutoAdvancing)
        val label = if (showOverlay) {
          if (cfg.language == AppLanguage.VI) {
            "Đoạn ${session.currentLineIndex + 1}/${session.lines.size}"
          } else {
            "Part ${session.currentLineIndex + 1}/${session.lines.size}"
          }
        } else {
          null
        }
        OverlayRenderKey(showOverlay, if (showOverlay) chunkBounds else null, label)
      }.distinctUntilChanged().collect { key ->
        if (key.show) {
          overlayController?.showChunkBounds(key.bounds, key.label)
        } else {
          overlayController?.hide()
        }
      }
    }
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    if (event == null) return
    val engine = coordinator ?: return
    val config = engine.config.value
    val language = config.language
    val isDeepAssist = config.assistMode == AssistMode.DEEP_ASSIST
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
        if (!isDeepAssist || !config.touchExplorationEnabled) return
        val now = SystemClock.uptimeMillis()
        if (now - lastHoverEventAtMs < HOVER_THROTTLE_MS) return
        lastHoverEventAtMs = now
        val hoverNode = event.source ?: return
        try {
          val rect = Rect()
          runCatching { hoverNode.getBoundsInScreen(rect) }
          if (!rect.isEmpty) {
            lastHoverY = rect.centerY()
          }
        } finally {
          @Suppress("DEPRECATION")
          runCatching { hoverNode.recycle() }
        }
      }

      AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED,
      AccessibilityEvent.TYPE_VIEW_FOCUSED,
      AccessibilityEvent.TYPE_VIEW_LONG_CLICKED,
      AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED,
      AccessibilityEvent.TYPE_VIEW_CLICKED -> {
        val isClickEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_CLICKED
        if (isClickEvent && config.touchExplorationEnabled) {
          // Under touch exploration, taps trigger accessibility focus separately.
          return
        }
        // In lightweight Read-Only mode, skip noisy button/view focus chatter unless deep assist is active.
        if (!isDeepAssist && event.eventType == AccessibilityEvent.TYPE_VIEW_FOCUSED) {
          return
        }

        val isLongPressEvent = event.eventType == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED ||
          event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED
        val source = event.source ?: return
        try {
          val nodeBounds = Rect()
          runCatching { source.getBoundsInScreen(nodeBounds) }
          val semantics = runCatching { NodeDescriptionBuilder.build(source, language) }.getOrNull()
          val eventLabel = when (event.eventType) {
            AccessibilityEvent.TYPE_VIEW_LONG_CLICKED -> "LONG_PRESS"
            AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED -> "TEXT_HOLD"
            AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED -> "A11Y_FOCUS"
            AccessibilityEvent.TYPE_VIEW_CLICKED -> "TAP_READ"
            else -> "VIEW_FOCUS"
          }

          if (semantics == null) {
            if (isClickEvent) return
            val childCount = runCatching { source.childCount }.getOrDefault(0)
            if ((event.eventType == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED || isLongPressEvent) &&
              config.splitLineReadingEnabled &&
              childCount > 0 &&
              ArticleLineSplitter.isArticleOrWebContext(
                packageName = packageName,
                className = source.className?.toString(),
                rawText = "web_container_placeholder",
              )
            ) {
              val isSocial = ArticleLineSplitter.isSocialFeedPackage(packageName)
              val root = runCatching { rootInActiveWindow }.getOrNull()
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
                  runCatching { root.recycle() }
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
            if (isLongPressEvent || isClickEvent) return
            if (!isDeepAssist && semantics.label.isBlank() && !config.aiImageReadingEnabled) return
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
          // Ignore selection change noise in editable inputs unless reading an article/social post
          if (event.eventType == AccessibilityEvent.TYPE_VIEW_TEXT_SELECTION_CHANGED &&
            (runCatching { source.isEditable }.getOrDefault(false) || !isArticleOrWeb)
          ) {
            return
          }

          // When Touch Exploration is OFF, normal taps only trigger reading for substantive prose blocks
          if (isClickEvent) {
            val isEditable = runCatching { source.isEditable }.getOrDefault(false)
            if (isEditable || !config.splitLineReadingEnabled || !isArticleOrWeb ||
              rawBodyText.length < 24 || ArticleLineSplitter.isSocialUiNoise(rawBodyText)
            ) {
              return
            }
          }

          val shouldSplitLines = config.splitLineReadingEnabled && isArticleOrWeb

          if (shouldSplitLines) {
            val root = runCatching { rootInActiveWindow }.getOrNull()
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
                runCatching { root.recycle() }
              }
            }

            val isArticleBody = isLongPressEvent ||
              isClickEvent ||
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

          if (isClickEvent || (isLongPressEvent && rawBodyText.length < 20)) return
          if (!isDeepAssist && event.eventType != AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED) return

          TalkBackEngine.clearReadingSession()
          engine.speak(
            text = semantics.composedPhrase,
            sourceApp = appLabel,
            eventType = eventLabel,
            semantics = semantics,
          )
        } finally {
          @Suppress("DEPRECATION")
          runCatching { source.recycle() }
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
        if (!isDeepAssist) return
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

  // --- Floating Sidebar Callbacks ---

  override fun onReadScreen() {
    readCurrentScreenArticle()
  }

  override fun onToggleStopOrResume() {
    val engine = coordinator ?: return
    val isSpeaking = engine.playbackState.value.isSpeaking
    val session = TalkBackEngine.readingSession.value
    if (isSpeaking || session.isAutoAdvancing) {
      imageAnalysisJob?.cancel()
      scrollReadJob?.cancel()
      TalkBackEngine.stopContinuousReading()
      engine.stop()
    } else if (session.hasLines) {
      TalkBackEngine.startReadingFromLine(
        coordinator = engine,
        sourceApp = session.sourceApp,
        lines = session.lines,
        startIndex = session.currentLineIndex,
        continuous = engine.config.value.continuousArticleReading,
        eventTypePrefix = "SIDEBAR_RESUME",
        chunks = session.chunks,
      )
    } else {
      readCurrentScreenArticle()
    }
  }

  override fun onStepChunk(delta: Int) {
    val engine = coordinator ?: return
    if (!TalkBackEngine.stepReadingLine(engine, delta)) {
      readCurrentScreenArticle()
    }
  }

  override fun onScrollAndRead() {
    scrollReadJob?.cancel()
    val metrics = resources.displayMetrics
    val cx = metrics.widthPixels * 0.45f
    val startY = metrics.heightPixels * 0.72f
    val endY = metrics.heightPixels * 0.25f

    val path = Path().apply {
      moveTo(cx, startY)
      lineTo(cx, endY)
    }
    val stroke = GestureDescription.StrokeDescription(path, 0L, 280L)
    val gesture = GestureDescription.Builder().addStroke(stroke).build()
    dispatchGesture(
      gesture,
      object : GestureResultCallback() {
        override fun onCompleted(gestureDescription: GestureDescription?) {
          scrollReadJob = serviceScope.launch {
            delay(380L)
            readCurrentScreenArticle()
          }
        }
      },
      null,
    )
  }

  override fun onDescribeScreenAi() {
    val engine = coordinator ?: return
    val lang = engine.config.value.language
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
      engine.speak(
        text = if (lang == AppLanguage.VI) {
          "Tính năng chụp đọc ảnh AI cần Android 11 trở lên"
        } else {
          "AI screen reader requires Android 11 or newer"
        },
        sourceApp = "TalkBack AI",
        eventType = "SIDEBAR_AI",
      )
      return
    }
    val metrics = resources.displayMetrics
    val fullRect = Rect(0, 0, metrics.widthPixels, metrics.heightPixels)
    engine.speak(
      text = if (lang == AppLanguage.VI) "Đang phân tích hình ảnh màn hình" else "Analyzing screen image",
      sourceApp = "TalkBack AI",
      eventType = "SIDEBAR_AI",
    )
    analyzeFocusedImageNode(fullRect, "TalkBack AI", lang, engine)
  }

  override fun onToggleTouchExploration() {
    val engine = coordinator ?: return
    engine.updateConfig { cfg ->
      val next = !cfg.touchExplorationEnabled
      cfg.copy(
        assistMode = if (next) AssistMode.DEEP_ASSIST else cfg.assistMode,
        touchExplorationEnabled = next,
      )
    }
    val nowOn = engine.config.value.touchExplorationEnabled
    val isVi = engine.config.value.language == AppLanguage.VI
    engine.speak(
      text = if (isVi) {
        if (nowOn) "Đã bật khám phá chạm" else "Đã tắt khám phá chạm để lướt mượt"
      } else {
        if (nowOn) "Touch exploration enabled" else "Touch exploration disabled"
      },
      sourceApp = "TalkBack AI",
      eventType = "MODE_TOGGLE",
    )
  }

  override fun onGlobalBack() {
    performGlobalAction(GLOBAL_ACTION_BACK)
  }

  override fun onGlobalHome() {
    performGlobalAction(GLOBAL_ACTION_HOME)
  }

  override fun onToggleAssistMode() {
    val engine = coordinator ?: return
    engine.updateConfig { cfg ->
      val nextMode = if (cfg.assistMode == AssistMode.DEEP_ASSIST) {
        AssistMode.READ_ONLY
      } else {
        AssistMode.DEEP_ASSIST
      }
      cfg.copy(
        assistMode = nextMode,
        touchExplorationEnabled = if (nextMode == AssistMode.READ_ONLY) false else cfg.touchExplorationEnabled,
      )
    }
    val mode = engine.config.value.assistMode
    val isVi = engine.config.value.language == AppLanguage.VI
    engine.speak(
      text = if (isVi) {
        if (mode == AssistMode.READ_ONLY) "Chế độ chỉ đọc mượt" else "Chế độ hỗ trợ sâu"
      } else {
        if (mode == AssistMode.READ_ONLY) "Read-only mode" else "Deep assist mode"
      },
      sourceApp = "TalkBack AI",
      eventType = "MODE_SWITCH",
    )
  }

  private fun readCurrentScreenArticle() {
    val engine = coordinator ?: return
    val root = runCatching { rootInActiveWindow }.getOrNull() ?: return
    val pkg = runCatching { root.packageName?.toString().orEmpty() }.getOrDefault("")
    val ownPkg = applicationContext.packageName.orEmpty()
    val effectivePkg = if (pkg.isBlank() || pkg == ownPkg) {
      lastForegroundAppPackage.orEmpty()
    } else {
      pkg
    }
    val appLabel = resolveFriendlyAppName(effectivePkg)
    val isSocial = ArticleLineSplitter.isSocialFeedPackage(effectivePkg)
    val cfg = engine.config.value

    val queue = try {
      ArticleLineSplitter.collectVisibleScreenQueue(
        rootNode = root,
        filterAdNoise = cfg.adGuardDnsEnabled,
        isSocialContext = isSocial,
      )
    } finally {
      @Suppress("DEPRECATION")
      runCatching { root.recycle() }
    }

    if (queue.lines.isNotEmpty()) {
      TalkBackEngine.startReadingFromLine(
        coordinator = engine,
        sourceApp = appLabel,
        lines = queue.lines,
        startIndex = queue.startIndex,
        continuous = cfg.continuousArticleReading,
        eventTypePrefix = "SIDEBAR_READ",
        chunks = queue.chunks,
      )
    } else {
      val isVi = cfg.language == AppLanguage.VI
      engine.speak(
        text = if (isVi) "Không tìm thấy đoạn văn bản để đọc" else "No readable text found on screen",
        sourceApp = appLabel,
        eventType = "SIDEBAR_EMPTY",
      )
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

    runCatching {
      takeScreenshot(
        Display.DEFAULT_DISPLAY,
        mainExecutor,
        object : TakeScreenshotCallback {
          override fun onSuccess(screenshot: ScreenshotResult) {
            if (!serviceScope.isActive) {
              runCatching { screenshot.hardwareBuffer.close() }
              return
            }
            val hardwareBuffer = screenshot.hardwareBuffer
            val colorSpace = screenshot.colorSpace
            var softFull: Bitmap? = null
            var hwBitmap: Bitmap? = null
            try {
              hwBitmap = Bitmap.wrapHardwareBuffer(hardwareBuffer, colorSpace)
              softFull = hwBitmap?.copy(Bitmap.Config.ARGB_8888, false)
            } finally {
              runCatching { hwBitmap?.recycle() }
              runCatching { hardwareBuffer.close() }
            }

            val full = softFull
            if (full == null || full.width < 2 || full.height < 2) {
              runCatching { full?.recycle() }
              TalkBackEngine.updateImageAnalysisState(
                ImageAnalysisUiState.Error("Screenshot bitmap unavailable"),
              )
              return
            }

            val clamped = Rect(
              nodeBounds.left.coerceIn(0, full.width - 1),
              nodeBounds.top.coerceIn(0, full.height - 1),
              nodeBounds.right.coerceIn(1, full.width),
              nodeBounds.bottom.coerceIn(1, full.height),
            )
            val cropped = try {
              if (clamped.width() >= 12 && clamped.height() >= 12) {
                Bitmap.createBitmap(full, clamped.left, clamped.top, clamped.width(), clamped.height())
              } else {
                full.copy(Bitmap.Config.ARGB_8888, false)
              }
            } finally {
              runCatching { full.recycle() }
            }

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
                runCatching { cropped.recycle() }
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
    }.onFailure { e ->
      Log.e(TAG, "takeScreenshot threw", e)
      TalkBackEngine.updateImageAnalysisState(
        ImageAnalysisUiState.Error(e.localizedMessage ?: "Screenshot failed"),
      )
    }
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
        scrollReadJob?.cancel()
        TalkBackEngine.stopContinuousReading()
        engine?.stop()
        true
      }
      else -> false
    }
  }

  private fun moveFocus(forward: Boolean) {
    val root = runCatching { rootInActiveWindow }.getOrNull() ?: return
    val focusableNodes = mutableListOf<AccessibilityNodeInfo>()
    try {
      collectFocusableNodes(root, focusableNodes, depth = 0)
      if (focusableNodes.isEmpty()) return

      val currentIdx = focusableNodes.indexOfFirst { runCatching { it.isAccessibilityFocused }.getOrDefault(false) }
      val nextIdx = when {
        currentIdx == -1 -> if (forward) 0 else focusableNodes.lastIndex
        forward -> (currentIdx + 1) % focusableNodes.size
        else -> (currentIdx - 1 + focusableNodes.size) % focusableNodes.size
      }
      runCatching {
        focusableNodes[nextIdx].performAction(AccessibilityNodeInfo.ACTION_ACCESSIBILITY_FOCUS)
      }
    } finally {
      focusableNodes.forEach { node ->
        if (node !== root) {
          @Suppress("DEPRECATION")
          runCatching { node.recycle() }
        }
      }
      @Suppress("DEPRECATION")
      runCatching { root.recycle() }
    }
  }

  private fun collectFocusableNodes(
    node: AccessibilityNodeInfo,
    out: MutableList<AccessibilityNodeInfo>,
    depth: Int,
  ) {
    if (out.size >= 80 || depth > 20) return
    if (!runCatching { node.isVisibleToUser }.getOrDefault(false)) return
    val hasContent = !node.contentDescription.isNullOrBlank() || !node.text.isNullOrBlank()
    if ((node.isFocusable || node.isClickable) && hasContent) {
      out.add(node)
    }
    val count = runCatching { node.childCount }.getOrDefault(0)
    for (i in 0 until count) {
      if (out.size >= 80) break
      val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
      collectFocusableNodes(child, out, depth + 1)
      if (!out.contains(child)) {
        @Suppress("DEPRECATION")
        runCatching { child.recycle() }
      }
    }
  }

  private fun extractWindowTitle(event: AccessibilityEvent): String? {
    val eventText = event.text
      .mapNotNull { it?.toString()?.trim() }
      .firstOrNull { it.isNotBlank() }
    if (!eventText.isNullOrBlank()) return eventText

    val root = runCatching { rootInActiveWindow }.getOrNull()
    if (root != null) {
      try {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
          val paneTitle = root.paneTitle?.toString()?.trim()
          if (!paneTitle.isNullOrBlank()) return paneTitle
        }
      } finally {
        @Suppress("DEPRECATION")
        runCatching { root.recycle() }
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
    scrollReadJob?.cancel()
    TalkBackEngine.stopContinuousReading()
    overlayController?.hide()
    coordinator?.stop()
  }

  override fun onDestroy() {
    imageAnalysisJob?.cancel()
    scrollReadJob?.cancel()
    overlayObserverJob?.cancel()
    configObserverJob?.cancel()
    overlayController?.destroyImmediate()
    overlayController = null
    sidebarController?.destroyImmediate()
    sidebarController = null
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
