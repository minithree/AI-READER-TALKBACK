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

  private const val MAX_TRAVERSAL_NODES = 180
  private const val MAX_TRAVERSAL_DEPTH = 24

  private class VisitBudget(var visited: Int = 0) {
    fun tryConsume(): Boolean {
      if (visited >= MAX_TRAVERSAL_NODES) return false
      visited++
      return true
    }
  }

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
    "twitter",
    "x.android",
    "barcelona",
    "threads",
    "reddit",
    "substack",
    "medium",
    "telegram",
  )

  private val SOCIAL_FEED_PACKAGES = listOf(
    "twitter",
    "x.android",
    "barcelona",
    "threads",
    "facebook",
    "reddit",
  )

  private val SENTENCE_SPLIT_REGEX = Regex("""(?<!\bTP)(?<!\bThS)(?<!\bTS)(?<!\bMr)(?<!\bDr)(?<!\d)(?<=[.!?…])\s+""")
  private val SHORT_COUNTER_REGEX = Regex("""^[\d.,]+(\s*[kmbnKMBN])?$""")
  private val SOCIAL_STAT_LINE_REGEX = Regex(
    """^[\d.,]+\s*[kmbKMB]?\s*(likes?|replies|reply|reposts?|retweets?|quotes?|views?|shares?|bookmarks?|comments?|followers?|following|lượt thích|lượt xem|bình luận|trả lời|đăng lại|chia sẻ|theo dõi)\.?$""",
    RegexOption.IGNORE_CASE,
  )
  private val RELATIVE_TIME_REGEX = Regex(
    """^[·•\s]*\d+\s*(s|m|h|d|w|y|giây|phút|giờ|ngày|tuần|tháng|năm)[·•\s]*$""",
    RegexOption.IGNORE_CASE,
  )
  private val SINGLE_HANDLE_REGEX = Regex("""^@[A-Za-z0-9_.]+(\s*[·•]\s*\d+\s*[smhdwy])?$""")

  fun isSocialFeedPackage(packageName: String?): Boolean {
    val pkg = packageName?.lowercase().orEmpty()
    if (pkg.isBlank()) return false
    return SOCIAL_FEED_PACKAGES.any { pkg.contains(it) }
  }

  fun isArticleOrWebContext(
    packageName: String?,
    className: String?,
    rawText: String,
  ): Boolean {
    val pkg = packageName?.lowercase().orEmpty()
    val cls = className?.lowercase().orEmpty()
    val trimmedLen = rawText.trim().length
    val hasMultipleLines = rawText.contains('\n')
    val isLongBody = trimmedLen >= 55
    val isSocial = isSocialFeedPackage(packageName)
    val isWebOrNews = cls.contains("webview") ||
      WEB_NEWS_PACKAGES.any { pkg.contains(it) }
    val minLen = if (isSocial) 10 else 20
    return hasMultipleLines || isLongBody || (isWebOrNews && trimmedLen >= minLen)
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
   * Collects readable small-paragraph chunks directly from the active screen [rootNode]
   * (used by the floating sidebar "Đọc trang" and "Cuộn & Đọc" actions).
   */
  fun collectVisibleScreenQueue(
    rootNode: AccessibilityNodeInfo?,
    filterAdNoise: Boolean = false,
    isSocialContext: Boolean = false,
  ): ArticleReadingQueue {
    if (rootNode == null) return ArticleReadingQueue(emptyList(), 0, emptyList())
    val minChunkChars = if (isSocialContext) 14 else 20
    val chunks = collectChunksFromSubtree(
      subtreeRoot = rootNode,
      filterAdNoise = filterAdNoise,
      filterSocialNoise = isSocialContext,
      minChunkChars = minChunkChars,
      maxChunks = 45,
    )
    return ArticleReadingQueue(
      lines = chunks.map { it.text },
      startIndex = 0,
      chunks = chunks,
    )
  }

  /**
   * Builds a continuous queue of small paragraph chunks ("đoạn nhỏ") starting from the
   * touched/focused paragraph or social post inside [sourceNode] (including X/Threads post cards)
   * and appending subsequent readable paragraphs/posts below it, each carrying its [ChunkBounds].
   */
  fun collectArticleQueueFromFocus(
    sourceNode: AccessibilityNodeInfo,
    sourceText: String,
    sourceBounds: Rect,
    touchY: Int?,
    rootNode: AccessibilityNodeInfo?,
    includeFollowingNodes: Boolean,
    filterAdNoise: Boolean = false,
    isSocialContext: Boolean = false,
  ): ArticleReadingQueue {
    val srcChunkBounds = ChunkBounds(
      left = sourceBounds.left,
      top = sourceBounds.top,
      right = sourceBounds.right,
      bottom = sourceBounds.bottom,
    )
    val minChunkChars = if (isSocialContext) 14 else 20
    val childCount = runCatching { sourceNode.childCount }.getOrDefault(0)

    // If focus landed on a WebView, scrollable container, or X/Threads post card, extract chunks
    if (childCount > 0) {
      val containerChunks = collectChunksFromSubtree(
        subtreeRoot = sourceNode,
        filterAdNoise = filterAdNoise,
        filterSocialNoise = isSocialContext,
        minChunkChars = minChunkChars,
        maxChunks = 45,
      )
      if (containerChunks.isNotEmpty()) {
        val startIndex = pickStartChunkIndexByTouchY(containerChunks, touchY)
        if (!includeFollowingNodes || rootNode == null || containerChunks.size >= 45) {
          return ArticleReadingQueue(
            lines = containerChunks.map { it.text },
            startIndex = startIndex,
            chunks = containerChunks,
          )
        }
        val combined = containerChunks.toMutableList()
        val seen = containerChunks.map { it.text }.toHashSet()
        appendFollowingChunksFromRoot(
          rootNode = rootNode,
          afterBottomY = sourceBounds.bottom,
          anchorBounds = sourceBounds,
          anchorText = sourceText,
          filterAdNoise = filterAdNoise,
          filterSocialNoise = isSocialContext,
          minChunkChars = minChunkChars,
          outChunks = combined,
          seenTexts = seen,
          maxTotalChunks = 45,
        )
        return ArticleReadingQueue(
          lines = combined.map { it.text },
          startIndex = startIndex,
          chunks = combined,
        )
      }
    }

    val rawPrimaryTexts = splitIntoSmallParagraphChunks(sourceText)
    val primaryTexts = if (isSocialContext) {
      rawPrimaryTexts.filterNot { isSocialUiNoise(it) }.ifEmpty { rawPrimaryTexts }
    } else {
      rawPrimaryTexts
    }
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
    appendFollowingChunksFromRoot(
      rootNode = rootNode,
      afterBottomY = sourceBounds.bottom,
      anchorBounds = sourceBounds,
      anchorText = sourceText,
      filterAdNoise = filterAdNoise,
      filterSocialNoise = isSocialContext,
      minChunkChars = minChunkChars,
      outChunks = collectedChunks,
      seenTexts = seenTexts,
      maxTotalChunks = 45,
    )

    return ArticleReadingQueue(
      lines = collectedChunks.map { it.text },
      startIndex = startIndex,
      chunks = collectedChunks,
    )
  }

  private fun appendFollowingChunksFromRoot(
    rootNode: AccessibilityNodeInfo,
    afterBottomY: Int,
    anchorBounds: Rect,
    anchorText: String,
    filterAdNoise: Boolean,
    filterSocialNoise: Boolean,
    minChunkChars: Int,
    outChunks: MutableList<ReadingChunk>,
    seenTexts: HashSet<String>,
    maxTotalChunks: Int,
  ) {
    val budget = VisitBudget()
    var foundAnchor = false
    val normalizedAnchor = anchorText.trim()

    fun walk(node: AccessibilityNodeInfo, depth: Int): Boolean {
      if (outChunks.size >= maxTotalChunks || depth > MAX_TRAVERSAL_DEPTH) return false
      if (!budget.tryConsume()) return false
      val visible = runCatching { node.isVisibleToUser }.getOrDefault(false)
      if (!visible) return false

      val rect = Rect()
      runCatching { node.getBoundsInScreen(rect) }
      val nodeText = extractPreferredNodeText(node)

      if (!foundAnchor && rect == anchorBounds &&
        (normalizedAnchor.isEmpty() || nodeText == normalizedAnchor)
      ) {
        foundAnchor = true
        return false
      }

      var childYielded = false
      val count = runCatching { node.childCount }.getOrDefault(0)
      for (i in 0 until count) {
        if (outChunks.size >= maxTotalChunks) break
        val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
        try {
          if (walk(child, depth + 1)) {
            childYielded = true
          }
        } finally {
          @Suppress("DEPRECATION")
          runCatching { child.recycle() }
        }
      }

      if (childYielded) return true

      if ((foundAnchor || rect.top >= afterBottomY - 8) &&
        isSubstantiveReadableNode(
          node = node,
          nodeText = nodeText,
          minChars = minChunkChars,
          filterAdNoise = filterAdNoise,
          filterSocialNoise = filterSocialNoise,
        )
      ) {
        val blockBounds = ChunkBounds(rect.left, rect.top, rect.right, rect.bottom)
        val subTexts = splitIntoSmallParagraphChunks(nodeText)
        var addedAny = false
        subTexts.forEachIndexed { subIdx, subText ->
          if (outChunks.size >= maxTotalChunks) return@forEachIndexed
          if (filterAdNoise && isAdNoiseText(subText)) return@forEachIndexed
          if (filterSocialNoise && isSocialUiNoise(subText)) return@forEachIndexed
          if (seenTexts.add(subText)) {
            val subBounds = computeSubChunkBounds(blockBounds, subIdx, subTexts.size)
            outChunks.add(ReadingChunk(text = subText, bounds = subBounds))
            addedAny = true
          }
        }
        return addedAny
      }

      return false
    }

    walk(rootNode, 0)
  }

  private fun collectChunksFromSubtree(
    subtreeRoot: AccessibilityNodeInfo,
    filterAdNoise: Boolean,
    filterSocialNoise: Boolean,
    minChunkChars: Int,
    maxChunks: Int,
  ): List<ReadingChunk> {
    val chunks = mutableListOf<ReadingChunk>()
    val seen = HashSet<String>()
    val budget = VisitBudget()

    fun walk(node: AccessibilityNodeInfo, depth: Int): Boolean {
      if (chunks.size >= maxChunks || depth > MAX_TRAVERSAL_DEPTH) return false
      if (!budget.tryConsume()) return false
      val visible = runCatching { node.isVisibleToUser }.getOrDefault(false)
      if (!visible) return false

      var childYielded = false
      val count = runCatching { node.childCount }.getOrDefault(0)
      for (i in 0 until count) {
        if (chunks.size >= maxChunks) break
        val child = runCatching { node.getChild(i) }.getOrNull() ?: continue
        try {
          if (walk(child, depth + 1)) {
            childYielded = true
          }
        } finally {
          @Suppress("DEPRECATION")
          runCatching { child.recycle() }
        }
      }

      if (childYielded) return true

      val nodeText = extractPreferredNodeText(node)
      if (!isSubstantiveReadableNode(
          node = node,
          nodeText = nodeText,
          minChars = minChunkChars,
          filterAdNoise = filterAdNoise,
          filterSocialNoise = filterSocialNoise,
        )
      ) {
        return false
      }

      val rect = Rect()
      node.getBoundsInScreen(rect)
      val blockBounds = ChunkBounds(rect.left, rect.top, rect.right, rect.bottom)
      val subTexts = splitIntoSmallParagraphChunks(nodeText)
      var added = false
      subTexts.forEachIndexed { idx, sub ->
        if (chunks.size >= maxChunks) return@forEachIndexed
        if (filterAdNoise && isAdNoiseText(sub)) return@forEachIndexed
        if (filterSocialNoise && isSocialUiNoise(sub)) return@forEachIndexed
        if (seen.add(sub)) {
          chunks.add(
            ReadingChunk(
              text = sub,
              bounds = computeSubChunkBounds(blockBounds, idx, subTexts.size),
            ),
          )
          added = true
        }
      }
      return added
    }

    walk(subtreeRoot, 0)
    return chunks
  }

  private fun extractPreferredNodeText(node: AccessibilityNodeInfo): String {
    val rawText = node.text?.toString()?.trim()
    if (!rawText.isNullOrBlank()) return rawText
    return node.contentDescription?.toString()?.trim().orEmpty()
  }

  private fun isSubstantiveReadableNode(
    node: AccessibilityNodeInfo,
    nodeText: String,
    minChars: Int,
    filterAdNoise: Boolean,
    filterSocialNoise: Boolean,
  ): Boolean {
    if (nodeText.length < minChars) return false
    if (!nodeText.any { it.isLetter() }) return false
    if (isLikelyUiChrome(node, nodeText)) return false
    if (filterAdNoise && isAdNoiseText(nodeText)) return false
    if (filterSocialNoise && isSocialUiNoise(nodeText)) return false
    return true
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

  fun isSocialUiNoise(text: String): Boolean {
    val trimmed = text.trim()
    if (trimmed.isEmpty()) return true
    if (trimmed.length > 60) return false
    val lower = trimmed.lowercase()
    if (SOCIAL_EXACT_NOISE.contains(lower)) return true
    if (SHORT_COUNTER_REGEX.matches(trimmed)) return true
    if (SOCIAL_STAT_LINE_REGEX.matches(trimmed)) return true
    if (RELATIVE_TIME_REGEX.matches(trimmed)) return true
    if (SINGLE_HANDLE_REGEX.matches(trimmed)) return true
    return false
  }

  private fun isLikelyUiChrome(node: AccessibilityNodeInfo, nodeText: String): Boolean {
    val cls = node.className?.toString()?.lowercase().orEmpty()
    if (cls.contains("edittext") || cls.contains("switch") || cls.contains("checkbox") ||
      cls.contains("radiobutton") || cls.contains("seekbar")
    ) {
      return true
    }
    // On X and Threads, clickable post containers can use Button roles; preserve long prose blocks.
    if (cls.contains("button")) {
      return nodeText.length < 28 || isSocialUiNoise(nodeText)
    }
    return false
  }

  private val SOCIAL_EXACT_NOISE = setOf(
    "like",
    "reply",
    "repost",
    "retweet",
    "quote",
    "share",
    "bookmark",
    "follow",
    "following",
    "subscribe",
    "subscribed",
    "show more",
    "read more",
    "translate post",
    "see translation",
    "view post",
    "thích",
    "trả lời",
    "đăng lại",
    "chia sẻ",
    "lưu",
    "theo dõi",
    "đang theo dõi",
    "xem thêm",
    "dịch bài đăng",
    "xem bản dịch",
  )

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
