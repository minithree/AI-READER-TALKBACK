package com.example.accessibility

import com.example.model.ChunkBounds
import com.example.model.ReadingChunk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ArticleLineSplitterTest {

  @Test
  fun `splits multi-paragraph news article into individual readable lines`() {
    val raw = """
      TP.HCM ghi nhận lượng mưa lớn vào chiều nay. Nhiều tuyến đường trung tâm bị ngập nhẹ.
      Người dân được khuyến cáo di chuyển chậm để đảm bảo an toàn.
    """.trimIndent()

    val lines = ArticleLineSplitter.splitIntoReadableLines(raw, maxLineChars = 90)
    assertEquals(3, lines.size)
    assertEquals("TP.HCM ghi nhận lượng mưa lớn vào chiều nay.", lines[0])
    assertEquals("Nhiều tuyến đường trung tâm bị ngập nhẹ.", lines[1])
    assertEquals("Người dân được khuyến cáo di chuyển chậm để đảm bảo an toàn.", lines[2])
  }

  @Test
  fun `detects web and news context appropriately`() {
    assertTrue(
      ArticleLineSplitter.isArticleOrWebContext(
        packageName = "com.android.chrome",
        className = "android.webkit.WebView",
        rawText = "Tin tức thời sự nổi bật hôm nay tại Việt Nam.",
      ),
    )
  }

  @Test
  fun `estimates touched line index proportionally from node vertical bounds`() {
    val top = 100
    val bottom = 500
    assertEquals(0, ArticleLineSplitter.estimateTouchedLineIndex(4, top, bottom, 120))
    assertEquals(1, ArticleLineSplitter.estimateTouchedLineIndex(4, top, bottom, 250))
    assertEquals(2, ArticleLineSplitter.estimateTouchedLineIndex(4, top, bottom, 350))
    assertEquals(3, ArticleLineSplitter.estimateTouchedLineIndex(4, top, bottom, 480))
  }

  @Test
  fun `filters ad noise labels without dropping real news lines`() {
    assertTrue(ArticleLineSplitter.isAdNoiseText("Quảng cáo"))
    assertTrue(ArticleLineSplitter.isAdNoiseText("Tin tài trợ: Khuyến mãi lớn"))
    assertTrue(ArticleLineSplitter.isAdNoiseText("Advertisement"))
    assertFalse(ArticleLineSplitter.isAdNoiseText("Bản tin thời tiết dự báo trời nắng ấm vào cuối tuần."))
  }

  @Test
  fun `splitIntoSmallParagraphChunks keeps paragraphs cohesive and splits long ones cleanly`() {
    val raw = """
      Tighten the international curriculum to ensure students in grades 1-9 'learn enough Vietnamese and history'.
      The Ministry of Education and Training proposes not teaching international programs in preschool and grades 1-9. Children can transfer to public schools smoothly.
      First long sentence stays intact here with clear context for students. Second long sentence adds policy details about private schools across Vietnam. Third sentence concludes the regulatory plan cleanly.
    """.trimIndent()

    val chunks = ArticleLineSplitter.splitIntoSmallParagraphChunks(raw, targetMaxChars = 170)
    assertEquals(4, chunks.size)
    assertEquals(
      "Tighten the international curriculum to ensure students in grades 1-9 'learn enough Vietnamese and history'.",
      chunks[0],
    )
    assertEquals(
      "The Ministry of Education and Training proposes not teaching international programs in preschool and grades 1-9. Children can transfer to public schools smoothly.",
      chunks[1],
    )
  }

  @Test
  fun `computeSubChunkBounds and pickStartChunkIndexByTouchY locate tapped red chunk`() {
    val parent = ChunkBounds(left = 20, top = 100, right = 1000, bottom = 700)
    val c0 = ReadingChunk("Đoạn 1", ArticleLineSplitter.computeSubChunkBounds(parent, 0, 3))
    val c1 = ReadingChunk("Đoạn 2", ArticleLineSplitter.computeSubChunkBounds(parent, 1, 3))
    val c2 = ReadingChunk("Đoạn 3", ArticleLineSplitter.computeSubChunkBounds(parent, 2, 3))

    assertEquals(100, c0.bounds?.top)
    assertEquals(300, c1.bounds?.top)
    assertEquals(700, c2.bounds?.bottom)

    assertEquals(0, ArticleLineSplitter.pickStartChunkIndexByTouchY(listOf(c0, c1, c2), 180))
    assertEquals(1, ArticleLineSplitter.pickStartChunkIndexByTouchY(listOf(c0, c1, c2), 410))
    assertEquals(2, ArticleLineSplitter.pickStartChunkIndexByTouchY(listOf(c0, c1, c2), 620))
  }

  @Test
  fun `blank line whitespace separates wrapped paragraphs cleanly`() {
    val raw = """
      Tiêu đề bài báo
      với dòng ngắt mềm.

      Đoạn văn thứ hai gồm nhiều câu
      được xuống dòng trong cùng một đoạn.

      Đoạn văn thứ ba ngắn gọn.
    """.trimIndent()

    val chunks = ArticleLineSplitter.splitIntoSmallParagraphChunks(raw)
    assertEquals(3, chunks.size)
    assertEquals("Tiêu đề bài báo với dòng ngắt mềm.", chunks[0])
    assertEquals("Đoạn văn thứ hai gồm nhiều câu được xuống dòng trong cùng một đoạn.", chunks[1])
    assertEquals("Đoạn văn thứ ba ngắn gọn.", chunks[2])
  }

  @Test
  fun `detects X and Threads apps as readable social feeds`() {
    assertTrue(ArticleLineSplitter.isSocialFeedPackage("com.twitter.android"))
    assertTrue(ArticleLineSplitter.isSocialFeedPackage("com.instagram.barcelona"))
    assertTrue(
      ArticleLineSplitter.isArticleOrWebContext(
        packageName = "com.twitter.android",
        className = "android.view.ViewGroup",
        rawText = "Bài đăng X ngắn gọn.",
      ),
    )
    assertTrue(
      ArticleLineSplitter.isArticleOrWebContext(
        packageName = "com.instagram.barcelona",
        className = "android.widget.TextView",
        rawText = "Thread mới trên Threads.",
      ),
    )
  }

  @Test
  fun `filters social engagement buttons and counters while preserving post content`() {
    assertTrue(ArticleLineSplitter.isSocialUiNoise("Like"))
    assertTrue(ArticleLineSplitter.isSocialUiNoise("Đăng lại"))
    assertTrue(ArticleLineSplitter.isSocialUiNoise("1.2K likes"))
    assertTrue(ArticleLineSplitter.isSocialUiNoise("@elonmusk · 2h"))
    assertTrue(ArticleLineSplitter.isSocialUiNoise("15m"))
    assertFalse(ArticleLineSplitter.isSocialUiNoise("Hôm nay AI đang thay đổi cách chúng ta đọc tin tức nhanh hơn rất nhiều."))
  }
}
