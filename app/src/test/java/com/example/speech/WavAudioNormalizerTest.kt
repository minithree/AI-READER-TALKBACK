package com.example.speech

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WavAudioNormalizerTest {

  @Test
  fun `wraps headerless pcm bytes with valid 44-byte riff wave header`() {
    val pcm = byteArrayOf(0x01, 0x02, 0x03, 0x04, 0x05, 0x06)
    val wav = WavAudioNormalizer.ensurePlayableWavBytes(pcm, "audio/l16;rate=24000")

    assertEquals(44 + pcm.size, wav.size)
    assertTrue(WavAudioNormalizer.hasRiffWaveHeader(wav))
    assertEquals(24_000, WavAudioNormalizer.extractSampleRateHz("audio/l16;codec=pcm;rate=24000"))
  }

  @Test
  fun `preserves existing riff wav or id3 mp3 headers without double wrapping`() {
    val existingWav = WavAudioNormalizer.wrapPcm16MonoAsWav(byteArrayOf(9, 10, 11, 12))
    val unchangedWav = WavAudioNormalizer.ensurePlayableWavBytes(existingWav, "audio/wav")
    assertEquals(existingWav.size, unchangedWav.size)

    val existingMp3 = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 0x03, 0x00)
    assertTrue(WavAudioNormalizer.hasMp3Header(existingMp3))
    assertFalse(WavAudioNormalizer.hasRiffWaveHeader(existingMp3))
    val unchangedMp3 = WavAudioNormalizer.ensurePlayableWavBytes(existingMp3, "audio/mpeg")
    assertEquals(existingMp3.size, unchangedMp3.size)
  }

  @Test
  fun `sanitizes decorative bullets and collapses whitespace for speech`() {
    val raw = "Tin nổi bật  •  Việt Nam\u00A0vô   địch ★"
    assertEquals("Tin nổi bật , Việt Nam vô địch ,", WavAudioNormalizer.sanitizeTextForSpeech(raw))
  }
}
