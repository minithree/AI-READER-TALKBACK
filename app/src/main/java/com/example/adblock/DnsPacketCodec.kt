package com.example.adblock

import java.nio.ByteBuffer
import java.nio.ByteOrder

data class ParsedDnsPacket(
  val srcIp: ByteArray,
  val dstIp: ByteArray,
  val srcPort: Int,
  val dstPort: Int,
  val transactionId: Int,
  val queryDomain: String,
  val queryType: Int,
  val dnsPayload: ByteArray,
)

object DnsPacketCodec {

  const val PROTO_UDP = 17
  const val DNS_PORT = 53
  const val QTYPE_A = 1
  const val QTYPE_AAAA = 28

  fun parseIpv4UdpDnsQuery(packet: ByteArray, length: Int = packet.size): ParsedDnsPacket? {
    if (length < 28) return null
    val version = (packet[0].toInt() ushr 4) and 0x0F
    if (version != 4) return null

    val ihl = (packet[0].toInt() and 0x0F) * 4
    if (ihl < 20 || length < ihl + 8) return null

    val protocol = packet[9].toInt() and 0xFF
    if (protocol != PROTO_UDP) return null

    val srcIp = packet.copyOfRange(12, 16)
    val dstIp = packet.copyOfRange(16, 20)

    val srcPort = ((packet[ihl].toInt() and 0xFF) shl 8) or (packet[ihl + 1].toInt() and 0xFF)
    val dstPort = ((packet[ihl + 2].toInt() and 0xFF) shl 8) or (packet[ihl + 3].toInt() and 0xFF)
    if (dstPort != DNS_PORT) return null

    val udpLen = ((packet[ihl + 4].toInt() and 0xFF) shl 8) or (packet[ihl + 5].toInt() and 0xFF)
    val udpPayloadOffset = ihl + 8
    val availableUdpPayload = length - udpPayloadOffset
    val dnsLen = minOf(availableUdpPayload, (udpLen - 8).coerceAtLeast(0))
    if (dnsLen < 12) return null

    val dnsPayload = packet.copyOfRange(udpPayloadOffset, udpPayloadOffset + dnsLen)
    val flags = ((dnsPayload[2].toInt() and 0xFF) shl 8) or (dnsPayload[3].toInt() and 0xFF)
    val isResponse = (flags and 0x8000) != 0
    if (isResponse) return null

    val txId = ((dnsPayload[0].toInt() and 0xFF) shl 8) or (dnsPayload[1].toInt() and 0xFF)
    val (domain, qType) = parseQuestion(dnsPayload) ?: return null

    return ParsedDnsPacket(
      srcIp = srcIp,
      dstIp = dstIp,
      srcPort = srcPort,
      dstPort = dstPort,
      transactionId = txId,
      queryDomain = domain,
      queryType = qType,
      dnsPayload = dnsPayload,
    )
  }

  fun parseQuestion(dnsPayload: ByteArray): Pair<String, Int>? {
    if (dnsPayload.size < 17) return null
    val qdCount = ((dnsPayload[4].toInt() and 0xFF) shl 8) or (dnsPayload[5].toInt() and 0xFF)
    if (qdCount < 1) return null

    val labels = mutableListOf<String>()
    var idx = 12
    var safety = 0
    while (idx < dnsPayload.size && safety < 128) {
      safety++
      val len = dnsPayload[idx].toInt() and 0xFF
      if (len == 0) {
        idx++
        break
      }
      if ((len and 0xC0) == 0xC0) {
        // Compressed pointer in question section (rare, abort safely)
        return null
      }
      idx++
      if (idx + len > dnsPayload.size) return null
      labels.add(String(dnsPayload, idx, len, Charsets.US_ASCII))
      idx += len
    }

    if (labels.isEmpty() || idx + 4 > dnsPayload.size) return null
    val qType = ((dnsPayload[idx].toInt() and 0xFF) shl 8) or (dnsPayload[idx + 1].toInt() and 0xFF)
    return labels.joinToString(".").lowercase() to qType
  }

  fun buildIpv4UdpDnsResponse(
    query: ParsedDnsPacket,
    dnsResponsePayload: ByteArray,
  ): ByteArray {
    val ipHeaderLen = 20
    val udpHeaderLen = 8
    val totalLen = ipHeaderLen + udpHeaderLen + dnsResponsePayload.size
    val out = ByteArray(totalLen)
    val buf = ByteBuffer.wrap(out).order(ByteOrder.BIG_ENDIAN)

    // IPv4 header
    out[0] = 0x45.toByte() // version 4, IHL 5 (20 bytes)
    out[1] = 0x00
    buf.putShort(2, totalLen.toShort())
    buf.putShort(4, (query.transactionId and 0xFFFF).toShort())
    buf.putShort(6, 0x4000.toShort()) // Don't fragment
    out[8] = 64.toByte() // TTL
    out[9] = PROTO_UDP.toByte()
    buf.putShort(10, 0)
    // Swap source & destination IPs
    System.arraycopy(query.dstIp, 0, out, 12, 4)
    System.arraycopy(query.srcIp, 0, out, 16, 4)
    buf.putShort(10, computeIpChecksum(out, 0, ipHeaderLen).toShort())

    // UDP header
    val udpLen = udpHeaderLen + dnsResponsePayload.size
    buf.putShort(ipHeaderLen, query.dstPort.toShort())
    buf.putShort(ipHeaderLen + 2, query.srcPort.toShort())
    buf.putShort(ipHeaderLen + 4, udpLen.toShort())
    buf.putShort(ipHeaderLen + 6, 0)
    System.arraycopy(dnsResponsePayload, 0, out, ipHeaderLen + udpHeaderLen, dnsResponsePayload.size)

    val udpChecksum = computeUdpChecksum(
      srcIp = query.dstIp,
      dstIp = query.srcIp,
      udpPacket = out,
      udpOffset = ipHeaderLen,
      udpLength = udpLen,
    )
    buf.putShort(ipHeaderLen + 6, udpChecksum.toShort())
    return out
  }

  fun buildBlockedDnsResponse(dnsQueryPayload: ByteArray, qType: Int): ByteArray {
    if (dnsQueryPayload.size < 12) return dnsQueryPayload
    val questionEnd = findQuestionEndOffset(dnsQueryPayload) ?: return dnsQueryPayload
    val headerAndQuestion = dnsQueryPayload.copyOfRange(0, questionEnd)

    // Standard query response flags: QR=1, RD=1, RA=1 -> 0x8180 (NOERROR) or 0x8183 (NXDOMAIN)
    val includeZeroIpAnswer = qType == QTYPE_A || qType == QTYPE_AAAA
    val answerSize = if (qType == QTYPE_A) 16 else if (qType == QTYPE_AAAA) 28 else 0
    val result = ByteArray(headerAndQuestion.size + answerSize)
    System.arraycopy(headerAndQuestion, 0, result, 0, headerAndQuestion.size)

    result[2] = 0x81.toByte()
    result[3] = if (includeZeroIpAnswer) 0x80.toByte() else 0x83.toByte()
    // QDCOUNT = 1
    result[4] = 0x00
    result[5] = 0x01
    // ANCOUNT
    result[6] = 0x00
    result[7] = if (includeZeroIpAnswer) 0x01 else 0x00
    // NSCOUNT = 0, ARCOUNT = 0
    result[8] = 0x00
    result[9] = 0x00
    result[10] = 0x00
    result[11] = 0x00

    if (includeZeroIpAnswer) {
      var off = headerAndQuestion.size
      // Pointer to QNAME at offset 12 (0xC00C)
      result[off++] = 0xC0.toByte()
      result[off++] = 0x0C.toByte()
      // TYPE
      result[off++] = ((qType ushr 8) and 0xFF).toByte()
      result[off++] = (qType and 0xFF).toByte()
      // CLASS IN (1)
      result[off++] = 0x00
      result[off++] = 0x01
      // TTL = 60s
      result[off++] = 0x00
      result[off++] = 0x00
      result[off++] = 0x00
      result[off++] = 60.toByte()
      // RDLENGTH & RDATA (0.0.0.0 or ::)
      val rdLen = if (qType == QTYPE_A) 4 else 16
      result[off++] = 0x00
      result[off++] = rdLen.toByte()
      // Remaining rdLen bytes are already 0
    }
    return result
  }

  /**
   * Checks whether a DNS wire-format response indicates AdGuard blocked the domain
   * (either NXDOMAIN, 0.0.0.0 for A, or :: for AAAA).
   */
  fun isAdGuardBlockedResponse(dnsResponse: ByteArray): Boolean {
    if (dnsResponse.size < 12) return false
    val rcode = dnsResponse[3].toInt() and 0x0F
    if (rcode == 3) return true // NXDOMAIN

    val qdCount = ((dnsResponse[4].toInt() and 0xFF) shl 8) or (dnsResponse[5].toInt() and 0xFF)
    val anCount = ((dnsResponse[6].toInt() and 0xFF) shl 8) or (dnsResponse[7].toInt() and 0xFF)
    if (anCount == 0) return false

    var idx = 12
    repeat(qdCount) {
      idx = skipDnsName(dnsResponse, idx) ?: return false
      idx += 4
      if (idx > dnsResponse.size) return false
    }

    repeat(anCount) {
      idx = skipDnsName(dnsResponse, idx) ?: return false
      if (idx + 10 > dnsResponse.size) return false
      val type = ((dnsResponse[idx].toInt() and 0xFF) shl 8) or (dnsResponse[idx + 1].toInt() and 0xFF)
      val rdLen = ((dnsResponse[idx + 8].toInt() and 0xFF) shl 8) or (dnsResponse[idx + 9].toInt() and 0xFF)
      idx += 10
      if (idx + rdLen > dnsResponse.size) return false

      if (type == QTYPE_A && rdLen == 4) {
        val b0 = dnsResponse[idx].toInt() and 0xFF
        val b1 = dnsResponse[idx + 1].toInt() and 0xFF
        val b2 = dnsResponse[idx + 2].toInt() and 0xFF
        val b3 = dnsResponse[idx + 3].toInt() and 0xFF
        if ((b0 == 0 && b1 == 0 && b2 == 0 && b3 == 0) ||
          (b0 == 127 && b1 == 0 && b2 == 0 && b3 == 1)
        ) {
          return true
        }
      } else if (type == QTYPE_AAAA && rdLen == 16) {
        var allZero = true
        for (i in 0 until 16) {
          if (dnsResponse[idx + i].toInt() != 0) {
            allZero = false
            break
          }
        }
        if (allZero) return true
      }
      idx += rdLen
    }
    return false
  }

  /**
   * Builds a minimal DNS A-record query packet for testing AdGuard DNS resolution from the UI.
   */
  fun buildDnsQueryPacket(domain: String, qType: Int = QTYPE_A, txId: Int = 0x1A2B): ByteArray {
    val cleanLabels = domain.trim().trim('.').split('.').filter { it.isNotEmpty() }
    val nameBytesLen = cleanLabels.sumOf { 1 + it.length } + 1
    val out = ByteArray(12 + nameBytesLen + 4)
    out[0] = ((txId ushr 8) and 0xFF).toByte()
    out[1] = (txId and 0xFF).toByte()
    out[2] = 0x01 // RD=1
    out[3] = 0x00
    out[4] = 0x00
    out[5] = 0x01 // QDCOUNT = 1

    var off = 12
    for (label in cleanLabels) {
      val bytes = label.toByteArray(Charsets.US_ASCII)
      out[off++] = bytes.size.toByte()
      System.arraycopy(bytes, 0, out, off, bytes.size)
      off += bytes.size
    }
    out[off++] = 0x00 // terminator
    out[off++] = ((qType ushr 8) and 0xFF).toByte()
    out[off++] = (qType and 0xFF).toByte()
    out[off++] = 0x00
    out[off] = 0x01 // CLASS IN
    return out
  }

  private fun findQuestionEndOffset(dnsPayload: ByteArray): Int? {
    val afterName = skipDnsName(dnsPayload, 12) ?: return null
    val end = afterName + 4
    return if (end <= dnsPayload.size) end else null
  }

  private fun skipDnsName(buf: ByteArray, startOffset: Int): Int? {
    var idx = startOffset
    var steps = 0
    while (idx < buf.size && steps < 128) {
      steps++
      val len = buf[idx].toInt() and 0xFF
      if (len == 0) return idx + 1
      if ((len and 0xC0) == 0xC0) {
        return if (idx + 2 <= buf.size) idx + 2 else null
      }
      idx += 1 + len
    }
    return null
  }

  private fun computeIpChecksum(buf: ByteArray, offset: Int, length: Int): Int {
    var sum = 0L
    var i = offset
    while (i < offset + length) {
      if (i == offset + 10) {
        i += 2
        continue
      }
      val hi = buf[i].toInt() and 0xFF
      val lo = if (i + 1 < offset + length) buf[i + 1].toInt() and 0xFF else 0
      sum += (hi shl 8) or lo
      i += 2
    }
    while ((sum ushr 16) != 0L) {
      sum = (sum and 0xFFFFL) + (sum ushr 16)
    }
    return (sum.inv() and 0xFFFFL).toInt()
  }

  private fun computeUdpChecksum(
    srcIp: ByteArray,
    dstIp: ByteArray,
    udpPacket: ByteArray,
    udpOffset: Int,
    udpLength: Int,
  ): Int {
    var sum = 0L
    for (i in 0 until 4 step 2) {
      sum += ((srcIp[i].toInt() and 0xFF) shl 8) or (srcIp[i + 1].toInt() and 0xFF)
      sum += ((dstIp[i].toInt() and 0xFF) shl 8) or (dstIp[i + 1].toInt() and 0xFF)
    }
    sum += PROTO_UDP.toLong()
    sum += udpLength.toLong()

    var i = udpOffset
    val end = udpOffset + udpLength
    while (i < end) {
      if (i == udpOffset + 6) {
        i += 2
        continue
      }
      val hi = udpPacket[i].toInt() and 0xFF
      val lo = if (i + 1 < end) udpPacket[i + 1].toInt() and 0xFF else 0
      sum += (hi shl 8) or lo
      i += 2
    }
    while ((sum ushr 16) != 0L) {
      sum = (sum and 0xFFFFL) + (sum ushr 16)
    }
    val checksum = (sum.inv() and 0xFFFFL).toInt()
    return if (checksum == 0) 0xFFFF else checksum
  }
}
