package com.example.adblock

import com.example.model.AdGuardDnsMode
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.TimeUnit
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class DnsResolutionResult(
  val responsePayload: ByteArray?,
  val isBlockedByAdGuard: Boolean,
  val resolverUsed: String,
  val latencyMs: Long,
)

class AdGuardDnsResolver(
  private val httpClient: OkHttpClient = createDefaultDoHClient(),
) {

  private data class CachedDnsEntry(
    val payload: ByteArray,
    val isBlocked: Boolean,
    val expiresAtMs: Long,
  )

  private val dnsCache = object : LinkedHashMap<String, CachedDnsEntry>(128, 0.75f, true) {
    override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, CachedDnsEntry>?): Boolean {
      return size > MAX_CACHE_ENTRIES
    }
  }

  fun resolve(
    domain: String,
    qType: Int,
    dnsQueryPayload: ByteArray,
    mode: AdGuardDnsMode,
    protectSocket: ((DatagramSocket) -> Boolean)? = null,
  ): DnsResolutionResult {
    val startedAt = System.currentTimeMillis()
    val normalizedDomain = domain.trim().lowercase()

    val cacheKey = "${mode.name}:$qType:$normalizedDomain"
    val now = System.currentTimeMillis()
    synchronized(dnsCache) {
      val cached = dnsCache[cacheKey]
      if (cached != null && now < cached.expiresAtMs && dnsQueryPayload.size >= 2 && cached.payload.size >= 2) {
        val patched = cached.payload.copyOf()
        patched[0] = dnsQueryPayload[0]
        patched[1] = dnsQueryPayload[1]
        return DnsResolutionResult(
          responsePayload = patched,
          isBlockedByAdGuard = cached.isBlocked,
          resolverUsed = "AdGuard Cache",
          latencyMs = 1L,
        )
      }
    }

    // Step 1: Official AdGuard DNS-over-HTTPS (https://dns.adguard-dns.com/dns-query or family)
    val dohUrl = mode.dohUrl
    val dohResponse = executeDoH(dohUrl, dnsQueryPayload)
    if (dohResponse != null) {
      val blocked = DnsPacketCodec.isAdGuardBlockedResponse(dohResponse) ||
        isKnownAdTrackerDomain(normalizedDomain)
      val finalPayload = if (blocked && !DnsPacketCodec.isAdGuardBlockedResponse(dohResponse)) {
        DnsPacketCodec.buildBlockedDnsResponse(dnsQueryPayload, qType)
      } else {
        dohResponse
      }
      storeInCache(cacheKey, finalPayload, blocked)
      return DnsResolutionResult(
        responsePayload = finalPayload,
        isBlockedByAdGuard = blocked,
        resolverUsed = "AdGuard DoH (${mode.privateDnsHost})",
        latencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
      )
    }

    // Step 2: Protected UDP fallback directly to AdGuard DNS IPs (94.140.14.14 / 94.140.14.15)
    val udpResponse = executeUdpDns(mode.primaryIp, dnsQueryPayload, protectSocket)
    if (udpResponse != null) {
      val blocked = DnsPacketCodec.isAdGuardBlockedResponse(udpResponse) ||
        isKnownAdTrackerDomain(normalizedDomain)
      storeInCache(cacheKey, udpResponse, blocked)
      return DnsResolutionResult(
        responsePayload = udpResponse,
        isBlockedByAdGuard = blocked,
        resolverUsed = "AdGuard UDP (${mode.primaryIp})",
        latencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
      )
    }

    // Step 3: Local known-ad shield when network is momentarily unavailable
    if (isKnownAdTrackerDomain(normalizedDomain)) {
      val blockedPayload = DnsPacketCodec.buildBlockedDnsResponse(dnsQueryPayload, qType)
      storeInCache(cacheKey, blockedPayload, true)
      return DnsResolutionResult(
        responsePayload = blockedPayload,
        isBlockedByAdGuard = true,
        resolverUsed = "AdGuard Local Rule",
        latencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
      )
    }

    return DnsResolutionResult(
      responsePayload = null,
      isBlockedByAdGuard = false,
      resolverUsed = "Unavailable",
      latencyMs = (System.currentTimeMillis() - startedAt).coerceAtLeast(1L),
    )
  }

  private fun storeInCache(key: String, payload: ByteArray, isBlocked: Boolean) {
    if (payload.size < 12) return
    val ttlMs = if (isBlocked) BLOCKED_CACHE_TTL_MS else ALLOWED_CACHE_TTL_MS
    synchronized(dnsCache) {
      dnsCache[key] = CachedDnsEntry(
        payload = payload.copyOf(),
        isBlocked = isBlocked,
        expiresAtMs = System.currentTimeMillis() + ttlMs,
      )
    }
  }

  fun probeDomain(domain: String, mode: AdGuardDnsMode): DnsResolutionResult {
    val query = DnsPacketCodec.buildDnsQueryPacket(domain, DnsPacketCodec.QTYPE_A)
    return resolve(
      domain = domain,
      qType = DnsPacketCodec.QTYPE_A,
      dnsQueryPayload = query,
      mode = mode,
      protectSocket = null,
    )
  }

  private fun executeDoH(url: String, dnsQueryPayload: ByteArray): ByteArray? {
    return try {
      val request = Request.Builder()
        .url(url)
        .header("Accept", DNS_MESSAGE_MIME)
        .post(dnsQueryPayload.toRequestBody(DNS_MESSAGE_MEDIA_TYPE))
        .build()

      httpClient.newCall(request).execute().use { response ->
        if (!response.isSuccessful) return null
        val bytes = response.body?.bytes() ?: return null
        bytes.takeIf { it.size >= 12 }
      }
    } catch (_: Exception) {
      null
    }
  }

  private fun executeUdpDns(
    serverIp: String,
    dnsQueryPayload: ByteArray,
    protectSocket: ((DatagramSocket) -> Boolean)?,
  ): ByteArray? {
    var socket: DatagramSocket? = null
    return try {
      socket = DatagramSocket().apply {
        soTimeout = 2_500
      }
      protectSocket?.invoke(socket)
      val address = InetAddress.getByName(serverIp)
      val outPacket = DatagramPacket(dnsQueryPayload, dnsQueryPayload.size, address, DnsPacketCodec.DNS_PORT)
      socket.send(outPacket)

      val buf = ByteArray(1500)
      val inPacket = DatagramPacket(buf, buf.size)
      socket.receive(inPacket)
      buf.copyOfRange(0, inPacket.length).takeIf { it.size >= 12 }
    } catch (_: Exception) {
      null
    } finally {
      runCatching { socket?.close() }
    }
  }

  companion object {
    private const val MAX_CACHE_ENTRIES = 128
    private const val ALLOWED_CACHE_TTL_MS = 45_000L
    private const val BLOCKED_CACHE_TTL_MS = 120_000L
    private const val DNS_MESSAGE_MIME = "application/dns-message"
    private val DNS_MESSAGE_MEDIA_TYPE = DNS_MESSAGE_MIME.toMediaType()

    private val KNOWN_AD_SUFFIXES = listOf(
      "doubleclick.net",
      "googlesyndication.com",
      "googleadservices.com",
      "googletagservices.com",
      "adservice.google.com",
      "adnxs.com",
      "adsrvr.org",
      "criteo.com",
      "outbrain.com",
      "taboola.com",
      "mgid.com",
      "admicro.vn",
      "eclick.vn",
      "ants.vn",
      "novanet.vn",
      "polyad.net",
      "facebook.com/tr",
      "an.facebook.com",
      "ads.tiktok.com",
      "applovin.com",
      "unityads.unity3d.com",
      "vungle.com",
      "chartboost.com",
      "mopub.com",
      "app-measurement.com",
    )

    fun isKnownAdTrackerDomain(domain: String): Boolean {
      val clean = domain.trim().trimEnd('.').lowercase()
      if (clean.isEmpty()) return false
      return KNOWN_AD_SUFFIXES.any { suffix ->
        clean == suffix || clean.endsWith(".$suffix")
      }
    }

    fun createDefaultDoHClient(): OkHttpClient {
      val bootstrapDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
          return when (hostname.lowercase()) {
            "dns.adguard-dns.com", "dns.adguard.com" -> listOf(
              InetAddress.getByName("94.140.14.14"),
              InetAddress.getByName("94.140.15.15"),
            )
            "family.adguard-dns.com", "dns-family.adguard.com" -> listOf(
              InetAddress.getByName("94.140.14.15"),
              InetAddress.getByName("94.140.15.16"),
            )
            else -> Dns.SYSTEM.lookup(hostname)
          }
        }
      }

      return OkHttpClient.Builder()
        .dns(bootstrapDns)
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .writeTimeout(4, TimeUnit.SECONDS)
        .build()
    }
  }
}
