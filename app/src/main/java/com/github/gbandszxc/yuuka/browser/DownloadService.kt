package com.github.gbandszxc.yuuka.browser

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import com.github.gbandszxc.yuuka.YuukaApp
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class DownloadService : Service() {
    private val scope = MainScope()
    private val app get() = application as YuukaApp
    private fun active() = app.downloadCoordinator.downloads.value.filter { it.isActive }

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (running) return START_NOT_STICKY
        running = true
        scope.launch {
            try {
                var tasks = active()
                startForeground(1, app.notifications.progress(tasks), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
                val manager = getSystemService(android.app.NotificationManager::class.java)
                while (tasks.isNotEmpty()) {
                    delay(1000)
                    tasks = active()
                    if (tasks.isNotEmpty()) {
                        manager?.notify(1, app.notifications.progress(tasks))
                    }
                }
            } catch (_: android.app.ForegroundServiceStartNotAllowedException) {
                // Android 15 can exhaust the dataSync time budget between start and promotion.
            } finally {
                finish()
            }
        }
        return START_NOT_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        active().forEach { app.downloadCoordinator.cancelDownload(it.id) }
        finish()
    }

    private fun finish() {
        running = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        running = false
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        var running = false
            private set
    }
}
