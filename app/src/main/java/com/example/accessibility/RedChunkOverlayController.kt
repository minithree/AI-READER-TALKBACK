package com.example.accessibility

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import com.example.model.ChunkBounds

/**
 * Draws a non-touchable, accessibility-scoped red separator border (`TYPE_ACCESSIBILITY_OVERLAY`)
 * around the active small paragraph chunk ("đoạn nhỏ") currently being spoken on screen.
 */
class RedChunkOverlayController(context: Context) {

  private val windowManager = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
  private val mainHandler = Handler(Looper.getMainLooper())
  private val overlayView = RedHighlightFrameView(context).apply {
    importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    visibility = View.GONE
  }
  private var isAttached = false

  fun attachIfNeeded() {
    mainHandler.post {
      ensureAttached()
    }
  }

  fun showChunkBounds(
    bounds: ChunkBounds?,
    label: String? = null,
  ) {
    mainHandler.post {
      if (bounds == null || bounds.isEmpty) {
        hideImmediate()
        return@post
      }
      ensureAttached()
      overlayView.updateHighlight(bounds, label)
    }
  }

  fun hide() {
    mainHandler.post {
      hideImmediate()
    }
  }

  fun destroy() {
    mainHandler.post {
      removeOverlayImmediate()
    }
  }

  fun destroyImmediate() {
    mainHandler.removeCallbacksAndMessages(null)
    if (Looper.myLooper() == Looper.getMainLooper()) {
      removeOverlayImmediate()
    } else {
      mainHandler.post { removeOverlayImmediate() }
    }
  }

  private fun removeOverlayImmediate() {
    hideImmediate()
    if (isAttached) {
      runCatching { windowManager?.removeViewImmediate(overlayView) }
      isAttached = false
    }
  }

  private fun ensureAttached() {
    if (isAttached) return
    val wm = windowManager ?: return
    val params = WindowManager.LayoutParams(
      WindowManager.LayoutParams.MATCH_PARENT,
      WindowManager.LayoutParams.MATCH_PARENT,
      WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
      WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
        WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
        WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
      PixelFormat.TRANSLUCENT,
    ).apply {
      gravity = Gravity.TOP or Gravity.START
      title = OVERLAY_WINDOW_TITLE
    }
    runCatching {
      wm.addView(overlayView, params)
      isAttached = true
    }
  }

  private fun hideImmediate() {
    overlayView.clearHighlight()
  }

  companion object {
    const val OVERLAY_WINDOW_TITLE = "TalkBackAiHighlightOverlay"
  }

  private class RedHighlightFrameView(context: Context) : View(context) {
    private val density = context.resources.displayMetrics.density
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      strokeWidth = 3.5f * density
      color = Color.parseColor("#EF4444")
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = Color.parseColor("#3DEF4444")
    }
    private val badgeBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = Color.parseColor("#DC2626")
    }
    private val badgeTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.WHITE
      textSize = 11f * density
      isFakeBoldText = true
    }

    private var activeBounds: ChunkBounds? = null
    private var badgeLabel: String? = null
    private val screenLoc = IntArray(2)
    private val drawRect = RectF()
    private val badgeRect = RectF()

    fun updateHighlight(bounds: ChunkBounds, label: String?) {
      activeBounds = bounds
      badgeLabel = label
      visibility = VISIBLE
      invalidate()
    }

    fun clearHighlight() {
      activeBounds = null
      badgeLabel = null
      visibility = GONE
      invalidate()
    }

    override fun onDraw(canvas: Canvas) {
      super.onDraw(canvas)
      val b = activeBounds ?: return
      getLocationOnScreen(screenLoc)
      val offsetX = screenLoc[0].toFloat()
      val offsetY = screenLoc[1].toFloat()
      val pad = 4f * density
      val radius = 8f * density

      drawRect.set(
        b.left - offsetX - pad,
        b.top - offsetY - pad,
        b.right - offsetX + pad,
        b.bottom - offsetY + pad,
      )
      canvas.drawRoundRect(drawRect, radius, radius, fillPaint)
      canvas.drawRoundRect(drawRect, radius, radius, strokePaint)

      val text = badgeLabel?.takeIf { it.isNotBlank() } ?: return
      val textWidth = badgeTextPaint.measureText(text)
      val pillPadH = 8f * density
      val pillHeight = 20f * density
      val pillLeft = (drawRect.right - textWidth - pillPadH * 2f).coerceAtLeast(drawRect.left)
      val pillTop = (drawRect.top - pillHeight + 2f * density).coerceAtLeast(4f * density)
      badgeRect.set(pillLeft, pillTop, pillLeft + textWidth + pillPadH * 2f, pillTop + pillHeight)
      canvas.drawRoundRect(badgeRect, 6f * density, 6f * density, badgeBgPaint)
      val textY = badgeRect.centerY() - (badgeTextPaint.descent() + badgeTextPaint.ascent()) / 2f
      canvas.drawText(text, badgeRect.left + pillPadH, textY, badgeTextPaint)
    }
  }
}
