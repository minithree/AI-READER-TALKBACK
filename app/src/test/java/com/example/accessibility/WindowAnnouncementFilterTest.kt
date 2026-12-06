package com.example.accessibility

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WindowAnnouncementFilterTest {

  private val ownPackage = "com.aistudio.talkbackai.vnqtxk"

  @Test
  fun ownPackageWindowChange_isAlwaysIgnoredToPreventInterruptingReading() {
    assertTrue(
      WindowAnnouncementFilter.shouldIgnoreWindowChange(
        packageName = ownPackage,
        ownPackageName = ownPackage,
        className = "com.example.accessibility.RedChunkOverlayController\$RedHighlightFrameView",
        lastForegroundPackage = "com.android.chrome",
        isActivelyReading = true,
        eventTexts = emptyList(),
      ),
    )
    assertTrue(
      WindowAnnouncementFilter.shouldIgnoreWindowChange(
        packageName = ownPackage,
        ownPackageName = ownPackage,
        className = "com.example.MainActivity",
        lastForegroundPackage = "com.android.chrome",
        isActivelyReading = false,
        eventTexts = listOf("TalkBack AI"),
      ),
    )
  }

  @Test
  fun transientSystemAndPopupWindows_areIgnoredWhileReading() {
    assertTrue(
      WindowAnnouncementFilter.shouldIgnoreWindowChange(
        packageName = "com.android.systemui",
        ownPackageName = ownPackage,
        className = "com.android.systemui.volume.VolumeDialogImpl",
        lastForegroundPackage = "com.android.chrome",
        isActivelyReading = true,
        eventTexts = listOf("Volume"),
      ),
    )
    assertTrue(
      WindowAnnouncementFilter.shouldIgnoreWindowChange(
        packageName = "com.google.android.inputmethod.latin",
        ownPackageName = ownPackage,
        className = "android.inputmethodservice.SoftInputWindow",
        lastForegroundPackage = "com.android.chrome",
        isActivelyReading = true,
        eventTexts = listOf("Gboard"),
      ),
    )
    assertTrue(
      WindowAnnouncementFilter.shouldIgnoreWindowChange(
        packageName = "com.android.chrome",
        ownPackageName = ownPackage,
        className = "android.widget.PopupWindow\$PopupDecorView",
        lastForegroundPackage = "com.android.chrome",
        isActivelyReading = true,
        eventTexts = listOf("Copy"),
      ),
    )
  }

  @Test
  fun sameAppWindowUpdateDuringActiveReading_isIgnored() {
    assertTrue(
      WindowAnnouncementFilter.shouldIgnoreWindowChange(
        packageName = "com.android.chrome",
        ownPackageName = ownPackage,
        className = "org.chromium.chrome.browser.ChromeTabbedActivity",
        lastForegroundPackage = "com.android.chrome",
        isActivelyReading = true,
        eventTexts = listOf("VnExpress"),
      ),
    )
  }

  @Test
  fun switchingToDifferentForegroundApp_isAnnounced() {
    assertFalse(
      WindowAnnouncementFilter.shouldIgnoreWindowChange(
        packageName = "com.zing.zalo",
        ownPackageName = ownPackage,
        className = "com.zing.zalo.ui.ZaloMainActivity",
        lastForegroundPackage = "com.android.chrome",
        isActivelyReading = true,
        eventTexts = listOf("Zalo"),
      ),
    )
  }

  @Test
  fun ownAppFocusAndLongClickEvents_areIgnoredWhileExternalEventsPass() {
    assertTrue(
      WindowAnnouncementFilter.shouldIgnoreOwnAppEvent(
        packageName = ownPackage,
        ownPackageName = ownPackage,
        eventType = WindowAnnouncementFilter.EVENT_VIEW_LONG_CLICKED,
        isActivelyReading = true,
      ),
    )
    assertTrue(
      WindowAnnouncementFilter.shouldIgnoreOwnAppEvent(
        packageName = ownPackage,
        ownPackageName = ownPackage,
        eventType = WindowAnnouncementFilter.EVENT_VIEW_FOCUSED,
        isActivelyReading = false,
      ),
    )
    assertTrue(
      WindowAnnouncementFilter.shouldIgnoreOwnAppEvent(
        packageName = ownPackage,
        ownPackageName = ownPackage,
        eventType = WindowAnnouncementFilter.EVENT_VIEW_ACCESSIBILITY_FOCUSED,
        isActivelyReading = true,
      ),
    )
    assertTrue(
      WindowAnnouncementFilter.shouldIgnoreOwnAppEvent(
        packageName = ownPackage,
        ownPackageName = ownPackage,
        eventType = WindowAnnouncementFilter.EVENT_VIEW_CLICKED,
        isActivelyReading = false,
      ),
    )
    assertFalse(
      WindowAnnouncementFilter.shouldIgnoreOwnAppEvent(
        packageName = "com.android.chrome",
        ownPackageName = ownPackage,
        eventType = WindowAnnouncementFilter.EVENT_VIEW_ACCESSIBILITY_FOCUSED,
        isActivelyReading = true,
      ),
    )
  }
}
