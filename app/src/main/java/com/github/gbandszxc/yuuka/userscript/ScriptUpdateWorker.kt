package com.github.gbandszxc.yuuka.userscript

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.Operation
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.github.gbandszxc.yuuka.YuukaApp
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class ScriptUpdateWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val app = applicationContext as YuukaApp
        if (app.repository.getCurrentSettings().scriptCheckInterval.hours > 0) check(app)
        return Result.success()
    }

    companion object {
        private const val NAME = "script-update-check"
        private val lock = Mutex()

        fun schedule(context: Context, hours: Long): Operation {
            val work = WorkManager.getInstance(context)
            if (hours == 0L) {
                return work.cancelUniqueWork(NAME)
            }
            val request = PeriodicWorkRequestBuilder<ScriptUpdateWorker>(hours, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            return work.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        suspend fun check(app: YuukaApp, onlyId: String? = null): Int = withContext(Dispatchers.IO) {
            lock.withLock {
                val repo = app.repository
                val account = repo.activeAccountId.value
                val scripts = app.userscriptStore.getAllScripts().filter { it.metadata.checkUrl != null }
                val versions = repo.observeScriptUpdates().first().toMutableMap()
                versions.keys.retainAll(scripts.map { it.id }.toSet())
                var failures = 0
                for (script in scripts) {
                    if (account != repo.activeAccountId.value) return@withLock failures
                    if (onlyId != null && onlyId != script.id) continue
                    try {
                        val version = app.userscriptInstaller.checkUpdate(script)
                        if (version == null) versions.remove(script.id) else versions[script.id] = version
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        failures++
                    }
                }
                repo.saveScriptUpdates(account, versions)
                failures
            }
        }
    }
}
