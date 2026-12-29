package com.arflix.tv.dlna

import android.content.Context
import android.util.Log
import fi.iki.elonen.NanoHTTPD
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.URI

/**
 * Owns the DLNA server process: HTTP server, SSDP advertisement, catalog and the resolver
 * that turns a catalog entry into a playable URL. A plain object (like the other device
 * switches) so both Settings and the player can reach it without a Hilt graph.
 */
object DlnaServerManager {
    private const val TAG = "DlnaServer"

    sealed class State {
        data object Stopped : State()
        data class Running(val port: Int, val name: String) : State()
        data class Error(val message: String) : State()
    }

    private val _state = MutableStateFlow<State>(State.Stopped)
    val state: StateFlow<State> = _state.asStateFlow()

    /** Set by the player: resolves a catalog entry's ARVIO source to a URL + headers. */
    var resolver: (suspend (DlnaCatalogItem) -> ResolvedDlnaMedia?)? = null

    private var server: DlnaHttpServer? = null
    private var ssdp: DlnaSsdp? = null
    private var appContext: Context? = null

    val isRunning: Boolean get() = server != null

    fun init(context: Context) {
        DlnaPrefs.init(context)
        appContext = context.applicationContext ?: context
    }

    fun start(advertise: Boolean = true) {
        if (server != null) return
        val preferred = DlnaPrefs.port.value
        val started = tryStart(preferred, advertise) ||
            tryStart(preferred + 1, advertise) ||
            tryStart(preferred + 2, advertise)
        if (!started) {
            Log.w(TAG, "Could not start DLNA HTTP server on $preferred")
            _state.value = State.Error("No free port")
        }
    }

    private fun tryStart(port: Int, advertise: Boolean): Boolean {
        val context = appContext ?: return false
        val uuid = DlnaPrefs.uuid()
        if (uuid.isBlank()) return false
        val name = DlnaPrefs.deviceName.value
        val http = DlnaHttpServer(
            port = port,
            catalog = DlnaCatalog,
            // Read the resolver lazily: StreamRepository publishes it when it is constructed,
            // which can be after the server was started.
            resolver = { item -> resolver?.invoke(item) },
            lanIp = { DlnaSsdp.lanIpAddress() },
            uuid = uuid,
            friendlyName = name,
        )
        return try {
            http.start(NanoHTTPD.SOCKET_READ_TIMEOUT, false)
            server = http
            if (advertise) {
                val ssdp = DlnaSsdp(
                    context = context,
                    httpPort = http.listeningPort,
                    uuid = uuid,
                    friendlyName = name,
                    lanIp = { DlnaSsdp.lanIpAddress() },
                )
                ssdp.start()
                this.ssdp = ssdp
            }
            _state.value = State.Running(http.listeningPort, name)
            true
        } catch (t: Throwable) {
            runCatching { http.stop() }
            false
        }
    }

    fun stop() {
        ssdp?.stop()
        ssdp = null
        server?.stop()
        server = null
        _state.value = State.Stopped
    }

    fun setEnabled(on: Boolean) {
        DlnaPrefs.setEnabled(on)
        if (on) start() else stop()
    }

    fun toggle() = setEnabled(!DlnaPrefs.isEnabled)

    fun setDeviceName(name: String) {
        DlnaPrefs.setDeviceName(name)
        if (server != null) {
            stop()
            start()
        }
    }

    fun setPort(port: Int) {
        DlnaPrefs.setPort(port)
        if (server != null) {
            stop()
            start()
        }
    }

    fun publishCatalog(items: List<DlnaCatalogItem>) = DlnaCatalog.publish(items)

    fun clearCatalog() = DlnaCatalog.clear()

    fun lanIpAddress(): String? = DlnaSsdp.lanIpAddress()

    /**
     * Starts (or reuses) the HTTP server and registers one already-resolved resource,
     * returning a LAN URL a TV can fetch. Used to cast streams that need request headers
     * or that live on the phone itself (TorrServer on 127.0.0.1).
     */
    fun proxyFor(url: String, headers: Map<String, String>, mimeType: String, title: String): String? {
        val running = server ?: run {
            start(advertise = false)
            server
        } ?: return null
        val ip = DlnaSsdp.lanIpAddress() ?: return null
        val id = "proxy-" + java.util.UUID.randomUUID().toString().substring(0, 8)
        val name = title
            .replace(Regex("[^A-Za-z0-9._-]+"), ".")
            .replace(Regex("\\.{2,}"), ".")
            .trim('.')
            .take(80)
            .ifBlank { "media" }
        DlnaCatalog.addItem(
            DlnaCatalogItem(
                id = id,
                parentId = DlnaCatalog.ROOT_ID,
                title = title,
                mimeType = mimeType,
                streamUrl = url,
                headers = headers,
            )
        )
        return "http://$ip:${running.listeningPort}/media/$id/$name"
    }

    /** Removes a proxy entry created by [proxyFor]. */
    fun releaseProxy(url: String) {
        val id = url.substringAfter("/media/", "").substringBefore('/')
        if (id.isBlank()) return
        DlnaCatalog.removeItem(id)
    }

    /**
     * Rewrites a loopback URL (TorrServer, local proxy) so a TV on the LAN can reach the
     * phone. Other URLs are returned unchanged.
     */
    fun rewriteLocalHost(url: String): String {
        val ip = DlnaSsdp.lanIpAddress() ?: return url
        return try {
            val uri = URI(url)
            val host = uri.host ?: return url
            val isLoopback = host == "127.0.0.1" || host.equals("localhost", true) || host == "[::1]"
            if (!isLoopback) return url
            val port = if (uri.port > 0) ":${uri.port}" else ""
            val scheme = uri.scheme ?: "http"
            val path = uri.rawPath ?: ""
            val query = uri.rawQuery?.let { "?$it" } ?: ""
            "$scheme://$ip$port$path$query"
        } catch (t: Throwable) {
            url
        }
    }
}
