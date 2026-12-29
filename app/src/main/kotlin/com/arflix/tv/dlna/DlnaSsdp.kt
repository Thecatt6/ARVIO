package com.arflix.tv.dlna

import android.content.Context
import android.net.wifi.WifiManager
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.isActive
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.launch
import java.net.DatagramPacket
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.util.Collections

/**
 * Advertises the phone as a UPnP MediaServer on the LAN: sends SSDP NOTIFY on start/stop and
 * answers M-SEARCH requests from renderers and control points.
 *
 * The HTTP side ([DlnaHttpServer]) is separate, so a TV that already knows the description
 * URL still works when this socket cannot bind 1900 (another app may own it).
 */
class DlnaSsdp(
    private val context: Context,
    private val httpPort: Int,
    private val uuid: String,
    private val friendlyName: String,
    private val lanIp: () -> String?,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { run() }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    private suspend fun run() {
        val lock = try {
            (context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager)
                ?.createMulticastLock("arvio-dlna-server")?.apply {
                    setReferenceCounted(true)
                    acquire()
                }
        } catch (t: Throwable) {
            null
        }
        val group = InetAddress.getByName(SSDP_ADDR)
        var socket: MulticastSocket? = null
        try {
            socket = try {
                MulticastSocket(null as java.net.SocketAddress?).apply {
                    reuseAddress = true
                    soTimeout = 500
                    bind(InetSocketAddress(SSDP_PORT))
                }
            } catch (t: Throwable) {
                Log.w(TAG, "SSDP bind 1900 failed; server stays HTTP-only", t)
                null
            }
            val s = socket ?: return
            val ip = lanIp()
            val nic = ip?.let { networkInterfaceFor(it) }
            if (nic != null) {
                runCatching { s.joinGroup(InetSocketAddress(group, 0), nic) }
            } else {
                runCatching { s.joinGroup(group) }
            }
            val location = "http://${ip ?: "127.0.0.1"}:$httpPort/description.xml"
            // Three alive announcements, as the UPnP spec expects.
            allTargets(uuid).forEach { nt ->
                runCatching { send(s, group, buildNotify(location, nt, uuid, "ssdp:alive")) }
            }
            val buf = ByteArray(4096)
            while (currentCoroutineContext().isActive) {
                val packet = DatagramPacket(buf, buf.size)
                try {
                    s.receive(packet)
                } catch (_: java.net.SocketTimeoutException) {
                    continue
                } catch (t: Throwable) {
                    if (t is CancellationException) throw t
                    break
                }
                val text = String(packet.data, 0, packet.length)
                if (!text.startsWith("M-SEARCH")) continue
                val requested = mSearchTarget(text) ?: continue
                val targets = if (requested.equals("ssdp:all", true)) allTargets(uuid) else listOf(requested)
                for (st in targets) {
                    if (!matches(st, requested, uuid)) continue
                    runCatching { send(s, group, buildResponse(location, st, uuid)) }
                }
            }
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            Log.w(TAG, "SSDP loop failed", t)
        } finally {
            val s = socket
            if (s != null) {
                val location = "http://${lanIp() ?: "127.0.0.1"}:$httpPort/description.xml"
                allTargets(uuid).forEach { nt ->
                    runCatching { send(s, group, buildNotify(location, nt, uuid, "ssdp:byebye")) }
                }
            }
            runCatching { socket?.close() }
            runCatching { lock?.release() }
        }
    }

    private fun send(socket: MulticastSocket, group: InetAddress, message: String) {
        val bytes = message.toByteArray()
        socket.send(DatagramPacket(bytes, bytes.size, group, SSDP_PORT))
    }

    companion object {
        private const val TAG = "DlnaSsdp"
        const val SSDP_ADDR = "239.255.255.250"
        const val SSDP_PORT = 1900
        const val USN_ROOT = "upnp:rootdevice"
        const val USN_DEVICE = "urn:schemas-upnp-org:device:MediaServer:1"
        const val USN_CONTENT_DIRECTORY = "urn:schemas-upnp-org:service:ContentDirectory:1"

        fun allTargets(uuid: String): List<String> = listOf(
            "ssdp:all",
            USN_ROOT,
            USN_DEVICE,
            USN_CONTENT_DIRECTORY,
            "uuid:$uuid",
        )

        /** The ST header of an M-SEARCH request, or null when the packet is not a search. */
        internal fun mSearchTarget(request: String): String? = request.lineSequence()
            .firstOrNull { it.trimStart().startsWith("ST:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()
            ?.takeIf { it.isNotEmpty() }

        internal fun usnFor(target: String, uuid: String): String = when (target) {
            USN_ROOT -> "uuid:$uuid::$USN_ROOT"
            USN_DEVICE -> "uuid:$uuid"
            USN_CONTENT_DIRECTORY -> "uuid:$uuid::$USN_CONTENT_DIRECTORY"
            else -> if (target.startsWith("uuid:", ignoreCase = true)) target else "uuid:$uuid::$target"
        }

        internal fun matches(target: String, requested: String, uuid: String): Boolean {
            if (requested.equals("ssdp:all", true)) return true
            if (requested.equals(target, true)) return true
            if (requested.equals("uuid:$uuid", true)) {
                return target == USN_DEVICE || target == USN_ROOT || target == "uuid:$uuid"
            }
            return false
        }

        internal fun buildResponse(location: String, st: String, uuid: String): String =
            "HTTP/1.1 200 OK\r\n" +
                "CACHE-CONTROL: max-age=1800\r\n" +
                "EXT:\r\n" +
                "LOCATION: $location\r\n" +
                "SERVER: ARVIO/1.0 UPnP/1.0\r\n" +
                "ST: $st\r\n" +
                "USN: ${usnFor(st, uuid)}\r\n\r\n"

        internal fun buildNotify(location: String, nt: String, uuid: String, nts: String): String =
            "NOTIFY * HTTP/1.1\r\n" +
                "HOST: $SSDP_ADDR:$SSDP_PORT\r\n" +
                "CACHE-CONTROL: max-age=1800\r\n" +
                "LOCATION: $location\r\n" +
                "SERVER: ARVIO/1.0 UPnP/1.0\r\n" +
                "NT: $nt\r\n" +
                "NTS: $nts\r\n" +
                "USN: ${usnFor(nt, uuid)}\r\n\r\n"

        /** First non-loopback IPv4 site-local address (192.168/10/172.16-31), or null. */
        fun lanIpAddress(): String? = try {
            Collections.list(NetworkInterface.getNetworkInterfaces())
                .asSequence()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { iface -> Collections.list(iface.inetAddresses).asSequence() }
                .filter { it is Inet4Address && !it.isLoopbackAddress && it.isSiteLocalAddress }
                .map { it.hostAddress }
                .firstOrNull { !it.isNullOrBlank() }
        } catch (t: Throwable) {
            null
        }

        private fun networkInterfaceFor(ip: String): NetworkInterface? = try {
            Collections.list(NetworkInterface.getNetworkInterfaces())
                .firstOrNull { iface ->
                    Collections.list(iface.inetAddresses).any { it.hostAddress == ip }
                }
        } catch (t: Throwable) {
            null
        }
    }
}
