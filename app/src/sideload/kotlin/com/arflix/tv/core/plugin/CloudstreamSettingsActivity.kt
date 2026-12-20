package com.arflix.tv.core.plugin

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.util.Log
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.arflix.tv.R
import com.arflix.tv.core.runtime.PluginRuntimeHooks
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Hosts optional settings callbacks without changing the primary Compose activity. */
@AndroidEntryPoint
class CloudstreamSettingsActivity : AppCompatActivity() {
    @Inject lateinit var pluginManager: PluginManager

    override fun onCreate(savedInstanceState: Bundle?) {
        // Third-party fragments may have constructor arguments and a foreign classloader.
        // Recreate settings from their callback instead of restoring those fragment instances.
        super.onCreate(null)
        PluginRuntimeHooks.onActivityCreate(this)
        val message = TextView(this).apply { setText(R.string.cs3_settings_loading) }
        val close = Button(this).apply {
            setText(R.string.back)
            setOnClickListener { finish() }
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val padding = (24 * resources.displayMetrics.density).toInt()
            setPadding(padding, padding, padding, padding)
            addView(message)
            addView(close)
        })
        val id = intent.getStringExtra(EXTRA_SCRAPER_ID) ?: run { finish(); return }
        lifecycleScope.launch {
            try {
                val callback = pluginManager.extensionSettings(id)
                if (isFinishing || isDestroyed) return@launch
                if (callback == null) {
                    Log.i("Cs3Settings", "No settings callback available for $id")
                    message.setText(R.string.cs3_settings_unavailable)
                } else {
                    message.setText(R.string.settings)
                    callback(this@CloudstreamSettingsActivity)
                    // DialogFragment.show() normally commits asynchronously; execute now
                    // so inflation/linkage failures reach the existing error handler.
                    supportFragmentManager.executePendingTransactions()
                    Log.d("Cs3Settings", "Settings callback completed for $id")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w("Cs3Settings", "Settings callback failed", e)
                message.setText(R.string.cs3_settings_failed)
            } catch (e: LinkageError) {
                Log.w("Cs3Settings", "Settings compatibility error", e)
                message.setText(R.string.cs3_settings_failed)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        PluginRuntimeHooks.onActivityCreate(this)
    }

    override fun onDestroy() {
        PluginRuntimeHooks.onActivityDestroy(this)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_SCRAPER_ID = "scraper_id"
    }
}
