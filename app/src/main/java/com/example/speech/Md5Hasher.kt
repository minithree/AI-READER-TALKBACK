package com.example.speech

import java.security.MessageDigest

object Md5Hasher {
  fun md5Hex(input: String): String {
    val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
    return digest.joinToString(separator = "") { byte -> "%02x".format(byte) }
  }

  fun cacheFileName(text: String): String = "tts_${md5Hex(text)}.mp3"
}
