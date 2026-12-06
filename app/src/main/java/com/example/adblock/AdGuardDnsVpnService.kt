package com.example.adblock

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import android.util.Log
import com.example.MainActivity
import com.example.R
import com.example.model.AdGuardDnsMode
import com.example.speech.TalkBackEngine
import java.io.FileInputStream
import java.io.FileOutputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

class AdGuardDnsVpnService : VpnService() {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private var vpnInterface: ParcelFileDescriptor? = null
  private var tunnelJob: Job? = null
  private val writeLock = Any()
  private val queryConcurrency = Semaphore(24)

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP) {
      stopVpnTunnel()
      stopSelf()
      return START_NOT_STICKY
    }

    ensureNotificationChannel()
    val notification = buildNotification()
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      startForeground(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }

    val modeName = intent?.getStringExtra(EXTRA_DNS_MODE)
    val mode = runCatching {
      if (modeName != null) AdGuardDnsMode.valueOf(modeName) else null
    }.getOrNull() ?: TalkBackEngine.getCoordinator(applicationContext).config.value.adGuardDnsMode

    startVpnTunnel(mode)
    return START_STICKY
  }

  private fun startVpnTunnel(mode: AdGuardDnsMode) {
    tunnelJob?.cancel()
    runCatching { vpnInterface?.close() }
    vpnInterface = null

    val builder = Builder()
      .setSession("TalkBack AI • AdGuard DNS")
      .setMtu(1500)
      .addAddress(TUN_LOCAL_ADDRESS, 32)
      .addDnsServer(TUN_DNS_ADDRESS)
      .addRoute(TUN_DNS_ADDRESS, 32)
      .allowBypass()

    runCatching {
      builder.addDisallowedApplication(applicationContext.packageName)
    }

    val established = runCatching { builder.establish() }.getOrNull()
    if (established == null) {
      Log.w(TAG, "VpnService.Builder.establish() returned null (VPN permission missing or revoked)")
      TalkBackEngine.setAdGuardVpnActive(false)
      stopSelf()
      return
    }

    vpnInterface = established
    TalkBackEngine.setAdGuardVpnActive(true)

    val resolver = TalkBackEngine.getDnsResolver()
    tunnelJob = scope.launch {
      val inputStream = FileInputStream(established.fileDescriptor)
      val outputStream = FileOutputStream(established.fileDescriptor)
      val buffer = ByteArray(2048)

      val pollFd = StructPollfd().apply {
        fd = established.fileDescriptor
        events = OsConstants.POLLIN.toShort()
      }
      val pollFds = arrayOf(pollFd)

      try {
        while (isActive) {
          val ready = try {
            Os.poll(pollFds, 400)
          } catch (e: ErrnoException) {
            if (e.errno == OsConstants.EINTR) continue
            throw e
          }
          if (ready == 0) continue

          val length = inputStream.read(buffer)
          if (length <= 0) {
            if (length < 0) break
            Thread.sleep(15L)
            continue
          }

          val packetCopy = buffer.copyOfRange(0, length)
          val parsed = DnsPacketCodec.parseIpv4UdpDnsQuery(packetCopy, length) ?: continue

          launch {
            queryConcurrency.withPermit {
              val result = resolver.resolve(
                domain = parsed.queryDomain,
                qType = parsed.queryType,
                dnsQueryPayload = parsed.dnsPayload,
                mode = mode,
                protectSocket = { socket -> protect(socket) },
              )
              val responseDns = result.responsePayload ?: return@withPermit
              val ipResponse = DnsPacketCodec.buildIpv4UdpDnsResponse(parsed, responseDns)
              synchronized(writeLock) {
                runCatching {
                  outputStream.write(ipResponse)
                  outputStream.flush()
                }
              }
              TalkBackEngine.recordDnsQuery(
                domain = parsed.queryDomain,
                blocked = result.isBlockedByAdGuard,
                resolverUsed = result.resolverUsed,
                latencyMs = result.latencyMs,
              )
            }
          }
        }
      } catch (e: Exception) {
        if (isActive) {
          Log.d(TAG, "AdGuard DNS tunnel loop ended: ${e.message}")
        }
      }
    }
  }

  private fun stopVpnTunnel() {
    tunnelJob?.cancel()
    tunnelJob = null
    runCatching { vpnInterface?.close() }
    vpnInterface = null
    TalkBackEngine.setAdGuardVpnActive(false)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
      stopForeground(STOP_FOREGROUND_REMOVE)
    } else {
      @Suppress("DEPRECATION")
      stopForeground(true)
    }
  }

  override fun onRevoke() {
    stopVpnTunnel()
    TalkBackEngine.getCoordinator(applicationContext).updateConfig {
      it.copy(adGuardDnsEnabled = false)
    }
    super.onRevoke()
  }

  override fun onDestroy() {
    stopVpnTunnel()
    scope.cancel()
    super.onDestroy()
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(NotificationManager::class.java) ?: return
      if (manager.getNotificationChannel(CHANNEL_ID) == null) {
        val channel = NotificationChannel(
          CHANNEL_ID,
          "AdGuard DNS Ad Blocker",
          NotificationManager.IMPORTANCE_LOW,
        ).apply {
          description = "Local DNS-only tunnel filtering ads through AdGuard DNS"
          setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
      }
    }
  }

  private fun buildNotification(): Notification {
    val openAppIntent = PendingIntent.getActivity(
      this,
      0,
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      },
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
    val stopIntent = PendingIntent.getService(
      this,
      1,
      Intent(this, AdGuardDnsVpnService::class.java).apply { action = ACTION_STOP },
      PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      Notification.Builder(this, CHANNEL_ID)
    } else {
      @Suppress("DEPRECATION")
      Notification.Builder(this)
    }
    return builder
      .setContentTitle(getString(R.string.app_name))
      .setContentText("AdGuard DNS (dns.adguard-dns.com) đang chặn quảng cáo")
      .setSmallIcon(R.mipmap.ic_launcher)
      .setContentIntent(openAppIntent)
      .addAction(
        Notification.Action.Builder(
          null,
          "Tắt DNS",
          stopIntent,
        ).build(),
      )
      .setOngoing(true)
      .build()
  }

  companion object {
    private const val TAG = "AdGuardDnsVpn"
    private const val CHANNEL_ID = "adguard_dns_vpn"
    private const val NOTIFICATION_ID = 4102
    private const val TUN_LOCAL_ADDRESS = "10.111.222.1"
    private const val TUN_DNS_ADDRESS = "10.111.222.2"

    const val ACTION_START = "com.example.adblock.START_ADGUARD_DNS"
    const val ACTION_STOP = "com.example.adblock.STOP_ADGUARD_DNS"
    const val EXTRA_DNS_MODE = "extra_dns_mode"

    fun start(context: Context, mode: AdGuardDnsMode) {
      val intent = Intent(context, AdGuardDnsVpnService::class.java).apply {
        action = ACTION_START
        putExtra(EXTRA_DNS_MODE, mode.name)
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        context.startForegroundService(intent)
      } else {
        context.startService(intent)
      }
    }

    fun stop(context: Context) {
      val intent = Intent(context, AdGuardDnsVpnService::class.java).apply {
        action = ACTION_STOP
      }
      runCatching { context.startService(intent) }
    }
  }
}
