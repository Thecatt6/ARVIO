package com.arflix.tv.worker

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.arflix.tv.BuildConfig
import com.arflix.tv.core.plugin.PluginManager
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit

class LocalPluginUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun pluginManager(): PluginManager
    }
    override suspend fun doWork(): Result {
        if (!BuildConfig.FEATURE_PLUGINS_ENABLED) return Result.success()
        return try {
            EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java)
                .pluginManager().checkAutomaticLocalUpdates()
            Result.success()
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            if (runAttemptCount < 2) Result.retry() else Result.failure()
        }
    }
    companion object {
        const val WORK_NAME = "local_plugin_signed_updates"
        fun schedule(context: Context) {
            if (!BuildConfig.FEATURE_PLUGINS_ENABLED) return
            val request = PeriodicWorkRequestBuilder<LocalPluginUpdateWorker>(24, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.UNMETERED).setRequiresBatteryNotLow(true).build())
                .build()
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
