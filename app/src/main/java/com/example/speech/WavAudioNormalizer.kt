package com.example.speech

import java.nio.ByteBuffer
import java.nio.ByteOrder

object WavAudioNormalizer {

  private const val DEFAULT_SAMPLE_RATE_HZ = 24_000
  private const val NUM_CHANNELS = 1
  private const val BITS_PER_SAMPLE = 16
  private val RATE_PARAM_REGEX = Regex("rate=(\\d+)", RegexOption.IGNORE_CASE)

  fun hasRiffWaveHeader(bytes: ByteArray): Boolean {
    if (bytes.size < 12) return false
    return bytes[0] == 'R'.code.toByte() &&
      bytes[1] == 'I'.code.toByte() &&
      bytes[2] == 'F'.code.toByte() &&
      bytes[3] == 'F'.code.toByte() &&
      bytes[8] == 'W'.code.toByte() &&
      bytes[9] == 'A'.code.toByte() &&
      bytes[10] == 'V'.code.toByte() &&
      bytes[11] == 'E'.code.toByte()
  }

  fun hasMp3Header(bytes: ByteArray): Boolean {
    if (bytes.size < 3) return false
    val isId3 = bytes[0] == 'I'.code.toByte() &&
      bytes[1] == 'D'.code.toByte() &&
      bytes[2] == '3'.code.toByte()
    val isSync = (bytes[0].toInt() and 0xFF) == 0xFF && (bytes[1].toInt() and 0xE0) == 0xE0
    return isId3 || isSync
  }

  fun extractSampleRateHz(mimeType: String?): Int {
    if (mimeType.isNullOrBlank()) return DEFAULT_SAMPLE_RATE_HZ
    val match = RATE_PARAM_REGEX.find(mimeType)?.groupValues?.getOrNull(1)?.toIntOrNull()
    return match?.takeIf { it in 8_000..96_000 } ?: DEFAULT_SAMPLE_RATE_HZ
  }

  fun ensurePlayableWavBytes(rawBytes: ByteArray, mimeType: String?): ByteArray {
    if (rawBytes.isEmpty()) return rawBytes
    if (hasRiffWaveHeader(rawBytes) || hasMp3Header(rawBytes)) {
      return rawBytes
    }
    val sampleRate = extractSampleRateHz(mimeType)
    return wrapPcm16MonoAsWav(rawBytes, sampleRate)
  }

  fun wrapPcm16MonoAsWav(
    pcmBytes: ByteArray,
    sampleRateHz: Int = DEFAULT_SAMPLE_RATE_HZ,
  ): ByteArray {
    val byteRate = sampleRateHz * NUM_CHANNELS * BITS_PER_SAMPLE / 8
    val blockAlign = NUM_CHANNELS * BITS_PER_SAMPLE / 8
    val dataSize = pcmBytes.size
    val chunkSize = 36 + dataSize

    val buffer = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
    buffer.put('R'.code.toByte())
    buffer.put('I'.code.toByte())
    buffer.put('F'.code.toByte())
    buffer.put('F'.code.toByte())
    buffer.putInt(chunkSize)
    buffer.put('W'.code.toByte())
    buffer.put('A'.code.toByte())
    buffer.put('V'.code.toByte())
    buffer.put('E'.code.toByte())
    buffer.put('f'.code.toByte())
    buffer.put('m'.code.toByte())
    buffer.put('t'.code.toByte())
    buffer.put(' '.code.toByte())
    buffer.putInt(16) // Subchunk1Size for PCM
    buffer.putShort(1.toShort()) // AudioFormat = 1 (PCM)
    buffer.putShort(NUM_CHANNELS.toShort())
    buffer.putInt(sampleRateHz)
    buffer.putInt(byteRate)
    buffer.putShort(blockAlign.toShort())
    buffer.putShort(BITS_PER_SAMPLE.toShort())
    buffer.put('d'.code.toByte())
    buffer.put('a'.code.toByte())
    buffer.put('t'.code.toByte())
    buffer.put('a'.code.toByte())
    buffer.putInt(dataSize)
    buffer.put(pcmBytes)
    return buffer.array()
  }

  fun sanitizeTextForSpeech(rawText: String): String {
    return rawText
      .replace('\u00A0', ' ')
      .replace(Regex("[•▪◦‣◆◇★☆]+"), ", ")
      .replace(Regex("\\s+"), " ")
      .trim()
  }
}
