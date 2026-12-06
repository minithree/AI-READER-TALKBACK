package com.example.accessibility

/**
 * Pure decision helper that prevents spurious window-change and focus announcements
 * (such as "Màn hình TalkBack AI" from our own red overlay or transient system/app popups)
 * from interrupting an active reading session.
 */
object WindowAnnouncementFilter {

  const val EVENT_WINDOW_STATE_CHANGED = 32
  const val EVENT_VIEW_CLICKED = 1
  const val EVENT_VIEW_FOCUSED = 8
  const val EVENT_VIEW_LONG_CLICKED = 2
  const val EVENT_VIEW_HOVER_ENTER = 128
  const val EVENT_VIEW_TEXT_SELECTION_CHANGED = 8192
  const val EVENT_VIEW_ACCESSIBILITY_FOCUSED = 32768

  private val transientSystemPackages = setOf(
    "com.android.systemui",
    "android",
    "com.google.android.permissioncontroller",
    "com.android.permissioncontroller",
  )

  private val transientClassMarkers = listOf(
    "RedHighlightFrameView",
    "PopupWindow",
    "Toast",
    "Snackbar",
    "Tooltip",
    "ActionBarContextView",
    "DropDownListView",
    "VolumeDialog",
    "NotificationShade",
    "Autofill",
  )

  private val nonActivityLayoutMarkers = listOf(
    "FrameLayout",
    "LinearLayout",
    "RelativeLayout",
    "ConstraintLayout",
    "WebView",
    "android.view.View",
  )

  fun isExternalTrackablePackage(
    packageName: String,
    ownPackageName: String,
  ): Boolean {
    if (packageName.isBlank()) return false
    if (ownPackageName.isNotBlank() && packageName == ownPackageName) return false
    return !isTransientSystemPackage(packageName)
  }

  fun isTransientSystemPackage(packageName: String): Boolean {
    if (packageName.isBlank()) return true
    if (packageName in transientSystemPackages) return true
    val lower = packageName.lowercase()
    return lower.contains("inputmethod") ||
      lower.contains("gboard") ||
      lower.contains("latinime") ||
      lower.contains("honeyboard") ||
      lower.contains("swiftkey") ||
      lower.endsWith(".keyboard")
  }

  fun isTransientWindowClass(className: String?): Boolean {
    if (className.isNullOrBlank()) return false
    return transientClassMarkers.any { marker ->
      className.contains(marker, ignoreCase = true)
    }
  }

  fun shouldIgnoreWindowChange(
    packageName: String,
    ownPackageName: String,
    className: String?,
    lastForegroundPackage: String?,
    isActivelyReading: Boolean,
    eventTexts: List<String>,
  ): Boolean {
    if (packageName.isBlank()) return true

    // Never announce or interrupt reading for our own app / TYPE_ACCESSIBILITY_OVERLAY window.
    if (ownPackageName.isNotBlank() && packageName == ownPackageName) {
      return true
    }

    // Ignore SystemUI, keyboards, permission prompts, and transient popups/toasts.
    if (isTransientSystemPackage(packageName) || isTransientWindowClass(className)) {
      return true
    }

    if (isActivelyReading) {
      // Do not let sub-windows, toolbars, or popups within the current app cut off reading.
      if (packageName == lastForegroundPackage) {
        return true
      }
      // If we have not yet recorded a foreground app, still ignore generic view/layout containers.
      if (lastForegroundPackage == null &&
        !className.isNullOrBlank() &&
        nonActivityLayoutMarkers.any { className.contains(it, ignoreCase = true) }
      ) {
        return true
      }
      // Genuine switch to another real foreground app -> allow announcement & clear session.
      return false
    }

    // When idle, suppress empty repeated window events from the same package.
    if (packageName == lastForegroundPackage && eventTexts.all { it.isBlank() }) {
      return true
    }

    return false
  }

  fun shouldIgnoreOwnAppEvent(
    packageName: String,
    ownPackageName: String,
    eventType: Int,
    isActivelyReading: Boolean,
  ): Boolean {
    if (ownPackageName.isBlank() || packageName != ownPackageName) return false
    return when (eventType) {
      EVENT_VIEW_CLICKED,
      EVENT_VIEW_HOVER_ENTER,
      EVENT_VIEW_FOCUSED,
      EVENT_VIEW_LONG_CLICKED,
      EVENT_VIEW_TEXT_SELECTION_CHANGED -> true
      EVENT_VIEW_ACCESSIBILITY_FOCUSED -> isActivelyReading
      else -> false
    }
  }
}
