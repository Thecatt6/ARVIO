package com.arflix.tv.dlna

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Device-level DLNA media server settings, like [com.arflix.tv.p2p.P2pSettings]: plain
 * SharedPreferences, never cloud-synced, OFF by default. Off: nothing advertises the phone
 * and no HTTP server is started.
 */
object DlnaPrefs {
    private const val PREFS = "arvio_dlna_device"
    private const val KEY_ENABLED = "dlna_server_enabled"
    private const val KEY_NAME = "dlna_server_name"
    private const val KEY_PORT = "dlna_server_port"
    private const val KEY_UUID = "dlna_server_uuid"

    /** 8090 is TorrServer, 8095 AI keys, 8105 phone input: keep clear of those. */
    const val DEFAULT_PORT = 8096
    const val DEFAULT_NAME = "ARVIO"

    @Volatile
    private var prefs: SharedPreferences? = null

    private val _enabled = MutableStateFlow(false)
    val enabled: StateFlow<Boolean> = _enabled.asStateFlow()

    private val _deviceName = MutableStateFlow(DEFAULT_NAME)
    val deviceName: StateFlow<String> = _deviceName.asStateFlow()

    private val _port = MutableStateFlow(DEFAULT_PORT)
    val port: StateFlow<Int> = _port.asStateFlow()

    fun init(context: Context) {
        if (prefs != null) return
        synchronized(this) {
            if (prefs != null) return
            val p = (context.applicationContext ?: context)
                .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            _enabled.value = p.getBoolean(KEY_ENABLED, false)
            _deviceName.value = p.getString(KEY_NAME, null)?.trim().takeUnless { it.isNullOrEmpty() } ?: DEFAULT_NAME
            _port.value = p.getInt(KEY_PORT, DEFAULT_PORT).takeIf { it in 1024..65535 } ?: DEFAULT_PORT
            prefs = p
        }
    }

    val isEnabled: Boolean get() = _enabled.value

    fun setEnabled(on: Boolean) {
        prefs?.edit()?.putBoolean(KEY_ENABLED, on)?.apply()
        _enabled.value = on
    }

    fun toggle() = setEnabled(!isEnabled)

    fun setDeviceName(name: String) {
        val clean = name.trim().takeIf { it.isNotEmpty() } ?: DEFAULT_NAME
        prefs?.edit()?.putString(KEY_NAME, clean)?.apply()
        _deviceName.value = clean
    }

    fun setPort(port: Int) {
        val clean = port.takeIf { it in 1024..65535 } ?: DEFAULT_PORT
        prefs?.edit()?.putInt(KEY_PORT, clean)?.apply()
        _port.value = clean
    }

    /** Stable UUID for SSDP/USN, created on first use. Empty only before [init]. */
    fun uuid(): String {
        val p = prefs ?: return ""
        val existing = p.getString(KEY_UUID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = java.util.UUID.randomUUID().toString()
        p.edit().putString(KEY_UUID, created).apply()
        return created
    }
}
