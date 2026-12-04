package com.example.accessibility

import android.view.accessibility.AccessibilityNodeInfo
import com.example.model.AppLanguage
import com.example.model.NodeSemantics

/**
 * Pure, immutable representation of an AccessibilityNodeInfo for deterministic semantic parsing
 * and unit testing without requiring Android framework node mocks.
 */
data class NodeSnapshot(
  val contentDescription: CharSequence? = null,
  val text: CharSequence? = null,
  val hintText: CharSequence? = null,
  val className: CharSequence? = null,
  val roleDescription: CharSequence? = null,
  val isCheckable: Boolean = false,
  val isChecked: Boolean = false,
  val isEnabled: Boolean = true,
  val isClickable: Boolean = false,
  val isEditable: Boolean = false,
  val childLabels: List<String> = emptyList(),
)

object NodeDescriptionBuilder {

  fun build(
    node: AccessibilityNodeInfo?,
    language: AppLanguage = AppLanguage.VI,
  ): NodeSemantics? {
    if (node == null) return null
    val snapshot = captureSnapshot(node)
    return buildFromSnapshot(snapshot, language)
  }

  fun buildFromSnapshot(
    snapshot: NodeSnapshot,
    language: AppLanguage = AppLanguage.VI,
  ): NodeSemantics? {
    val label = extractLabel(snapshot)
    val role = extractRole(snapshot.className?.toString(), snapshot.roleDescription?.toString(), language)
    val state = extractState(snapshot, language)
    val actionHint = extractActionHint(snapshot, language)

    val isImage = isImageClassOrRole(
      className = snapshot.className?.toString(),
      roleLabel = role,
    )

    // Ignore empty structural containers that have no label and no meaningful state/role,
    // unless it is an explicit image element that can be analyzed by AI.
    if (label.isBlank() && state == null && !isImage) {
      return null
    }

    val parts = buildList {
      if (label.isNotBlank()) add(label)
      if (!role.isNullOrBlank()) add(role)
      if (!state.isNullOrBlank()) add(state)
      if (!actionHint.isNullOrBlank()) add(actionHint)
    }

    if (parts.isEmpty()) return null

    return NodeSemantics(
      label = label,
      roleLabel = role,
      stateLabel = state,
      actionHint = actionHint,
      composedPhrase = parts.joinToString(", "),
      isImageNode = isImage,
    )
  }

  private fun extractLabel(snapshot: NodeSnapshot): String {
    val contentDesc = snapshot.contentDescription?.toString()?.trim()
    if (!contentDesc.isNullOrBlank()) return contentDesc

    val text = snapshot.text?.toString()?.trim()
    if (!text.isNullOrBlank()) return text

    val hint = snapshot.hintText?.toString()?.trim()
    if (!hint.isNullOrBlank()) return hint

    val cleaned = snapshot.childLabels
      .map { it.trim() }
      .filter { it.isNotBlank() }
    return cleaned.firstOrNull { it.length >= 20 }
      ?: cleaned.firstOrNull().orEmpty()
  }

  private fun extractRole(
    className: String?,
    roleDescription: String?,
    language: AppLanguage,
  ): String? {
    val normalized = className?.lowercase().orEmpty()
    val mapped = when {
      normalized.contains("imagebutton") ||
        normalized.contains("floatingactionbutton") ||
        normalized.endsWith(".button") ||
        normalized.contains("appcompatbutton") ||
        normalized.contains("materialbutton") -> {
        if (language == AppLanguage.VI) "Nút" else "Button"
      }
      normalized.contains("edittext") ||
        normalized.contains("autocompletetextview") -> {
        if (language == AppLanguage.VI) "Hộp văn bản" else "Text box"
      }
      normalized.contains("checkbox") -> {
        if (language == AppLanguage.VI) "Hộp kiểm" else "Checkbox"
      }
      normalized.contains("switch") -> {
        if (language == AppLanguage.VI) "Công tắc" else "Switch"
      }
      normalized.contains("radiobutton") -> {
        if (language == AppLanguage.VI) "Nút chọn" else "Radio button"
      }
      normalized.contains("seekbar") || normalized.contains("slider") -> {
        if (language == AppLanguage.VI) "Thanh trượt" else "Slider"
      }
      normalized.contains("imageview") -> {
        if (language == AppLanguage.VI) "Hình ảnh" else "Image"
      }
      else -> null
    }
    return mapped ?: roleDescription?.trim()?.takeIf { it.isNotBlank() }
  }

  private fun isImageClassOrRole(className: String?, roleLabel: String?): Boolean {
    val cls = className?.lowercase().orEmpty()
    val role = roleLabel?.lowercase().orEmpty()
    return cls.contains("imageview") ||
      cls.contains("imagebutton") ||
      role == "hình ảnh" ||
      role == "image"
  }

  private fun extractState(snapshot: NodeSnapshot, language: AppLanguage): String? {
    val states = mutableListOf<String>()
    if (snapshot.isCheckable) {
      val checkedLabel = when {
        snapshot.isChecked && language == AppLanguage.VI -> "Đã bật"
        !snapshot.isChecked && language == AppLanguage.VI -> "Đã tắt"
        snapshot.isChecked -> "On"
        else -> "Off"
      }
      states.add(checkedLabel)
    }
    if (!snapshot.isEnabled) {
      states.add(if (language == AppLanguage.VI) "Bị vô hiệu hóa" else "Disabled")
    }
    return states.takeIf { it.isNotEmpty() }?.joinToString(", ")
  }

  private fun extractActionHint(snapshot: NodeSnapshot, language: AppLanguage): String? {
    if (!snapshot.isEnabled) return null
    return when {
      snapshot.isEditable -> {
        if (language == AppLanguage.VI) "Nhấn đúp để chỉnh sửa" else "Double tap to edit"
      }
      snapshot.isClickable -> {
        if (language == AppLanguage.VI) "Nhấn đúp để kích hoạt" else "Double tap to activate"
      }
      else -> null
    }
  }

  private fun captureSnapshot(node: AccessibilityNodeInfo): NodeSnapshot {
    val childLabels = mutableListOf<String>()
    collectChildLabels(node, depth = 0, out = childLabels)
    val hint = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
      node.hintText
    } else {
      null
    }
    val roleDesc = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.P) {
      node.paneTitle?.takeIf { node.className == null }
    } else {
      null
    }
    return NodeSnapshot(
      contentDescription = node.contentDescription,
      text = node.text,
      hintText = hint,
      className = node.className,
      roleDescription = roleDesc,
      isCheckable = node.isCheckable,
      isChecked = node.isChecked,
      isEnabled = node.isEnabled,
      isClickable = node.isClickable,
      isEditable = node.isEditable,
      childLabels = childLabels,
    )
  }

  private fun collectChildLabels(
    node: AccessibilityNodeInfo,
    depth: Int,
    out: MutableList<String>,
  ) {
    if (depth >= 3 || out.size >= 6) return
    val count = node.childCount
    for (i in 0 until count) {
      val child = node.getChild(i) ?: continue
      try {
        val desc = child.contentDescription?.toString()?.trim()
        val text = child.text?.toString()?.trim()
        val picked = desc?.takeIf { it.isNotBlank() } ?: text?.takeIf { it.isNotBlank() }
        if (!picked.isNullOrBlank()) {
          out.add(picked)
        } else {
          collectChildLabels(child, depth + 1, out)
        }
      } finally {
        @Suppress("DEPRECATION")
        child.recycle()
      }
    }
  }
}
