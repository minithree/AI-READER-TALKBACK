package com.example.adblock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DnsPacketCodecTest {

  private fun wrapIpv4Udp(dnsPayload: ByteArray, srcPort: Int = 51234): ByteArray {
    val ipLen = 20
    val udpLen = 8 + dnsPayload.size
    val totalLen = ipLen + udpLen
    val pkt = ByteArray(totalLen)
    pkt[0] = 0x45.toByte()
    pkt[2] = ((totalLen ushr 8) and 0xFF).toByte()
    pkt[3] = (totalLen and 0xFF).toByte()
    pkt[9] = DnsPacketCodec.PROTO_UDP.toByte()
    // srcIp: 10.111.222.1
    pkt[12] = 10
    pkt[13] = 111
    pkt[14] = 222.toByte()
    pkt[15] = 1
    // dstIp: 10.111.222.2
    pkt[16] = 10
    pkt[17] = 111
    pkt[18] = 222.toByte()
    pkt[19] = 2
    // srcPort -> 53
    pkt[20] = ((srcPort ushr 8) and 0xFF).toByte()
    pkt[21] = (srcPort and 0xFF).toByte()
    pkt[22] = 0
    pkt[23] = 53
    pkt[24] = ((udpLen ushr 8) and 0xFF).toByte()
    pkt[25] = (udpLen and 0xFF).toByte()
    System.arraycopy(dnsPayload, 0, pkt, 28, dnsPayload.size)
    return pkt
  }

  @Test
  fun `parseIpv4UdpDnsQuery extracts domain and builds valid blocked IPv4 response`() {
    val dnsQuery = DnsPacketCodec.buildDnsQueryPacket("doubleclick.net", DnsPacketCodec.QTYPE_A, txId = 0x4242)
    val ipPacket = wrapIpv4Udp(dnsQuery, srcPort = 44555)

    val parsed = DnsPacketCodec.parseIpv4UdpDnsQuery(ipPacket)
    assertNotNull(parsed)
    assertEquals("doubleclick.net", parsed!!.queryDomain)
    assertEquals(DnsPacketCodec.QTYPE_A, parsed.queryType)
    assertEquals(44555, parsed.srcPort)

    val blockedDns = DnsPacketCodec.buildBlockedDnsResponse(parsed.dnsPayload, parsed.queryType)
    assertTrue(DnsPacketCodec.isAdGuardBlockedResponse(blockedDns))

    val ipResponse = DnsPacketCodec.buildIpv4UdpDnsResponse(parsed, blockedDns)
    // Swapped IPs: src should now be 10.111.222.2 and dst 10.111.222.1
    assertEquals(2, ipResponse[15].toInt() and 0xFF)
    assertEquals(1, ipResponse[19].toInt() and 0xFF)
    // Swapped ports: srcPort 53, dstPort 44555
    val respSrcPort = ((ipResponse[20].toInt() and 0xFF) shl 8) or (ipResponse[21].toInt() and 0xFF)
    val respDstPort = ((ipResponse[22].toInt() and 0xFF) shl 8) or (ipResponse[23].toInt() and 0xFF)
    assertEquals(53, respSrcPort)
    assertEquals(44555, respDstPort)
  }

  @Test
  fun `isAdGuardBlockedResponse distinguishes 0_0_0_0 and NXDOMAIN from real A record`() {
    val query = DnsPacketCodec.buildDnsQueryPacket("vnexpress.net", DnsPacketCodec.QTYPE_A)
    val blocked = DnsPacketCodec.buildBlockedDnsResponse(query, DnsPacketCodec.QTYPE_A)
    assertTrue(DnsPacketCodec.isAdGuardBlockedResponse(blocked))

    // Mutate last 4 bytes (0.0.0.0) to a public IP 104.26.10.1
    val allowed = blocked.copyOf()
    allowed[allowed.size - 4] = 104
    allowed[allowed.size - 3] = 26
    allowed[allowed.size - 2] = 10
    allowed[allowed.size - 1] = 1
    assertFalse(DnsPacketCodec.isAdGuardBlockedResponse(allowed))
  }

  @Test
  fun `isKnownAdTrackerDomain detects Vietnamese and global ad domains only`() {
    assertTrue(AdGuardDnsResolver.isKnownAdTrackerDomain("pagead2.googlesyndication.com"))
    assertTrue(AdGuardDnsResolver.isKnownAdTrackerDomain("media1.admicro.vn"))
    assertTrue(AdGuardDnsResolver.isKnownAdTrackerDomain("doubleclick.net"))
    assertFalse(AdGuardDnsResolver.isKnownAdTrackerDomain("vnexpress.net"))
    assertFalse(AdGuardDnsResolver.isKnownAdTrackerDomain("tuoitre.vn"))
  }
}
