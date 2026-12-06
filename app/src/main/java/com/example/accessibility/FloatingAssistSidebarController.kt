package com.example.accessibility

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.example.model.AppLanguage
import com.example.model.AssistMode
import kotlin.math.abs

/**
 * Lightweight native WindowManager floating edge sidebar ("Thanh bên cảm ứng")
 * for zero-lag reading, scrolling, AI vision, and system navigation controls.
 */
class FloatingAssistSidebarController(
  private val context: Context,
  private val callbacks: Callbacks,
) {

  interface Callbacks {
    fun onReadScreen()
    fun onToggleStopOrResume()
    fun onStepChunk(delta: Int)
    fun onScrollAndRead()
    fun onDescribeScreenAi()
    fun onToggleTouchExploration()
    fun onGlobalBack()
    fun onGlobalHome()
    fun onToggleAssistMode()
  }

  private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
  private val mainHandler = Handler(Looper.getMainLooper())
  private val density = context.resources.displayMetrics.density
  private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop

  private val rootContainer = FrameLayout(context).apply {
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    visibility = View.GONE
  }

  private val layoutParams = WindowManager.LayoutParams(
    WindowManager.LayoutParams.WRAP_CONTENT,
    WindowManager.LayoutParams.WRAP_CONTENT,
    WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
      WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
    PixelFormat.TRANSLUCENT,
  ).apply {
    gravity = Gravity.TOP or Gravity.END
    x = 0
    y = (180 * density).toInt()
    title = SIDEBAR_WINDOW_TITLE
  }

  private var isAttached = false
  private var isVisible = false
  private var isExpanded = false
  private var currentLanguage = AppLanguage.VI
  private var currentMode = AssistMode.DEEP_ASSIST
  private var isSpeakingNow = false
  private var touchExploreOn = false
  private var onRightEdge = true

  private var handleDotView: View? = null
  private var modeButton: TextView? = null
  private var readPageButton: TextView? = null
  private var playStopButton: TextView? = null
  private var prevButton: TextView? = null
  private var nextButton: TextView? = null
  private var scrollReadButton: TextView? = null
  private var aiVisionButton: TextView? = null
  private var touchExploreButton: TextView? = null
  private var backButton: TextView? = null
  private var homeButton: TextView? = null
  private var collapseButton: TextView? = null

  private val collapsedHandleView: LinearLayout = buildCollapsedHandle()
  private val expandedPanelView: LinearLayout = buildExpandedPanel()

  init {
    rootContainer.addView(collapsedHandleView)
    rootContainer.addView(expandedPanelView)
    expandedPanelView.visibility = View.GONE
  }

  fun updateState(
    visible: Boolean,
    language: AppLanguage,
    assistMode: AssistMode,
    isSpeaking: Boolean,
    touchExplorationEnabled: Boolean,
    rightEdge: Boolean,
  ) {
    mainHandler.post {
      val edgeChanged = onRightEdge != rightEdge
      isVisible = visible
      currentLanguage = language
      currentMode = assistMode
      isSpeakingNow = isSpeaking
      touchExploreOn = touchExplorationEnabled
      onRightEdge = rightEdge

      if (!visible) {
        isExpanded = false
        rootContainer.visibility = View.GONE
        return@post
      }

      ensureAttached()
      if (edgeChanged) {
        layoutParams.gravity = Gravity.TOP or if (rightEdge) Gravity.END else Gravity.START
        layoutParams.x = 0
        updateHandleCornerShape()
        if (isAttached) {
          runCatching { windowManager?.updateViewLayout(rootContainer, layoutParams) }
        }
      }
      rootContainer.visibility = View.VISIBLE
      refreshLabelsAndColors()
    }
  }

  fun destroyImmediate() {
    mainHandler.removeCallbacksAndMessages(null)
    if (Looper.myLooper() == Looper.getMainLooper()) {
      detachNow()
    } else {
      mainHandler.post { detachNow() }
    }
  }

  private fun detachNow() {
    rootContainer.visibility = View.GONE
    if (isAttached) {
      runCatching { windowManager?.removeViewImmediate(rootContainer) }
      isAttached = false
    }
  }

  private fun ensureAttached() {
    if (isAttached) return
    val wm = windowManager ?: return
    runCatching {
      wm.addView(rootContainer, layoutParams)
      isAttached = true
    }
  }

  private fun setExpanded(expanded: Boolean) {
    isExpanded = expanded
    collapsedHandleView.visibility = if (expanded) View.GONE else View.VISIBLE
    expandedPanelView.visibility = if (expanded) View.VISIBLE else View.GONE
    refreshLabelsAndColors()
    if (isAttached) {
      runCatching { windowManager?.updateViewLayout(rootContainer, layoutParams) }
    }
  }

  private fun buildCollapsedHandle(): LinearLayout {
    val container = LinearLayout(context).apply {
      orientation = LinearLayout.VERTICAL
      gravity = Gravity.CENTER
      val padH = dp(7)
      val padV = dp(14)
      setPadding(padH, padV, padH, padV)
      minimumWidth = dp(32)
      minimumHeight = dp(74)
    }

    val bar = View(context).apply {
      layoutParams = LinearLayout.LayoutParams(dp(5), dp(30)).apply {
        bottomMargin = dp(6)
      }
      background = GradientDrawable().apply {
        cornerRadius = dpF(3f)
        setColor(Color.parseColor("#38BDF8"))
      }
    }
    val dot = View(context).apply {
      layoutParams = LinearLayout.LayoutParams(dp(9), dp(9))
      background = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(Color.parseColor("#94A3B8"))
      }
    }
    handleDotView = dot
    container.addView(bar)
    container.addView(dot)
    updateHandleCornerShape(container)

    var downRawY = 0f
    var startY = 0
    var moved = false

    container.setOnTouchListener { _, event ->
      when (event.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
          downRawY = event.rawY
          startY = layoutParams.y
          moved = false
          true
        }
        MotionEvent.ACTION_MOVE -> {
          val dy = event.rawY - downRawY
          if (abs(dy) > touchSlop) {
            moved = true
          }
          if (moved && isAttached) {
            val maxY = (context.resources.displayMetrics.heightPixels - dp(140)).coerceAtLeast(dp(60))
            layoutParams.y = (startY + dy.toInt()).coerceIn(dp(48), maxY)
            runCatching { windowManager?.updateViewLayout(rootContainer, layoutParams) }
          }
          true
        }
        MotionEvent.ACTION_UP -> {
          if (!moved) {
            setExpanded(true)
          }
          true
        }
        else -> false
      }
    }
    return container
  }

  private fun updateHandleCornerShape(target: LinearLayout = collapsedHandleView) {
    val r = dpF(16f)
    val radii = if (onRightEdge) {
      floatArrayOf(r, r, 0f, 0f, 0f, 0f, r, r)
    } else {
      floatArrayOf(0f, 0f, r, r, r, r, 0f, 0f)
    }
    target.background = GradientDrawable().apply {
      cornerRadii = radii
      setColor(Color.parseColor("#E80F172A"))
      setStroke(dp(1), Color.parseColor("#6638BDF8"))
    }
  }

  private fun buildExpandedPanel(): LinearLayout {
    val outer = LinearLayout(context).apply {
      orientation = LinearLayout.VERTICAL
      setPadding(dp(8), dp(8), dp(8), dp(8))
      background = GradientDrawable().apply {
        cornerRadius = dpF(18f)
        setColor(Color.parseColor("#F00B1120"))
        setStroke(dp(1), Color.parseColor("#8838BDF8"))
      }
    }

    val headerRow = LinearLayout(context).apply {
      orientation = LinearLayout.HORIZONTAL
      gravity = Gravity.CENTER_VERTICAL
      layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
      ).apply { bottomMargin = dp(6) }
    }

    modeButton = createActionButton(accent = "#1E293B", textColor = "#38BDF8") {
      callbacks.onToggleAssistMode()
    }.apply {
      layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply {
        marginEnd = dp(4)
      }
    }
    collapseButton = createActionButton(accent = "#1E293B", textColor = "#E2E8F0") {
      setExpanded(false)
    }.apply {
      layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
      text = "✕"
    }
    headerRow.addView(modeButton)
    headerRow.addView(collapseButton)
    outer.addView(headerRow)

    val scroll = ScrollView(context).apply {
      isVerticalScrollBarEnabled = false
      layoutParams = LinearLayout.LayoutParams(
        dp(168),
        LinearLayout.LayoutParams.WRAP_CONTENT,
      )
    }
    val list = LinearLayout(context).apply {
      orientation = LinearLayout.VERTICAL
    }

    readPageButton = addVerticalAction(list, "#0284C7", "#FFFFFF") {
      callbacks.onReadScreen()
    }
    playStopButton = addVerticalAction(list, "#DC2626", "#FFFFFF") {
      callbacks.onToggleStopOrResume()
    }

    val stepRow = LinearLayout(context).apply {
      orientation = LinearLayout.HORIZONTAL
      layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
      ).apply { bottomMargin = dp(6) }
    }
    prevButton = createActionButton("#1E293B", "#F8FAFC") {
      callbacks.onStepChunk(-1)
    }.apply {
      layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f).apply { marginEnd = dp(4) }
    }
    nextButton = createActionButton("#1E293B", "#F8FAFC") {
      callbacks.onStepChunk(+1)
    }.apply {
      layoutParams = LinearLayout.LayoutParams(0, dp(44), 1f)
    }
    stepRow.addView(prevButton)
    stepRow.addView(nextButton)
    list.addView(stepRow)

    scrollReadButton = addVerticalAction(list, "#0F766E", "#FFFFFF") {
      callbacks.onScrollAndRead()
    }
    aiVisionButton = addVerticalAction(list, "#7C3AED", "#FFFFFF") {
      setExpanded(false)
      callbacks.onDescribeScreenAi()
    }
    touchExploreButton = addVerticalAction(list, "#1E293B", "#E2E8F0") {
      callbacks.onToggleTouchExploration()
    }

    val navRow = LinearLayout(context).apply {
      orientation = LinearLayout.HORIZONTAL
      layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT,
      )
    }
    backButton = createActionButton("#1E293B", "#CBD5E1") {
      callbacks.onGlobalBack()
    }.apply {
      layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f).apply { marginEnd = dp(4) }
    }
    homeButton = createActionButton("#1E293B", "#CBD5E1") {
      callbacks.onGlobalHome()
    }.apply {
      layoutParams = LinearLayout.LayoutParams(0, dp(42), 1f)
    }
    navRow.addView(backButton)
    navRow.addView(homeButton)
    list.addView(navRow)

    scroll.addView(list)
    outer.addView(scroll)
    return outer
  }

  private fun addVerticalAction(
    parent: LinearLayout,
    bgHex: String,
    fgHex: String,
    onClick: () -> Unit,
  ): TextView {
    return createActionButton(bgHex, fgHex, onClick).apply {
      layoutParams = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        dp(44),
      ).apply {
        bottomMargin = dp(6)
      }
      parent.addView(this)
    }
  }

  private fun createActionButton(
    accent: String,
    textColor: String,
    onClick: () -> Unit,
  ): TextView {
    return TextView(context).apply {
      gravity = Gravity.CENTER
      setTextColor(Color.parseColor(textColor))
      setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f)
      isSingleLine = true
      setPadding(dp(8), dp(4), dp(8), dp(4))
      background = GradientDrawable().apply {
        cornerRadius = dpF(11f)
        setColor(Color.parseColor(accent))
      }
      setOnClickListener { onClick() }
    }
  }

  private fun refreshLabelsAndColors() {
    val isVi = currentLanguage == AppLanguage.VI
    (handleDotView?.background as? GradientDrawable)?.setColor(
      Color.parseColor(
        if (isSpeakingNow) "#EF4444" else if (currentMode == AssistMode.DEEP_ASSIST) "#38BDF8" else "#22C55E",
      ),
    )

    modeButton?.text = if (currentMode == AssistMode.DEEP_ASSIST) {
      if (isVi) "⚡ Hỗ trợ sâu" else "⚡ Deep Assist"
    } else {
      if (isVi) "📖 Chỉ đọc" else "📖 Read-Only"
    }
    readPageButton?.text = if (isVi) "▶ Đọc trang / bài" else "▶ Read Page"
    playStopButton?.text = if (isSpeakingNow) {
      if (isVi) "■ Dừng đọc" else "■ Stop"
    } else {
      if (isVi) "↻ Đọc lại đoạn" else "↻ Resume"
    }
    (playStopButton?.background as? GradientDrawable)?.setColor(
      Color.parseColor(if (isSpeakingNow) "#DC2626" else "#334155"),
    )
    prevButton?.text = if (isVi) "◀ Trước" else "◀ Prev"
    nextButton?.text = if (isVi) "Tiếp ▶" else "Next ▶"
    scrollReadButton?.text = if (isVi) "↓ Cuộn & Đọc" else "↓ Scroll & Read"
    aiVisionButton?.text = if (isVi) "✦ Đọc ảnh AI" else "✦ AI Vision"
    touchExploreButton?.text = if (touchExploreOn) {
      if (isVi) "Chạm đọc: BẬT" else "Touch Explore: ON"
    } else {
      if (isVi) "Chạm đọc: TẮT" else "Touch Explore: OFF"
    }
    (touchExploreButton?.background as? GradientDrawable)?.setColor(
      Color.parseColor(if (touchExploreOn) "#0284C7" else "#1E293B"),
    )
    backButton?.text = if (isVi) "← Lùi" else "← Back"
    homeButton?.text = if (isVi) "⌂ Home" else "⌂ Home"
  }

  private fun dp(value: Int): Int = (value * density).toInt()
  private fun dpF(value: Float): Float = value * density

  companion object {
    const val SIDEBAR_WINDOW_TITLE = "TalkBackAiFloatingSidebar"
  }
}
