package com.arflix.tv.core.plugin

import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.fragment.app.Fragment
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
    private var settingsFailed = false
    private var originalFragments: Set<Fragment> = emptySet()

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
                    originalFragments = supportFragmentManager.fragments.toSet()
                    callback(this@CloudstreamSettingsActivity)
                    // DialogFragment.show() normally commits asynchronously; execute now
                    // so inflation/linkage failures reach the existing error handler.
                    supportFragmentManager.executePendingTransactions()
                    Log.d("Cs3Settings", "Settings callback completed for $id")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                handleSettingsFailure(message, e)
            } catch (e: LinkageError) {
                handleSettingsFailure(message, e)
            }
        }
    }

    private fun handleSettingsFailure(message: TextView, error: Throwable) {
        settingsFailed = true
        Log.w("Cs3Settings", "Settings callback failed; removing partial plugin fragments", error)
        // A failed FragmentManager transaction can leave an added fragment that
        // will try onCreateView() again during pause/stop. Remove it immediately.
        try {
            val added = supportFragmentManager.fragments.filterNot { it in originalFragments }
            if (added.isNotEmpty()) {
                val transaction = supportFragmentManager.beginTransaction()
                added.forEach { transaction.remove(it) }
                transaction.commitNowAllowingStateLoss()
            }
        } catch (e: Exception) {
            Log.w("Cs3Settings", "Failed to clean up partial settings fragment", e)
        } catch (e: LinkageError) {
            Log.w("Cs3Settings", "Failed to clean up incompatible settings fragment", e)
        }
        message.setText(R.string.cs3_settings_failed)
    }

    // Only the dedicated extension activity gets this fallback, and only after
    // a known plugin settings failure. Do not mask errors in the main activity.
    private inline fun afterSettingsFailureSafe(stage: String, action: () -> Unit) {
        try {
            action()
        } catch (e: RuntimeException) {
            if (!settingsFailed) throw e
            Log.w("Cs3Settings", "Ignored failed plugin fragment during $stage", e)
        } catch (e: LinkageError) {
            if (!settingsFailed) throw e
            Log.w("Cs3Settings", "Ignored incompatible plugin fragment during $stage", e)
        }
    }

    override fun onResume() {
        afterSettingsFailureSafe("resume") { super.onResume() }
        PluginRuntimeHooks.onActivityCreate(this)
    }

    override fun onPause() {
        afterSettingsFailureSafe("pause") { super.onPause() }
    }

    override fun onStop() {
        afterSettingsFailureSafe("stop") { super.onStop() }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        afterSettingsFailureSafe("save state") { super.onSaveInstanceState(outState) }
    }

    override fun onDestroy() {
        PluginRuntimeHooks.onActivityDestroy(this)
        afterSettingsFailureSafe("destroy") { super.onDestroy() }
    }

    companion object {
        const val EXTRA_SCRAPER_ID = "scraper_id"
    }
}
