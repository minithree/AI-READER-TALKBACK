package com.example.accessibility

import com.example.model.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NodeDescriptionBuilderTest {

  @Test
  fun `contentDescription takes priority over text`() {
    val snapshot = NodeSnapshot(
      contentDescription = "Gửi ảnh",
      text = "Raw text",
      className = "android.widget.ImageView",
      isEnabled = true,
      isClickable = true,
    )
    val result = NodeDescriptionBuilder.buildFromSnapshot(snapshot, AppLanguage.VI)
    assertEquals("Gửi ảnh", result?.label)
    assertEquals("Hình ảnh", result?.roleLabel)
    assertEquals("Nhấn đúp để kích hoạt", result?.actionHint)
    assertEquals("Gửi ảnh, Hình ảnh, Nhấn đúp để kích hoạt", result?.composedPhrase)
  }

  @Test
  fun `switch formats checked and unchecked states in Vietnamese`() {
    val enabledSwitch = NodeSnapshot(
      text = "Wi-Fi",
      className = "android.widget.Switch",
      isCheckable = true,
      isChecked = true,
      isEnabled = true,
      isClickable = true,
    )
    val resultOn = NodeDescriptionBuilder.buildFromSnapshot(enabledSwitch, AppLanguage.VI)
    assertEquals("Wi-Fi, Công tắc, Đã bật, Nhấn đúp để kích hoạt", resultOn?.composedPhrase)

    val resultOff = NodeDescriptionBuilder.buildFromSnapshot(
      enabledSwitch.copy(isChecked = false),
      AppLanguage.VI,
    )
    assertEquals("Wi-Fi, Công tắc, Đã tắt, Nhấn đúp để kích hoạt", resultOff?.composedPhrase)
  }

  @Test
  fun `disabled button omits click hint and appends disabled state`() {
    val disabledButton = NodeSnapshot(
      text = "Xóa",
      className = "android.widget.Button",
      isEnabled = false,
      isClickable = true,
    )
    val result = NodeDescriptionBuilder.buildFromSnapshot(disabledButton, AppLanguage.VI)
    assertNull(result?.actionHint)
    assertEquals("Xóa, Nút, Bị vô hiệu hóa", result?.composedPhrase)
  }

  @Test
  fun `empty structural node returns null`() {
    val emptyContainer = NodeSnapshot(
      className = "android.widget.LinearLayout",
      isEnabled = true,
      isClickable = false,
    )
    assertNull(NodeDescriptionBuilder.buildFromSnapshot(emptyContainer, AppLanguage.VI))
  }

  @Test
  fun `post container prefers substantive post body child label over short handle`() {
    val postContainer = NodeSnapshot(
      className = "android.view.ViewGroup",
      isEnabled = true,
      isClickable = true,
      childLabels = listOf("@nguoidung", "2h", "Đây là nội dung bài đăng dài trên X và Threads cần được đọc trọn vẹn."),
    )
    val result = NodeDescriptionBuilder.buildFromSnapshot(postContainer, AppLanguage.VI)
    assertEquals(
      "Đây là nội dung bài đăng dài trên X và Threads cần được đọc trọn vẹn.",
      result?.label,
    )
  }
}
