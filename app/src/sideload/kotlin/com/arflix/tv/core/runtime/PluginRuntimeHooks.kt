package com.arflix.tv.core.runtime

import android.app.Activity
import android.app.Application
import android.os.Build
import android.util.Log
import com.lagradost.cloudstream3.AcraApplication
import com.lagradost.cloudstream3.app

import okhttp3.Cache
import okhttp3.OkHttpClient
import java.io.File

object PluginRuntimeHooks {
    @Volatile private var application: Application? = null

    fun onApplicationCreate(application: Application) {
        // Setup the application context now; defer the HTTP client until needed.
        this.application = application
        AcraApplication.context = application
    }

    @Volatile
    private var isCloudstreamInitialized = false

    /**
     * Lazily initialize the CloudStream HTTP client with standard TLS validation. Safe to call
     * repeatedly; only the first call performs work. Must be invoked before any
     * cloudstream extension code runs (loadExtension / downloadExtension /
     * extension test runners / CloudflareKiller).
     */
    fun ensureCloudstreamInitialized() {
        if (isCloudstreamInitialized) return

        synchronized(this) {
            if (isCloudstreamInitialized) return
            val currentApp = application ?: return

            try {
                app.baseClient = OkHttpClient.Builder()
                    .cookieJar(okhttp3.CookieJar.NO_COOKIES)
                    .followRedirects(true)
                    .followSslRedirects(true)
                    .cache(Cache(
                        directory = File(currentApp.cacheDir, "http_cache"),
                        maxSize = 50L * 1024L * 1024L
                    ))
                    .build()
            } catch (e: Throwable) {
                Log.w("PluginRuntime", "Failed to initialize NiceHttp client (API ${Build.VERSION.SDK_INT}): ${e.message}")
            }

            isCloudstreamInitialized = true
        }
    }

    fun onActivityCreate(activity: Activity) {
        AcraApplication.setActivity(activity)
    }

    fun onActivityDestroy(activity: Activity) {
        if (AcraApplication.getActivity() === activity) AcraApplication.setActivity(null)
    }
}
