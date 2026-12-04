package com.example.accessibility

import android.graphics.Rect
import android.view.accessibility.AccessibilityNodeInfo
import com.example.model.ChunkBounds
import com.example.model.ReadingChunk

data class ArticleReadingQueue(
  val lines: List<String>,
  val startIndex: Int,
  val chunks: List<ReadingChunk> = lines.map { ReadingChunk(it) },
)

object ArticleLineSplitter {

  private val WEB_NEWS_PACKAGES = listOf(
    "chrome",
    "browser",
    "sbrowser",
    "firefox",
    "opera",
    "coccoc",
    "emx",
    "edge",
    "webview",
    "vnexpress",
    "tuoitre",
    "thanhnien",
    "dantri",
    "baomoi",
    "cafef",
    "zing",
    "news",
    "reader",
    "facebook",
    "zalo",
  )

  private val SENTENCE_SPLIT_REGEX = Regex("""(?<!\bTP)(?<!\bThS)(?<!\bTS)(?<!\bMr)(?<!\bDr)(?<!\d)(?<=[.!?…])\s+""")

  fun isArticleOrWebContext(
    packageName: String?,
    className: String?,
    rawText: String,
  ): Boolean {
    val pkg = packageName?.lowercase().orEmpty()
    val cls = className?.lowercase().orEmpty()
    val hasMultipleLines = rawText.contains('\n')
    val isLongBody = rawText.trim().length >= 55
    val isWebOrNews = cls.contains("webview") ||
      WEB_NEWS_PACKAGES.any { pkg.contains(it) }
    return hasMultipleLines || isLongBody || (isWebOrNews && rawText.trim().length >= 20)
  }

  /**
   * Splits a body of text into natural paragraphs separated by whitespace / blank lines
   * ("phân cách bằng khoảng trắng"), keeping each paragraph cohesive up to [targetMaxChars]
   * and breaking extraordinarily long paragraphs cleanly at sentence boundaries.
   */
  fun splitIntoSmallParagraphChunks(
    rawText: String,
    targetMaxChars: Int = 550,
  ): List<String> {
    val trimmed = rawText.trim()
    if (trimmed.isEmpty()) return emptyList()

    val hasBlankLineSeparators = Regex("""\r?\n\s*\r?\n""").containsMatchIn(trimmed)
    val paragraphs = if (hasBlankLineSeparators) {
      trimmed.split(Regex("""\r?\n\s*\r?\n+"""))
    } else {
      trimmed.split(Regex("""\r?\n+"""))
    }

    val chunks = mutableListOf<String>()
    for (paragraph in paragraphs) {
      val cleanPara = paragraph.trim().replace(Regex("""\s+"""), " ")
      if (cleanPara.isBlank() || !cleanPara.any { it.isLetterOrDigit() }) continue

      if (cleanPara.length <= targetMaxChars) {
        chunks.add(cleanPara)
        continue
      }

      val sentences = cleanPara.split(SENTENCE_SPLIT_REGEX)
      val current = StringBuilder()
      for (sentence in sentences) {
        val cleanSentence = sentence.trim()
        if (cleanSentence.isBlank()) continue

        if (cleanSentence.length > targetMaxChars + 40) {
          if (current.isNotEmpty()) {
            chunks.add(current.toString())
            current.clear()
          }
          chunks.addAll(splitByClauses(cleanSentence, targetMaxChars))
          continue
        }

        if (current.isEmpty()) {
          current.append(cleanSentence)
        } else if (current.length + 1 + cleanSentence.length <= targetMaxChars) {
          current.append(' ').append(cleanSentence)
        } else {
          chunks.add(current.toString())
          current.clear()
          current.append(cleanSentence)
        }
      }
      if (current.isNotEmpty()) {
        chunks.add(current.toString())
      }
    }
    return chunks.filter { chunk -> chunk.any { it.isLetterOrDigit() } }
  }

  fun splitIntoReadableLines(
    rawText: String,
    maxLineChars: Int = 115,
  ): List<String> {
    val trimmed = rawText.trim()
    if (trimmed.isEmpty()) return emptyList()

    val result = mutableListOf<String>()
    val paragraphs = trimmed.split(Regex("""\r?\n+"""))
    for (paragraph in paragraphs) {
      val cleanPara = paragraph.trim().replace(Regex("""\s+"""), " ")
      if (cleanPara.isBlank()) continue

      val sentences = cleanPara.split(SENTENCE_SPLIT_REGEX)
      for (sentence in sentences) {
        val cleanSentence = sentence.trim()
        if (cleanSentence.isBlank()) continue
        if (cleanSentence.length <= maxLineChars + 30) {
          result.add(cleanSentence)
        } else {
          result.addAll(splitByClauses(cleanSentence, maxLineChars))
        }
      }
    }
    return result.filter { line -> line.any { it.isLetterOrDigit() } }
  }

  private fun splitByClauses(sentence: String, maxChars: Int): List<String> {
    val clauses = sentence.split(Regex("""(?<=[,;:])\s+"""))
    val lines = mutableListOf<String>()
    val current = StringBuilder()
    for (clause in clauses) {
      val trimmed = clause.trim()
      if (trimmed.isEmpty()) continue
      if (current.isEmpty()) {
        current.append(trimmed)
      } else if (current.length + 1 + trimmed.length <= maxChars) {
        current.append(' ').append(trimmed)
      } else {
        lines.add(current.toString())
        current.clear()
        current.append(trimmed)
      }
    }
    if (current.isNotEmpty()) {
      lines.add(current.toString())
    }
    return lines
  }

  fun estimateTouchedLineIndex(
    lineCount: Int,
    nodeTop: Int,
    nodeBottom: Int,
    touchY: Int?,
  ): Int {
    if (lineCount <= 1 || touchY == null || nodeBottom <= nodeTop) return 0
    val ratio = ((touchY - nodeTop).toFloat() / (nodeBottom - nodeTop).toFloat())
      .coerceIn(0f, 0.999f)
    return (ratio * lineCount).toInt().coerceIn(0, lineCount - 1)
  }

  fun computeSubChunkBounds(
    parentBounds: ChunkBounds,
    chunkIndex: Int,
    totalChunksInNode: Int,
  ): ChunkBounds {
    if (totalChunksInNode <= 1 || parentBounds.isEmpty) return parentBounds
    val bandHeight = parentBounds.height.toFloat() / totalChunksInNode.toFloat()
    val top = (parentBounds.top + chunkIndex * bandHeight).toInt()
    val bottom = if (chunkIndex == totalChunksInNode - 1) {
      parentBounds.bottom
    } else {
      (parentBounds.top + (chunkIndex + 1) * bandHeight).toInt().coerceAtLeast(top + 24)
    }
    return ChunkBounds(
      left = parentBounds.left,
      top = top,
      right = parentBounds.right,
      bottom = bottom,
    )
  }

  /**
   * Builds a continuous queue of small paragraph chunks ("đoạn nhỏ") starting from the
   * touched/focused paragraph inside [sourceNode] (or container child under [touchY]) and
   * appending subsequent readable paragraphs below it in the active article, each carrying
   * its screen [ChunkBounds] for red visual framing.
   */
  fun collectArticleQueueFromFocus(
    sourceNode: AccessibilityNodeInfo,
    sourceText: String,
    sourceBounds: Rect,
    touchY: Int?,
    rootNode: AccessibilityNodeInfo?,
    includeFollowingNodes: Boolean,
    filterAdNoise: Boolean = false,
  ): ArticleReadingQueue {
    val srcChunkBounds = ChunkBounds(
      left = sourceBounds.left,
      top = sourceBounds.top,
      right = sourceBounds.right,
      bottom = sourceBounds.bottom,
    )

    // If focus landed on a WebView or scrollable container with child nodes, extract leaf blocks
    if (sourceNode.childCount > 0) {
      val containerChunks = collectLeafChunksFromSubtree(
        subtreeRoot = sourceNode,
        filterAdNoise = filterAdNoise,
        maxChunks = 45,
      )
      if (containerChunks.size > 1) {
        val startIndex = pickStartChunkIndexByTouchY(containerChunks, touchY)
        return ArticleReadingQueue(
          lines = containerChunks.map { it.text },
          startIndex = startIndex,
          chunks = containerChunks,
        )
      }
    }

    val primaryTexts = splitIntoSmallParagraphChunks(sourceText)
    val primaryChunks = primaryTexts.mapIndexed { idx, chunkText ->
      val chunkBounds = computeSubChunkBounds(srcChunkBounds, idx, primaryTexts.size)
      ReadingChunk(text = chunkText, bounds = chunkBounds)
    }
    val startIndex = estimateTouchedLineIndex(
      lineCount = primaryChunks.size,
      nodeTop = sourceBounds.top,
      nodeBottom = sourceBounds.bottom,
      touchY = touchY,
    )

    if (!includeFollowingNodes || rootNode == null || primaryChunks.isEmpty()) {
      return ArticleReadingQueue(
        lines = primaryChunks.map { it.text },
        startIndex = startIndex,
        chunks = primaryChunks,
      )
    }

    val collectedChunks = primaryChunks.toMutableList()
    val seenTexts = primaryChunks.map { it.text }.toHashSet()
    val followingNodes = mutableListOf<Pair<String, ChunkBounds>>()
    var foundAnchor = false

    fun walk(node: AccessibilityNodeInfo) {
      if (followingNodes.size >= 30) return
      if (!node.isVisibleToUser) return

      val rect = Rect()
      node.getBoundsInScreen(rect)
      val nodeText = (node.text ?: node.contentDescription)?.toString()?.trim().orEmpty()
      val isAnchorMatch = !foundAnchor && rect == sourceBounds && nodeText == sourceText.trim()
      if (isAnchorMatch) {
        foundAnchor = true
        return
      }

      if ((foundAnchor || rect.top >= sourceBounds.bottom - 8) &&
        node.childCount == 0 &&
        nodeText.length >= 20 &&
        !isLikelyUiChrome(node) &&
        (!filterAdNoise || !isAdNoiseText(nodeText))
      ) {
        followingNodes.add(
          nodeText to ChunkBounds(rect.left, rect.top, rect.right, rect.bottom),
        )
      }

      for (i in 0 until node.childCount) {
        val child = node.getChild(i) ?: continue
        try {
          walk(child)
        } finally {
          @Suppress("DEPRECATION")
          child.recycle()
        }
      }
    }

    walk(rootNode)

    for ((blockText, blockBounds) in followingNodes) {
      val subTexts = splitIntoSmallParagraphChunks(blockText)
      subTexts.forEachIndexed { subIdx, subText ->
        if (collectedChunks.size >= 45) return@forEachIndexed
        if (filterAdNoise && isAdNoiseText(subText)) return@forEachIndexed
        if (seenTexts.add(subText)) {
          val subBounds = computeSubChunkBounds(blockBounds, subIdx, subTexts.size)
          collectedChunks.add(ReadingChunk(text = subText, bounds = subBounds))
        }
      }
      if (collectedChunks.size >= 45) break
    }

    return ArticleReadingQueue(
      lines = collectedChunks.map { it.text },
      startIndex = startIndex,
      chunks = collectedChunks,
    )
  }

  private fun collectLeafChunksFromSubtree(
    subtreeRoot: AccessibilityNodeInfo,
    filterAdNoise: Boolean,
    maxChunks: Int,
  ): List<ReadingChunk> {
    val chunks = mutableListOf<ReadingChunk>()
    val seen = HashSet<String>()

    fun walk(node: AccessibilityNodeInfo) {
      if (chunks.size >= maxChunks) return
      if (!node.isVisibleToUser) return

      val rect = Rect()
      node.getBoundsInScreen(rect)
      val nodeText = (node.text ?: node.contentDescription)?.toString()?.trim().orEmpty()

      if (node.childCount == 0 &&
        nodeText.length >= 20 &&
        !isLikelyUiChrome(node) &&
        (!filterAdNoise || !isAdNoiseText(nodeText))
      ) {
        val blockBounds = ChunkBounds(rect.left, rect.top, rect.right, rect.bottom)
        val subTexts = splitIntoSmallParagraphChunks(nodeText)
        subTexts.forEachIndexed { idx, sub ->
          if (chunks.size >= maxChunks) return@forEachIndexed
          if (filterAdNoise && isAdNoiseText(sub)) return@forEachIndexed
          if (seen.add(sub)) {
            chunks.add(
              ReadingChunk(
                text = sub,
                bounds = computeSubChunkBounds(blockBounds, idx, subTexts.size),
              ),
            )
          }
        }
        return
      }

      for (i in 0 until node.childCount) {
        val child = node.getChild(i) ?: continue
        try {
          walk(child)
        } finally {
          @Suppress("DEPRECATION")
          child.recycle()
        }
      }
    }

    walk(subtreeRoot)
    return chunks
  }

  fun pickStartChunkIndexByTouchY(
    chunks: List<ReadingChunk>,
    touchY: Int?,
  ): Int {
    if (chunks.size <= 1 || touchY == null) return 0
    val exactHit = chunks.indexOfFirst { chunk ->
      val b = chunk.bounds
      b != null && !b.isEmpty && touchY in b.top..b.bottom
    }
    if (exactHit >= 0) return exactHit

    var bestIdx = 0
    var bestDist = Int.MAX_VALUE
    chunks.forEachIndexed { idx, chunk ->
      val b = chunk.bounds ?: return@forEachIndexed
      if (!b.isEmpty) {
        val centerY = (b.top + b.bottom) / 2
        val dist = kotlin.math.abs(centerY - touchY)
        if (dist < bestDist) {
          bestDist = dist
          bestIdx = idx
        }
      }
    }
    return bestIdx
  }

  fun isAdNoiseText(text: String): Boolean {
    val normalized = text.trim().lowercase()
    if (normalized.isEmpty()) return true
    if (AD_EXACT_LABELS.contains(normalized)) return true
    return AD_PREFIXES.any { normalized.startsWith(it) } && normalized.length <= 65
  }

  private fun isLikelyUiChrome(node: AccessibilityNodeInfo): Boolean {
    val cls = node.className?.toString()?.lowercase().orEmpty()
    if (cls.contains("button") || cls.contains("edittext") || cls.contains("switch") || cls.contains("checkbox")) {
      return true
    }
    return false
  }

  private val AD_EXACT_LABELS = setOf(
    "quảng cáo",
    "tin tài trợ",
    "được tài trợ",
    "bài viết được tài trợ",
    "advertisement",
    "sponsored",
    "promoted",
    "adchoices",
    "google ads",
    "ads by google",
  )

  private val AD_PREFIXES = listOf(
    "quảng cáo:",
    "quảng cáo •",
    "tin tài trợ:",
    "được tài trợ bởi",
    "sponsored by",
    "advertisement",
    "ads by ",
  )
}
