package com.github.gbandszxc.yuuka.browser

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.github.gbandszxc.yuuka.MainActivity
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.YuukaApp

internal const val DOWNLOADS = "downloads"
private const val RESULT = 2
private const val CANCEL = "cancel"
private const val RETRY = "retry"

internal class DownloadBatch {
    data class Item(val id: String, val filename: String?, val failed: Boolean, val retryable: Boolean)

    val results = linkedMapOf<String, Item>()
    var lastResult = 0L
        private set

    fun add(record: DownloadRecord, now: Long) {
        if (now - lastResult > 60_000) results.clear()
        lastResult = now
        val failed = record.status == DownloadStatus.Failed
        results[record.id] = Item(
            record.id, record.filename.takeUnless { record.incognito }, failed,
            failed && !record.incognito && (record.url.startsWith("https://") || record.url.startsWith("http://")),
        )
    }
}

class YuukaNotifications(private val app: YuukaApp) {
    private val manager = app.getSystemService(NotificationManager::class.java)
    private val main = Handler(Looper.getMainLooper())
    private val batch = DownloadBatch()
    private val results get() = batch.results
    var requestForDownload: (() -> Unit)? = null
    var downloadsVisible = false
    var askingPermission = false

    init {
        channel(DOWNLOADS, R.string.common_downloads)
    }

    private fun channel(id: String, name: Int) {
        manager.createNotificationChannel(NotificationChannel(id, app.getString(name), NotificationManager.IMPORTANCE_LOW).apply {
            setSound(null, null)
            enableVibration(false)
            setShowBadge(false)
        })
    }

    private fun builder(channel: String, icon: Int) = Notification.Builder(app, channel)
        .setSmallIcon(icon)
        .setOnlyAlertOnce(true)
        .setVisibility(Notification.VISIBILITY_SECRET)
        .setShowWhen(false)

    private fun downloadsIntent(file: String? = null) = PendingIntent.getActivity(
        app, if (file == null) 0 else 1,
        Intent(app, MainActivity::class.java).setAction(DOWNLOADS).setIdentifier(file),
        PendingIntent.FLAG_IMMUTABLE,
    )

    private fun action(name: String, label: Int, id: String) = Notification.Action.Builder(
        null as android.graphics.drawable.Icon?, app.getString(label),
        PendingIntent.getBroadcast(
            app, 0, Intent(app, DownloadAction::class.java).setAction(name).setIdentifier(id),
            PendingIntent.FLAG_IMMUTABLE,
        ),
    ).build()

    fun transfer(record: DownloadRecord) {
        main.post {
            if (record.status == DownloadStatus.Pending) {
                if (!DownloadService.running) {
                    try {
                        app.startForegroundService(Intent(app, DownloadService::class.java))
                    } catch (_: android.app.ForegroundServiceStartNotAllowedException) {
                        // Android can reject a download started by a background tab.
                    }
                }
                return@post
            }
            if (record.status == DownloadStatus.Cancelled || record.accountId != app.repository.activeAccountId.value ||
                downloadsVisible) return@post
            batch.add(record, SystemClock.elapsedRealtime())
            main.removeCallbacks(publish)
            main.postDelayed(publish, 350)
        }
    }

    fun clearAccount() {
        main.removeCallbacks(publish)
        results.clear()
        manager.cancel(RESULT)
    }

    fun permissionResult() {
        askingPermission = false
        main.removeCallbacks(publish)
        publish.run()
    }

    private val publish = Runnable {
        if (askingPermission || results.isEmpty() || downloadsVisible) return@Runnable
        val failed = results.values.filter { it.failed }
        val completed = results.size - failed.size
        val title = when {
            failed.isEmpty() -> app.getString(R.string.notify_completed, completed)
            completed == 0 -> app.getString(R.string.notify_failed, failed.size)
            else -> app.getString(R.string.notify_mixed, completed, failed.size)
        }
        if (!manager.areNotificationsEnabled() || manager.getNotificationChannel(DOWNLOADS).importance == NotificationManager.IMPORTANCE_NONE) {
            app.showToast(title)
            results.clear()
            return@Runnable
        }
        val single = results.values.singleOrNull()
        val notification = builder(DOWNLOADS, android.R.drawable.stat_sys_download_done)
            .setAutoCancel(true)
            .setContentTitle(title)
            .setContentText(single?.filename)
            .setContentIntent(downloadsIntent(single?.takeIf { completed == 1 }?.id))
            .setDeleteIntent(PendingIntent.getBroadcast(app, 0, Intent(app, DownloadAction::class.java), PendingIntent.FLAG_IMMUTABLE))
        if (failed.any { it.retryable }) {
            notification.addAction(action(RETRY, R.string.notify_retry, batch.lastResult.toString()))
        }
        manager.notify(RESULT, notification.build())
    }

    fun retry(key: String?) {
        if (key != batch.lastResult.toString()) return
        val failed = results.values.filter { it.retryable }
        clearAccount()
        failed.forEach { app.downloadCoordinator.retryDownload(it.id) }
    }

    fun progress(active: List<DownloadRecord>): Notification {
        val single = active.singleOrNull()?.takeIf { !it.incognito && it.accountId == app.repository.activeAccountId.value }
        val known = active.isNotEmpty() && active.all { it.totalBytes > 0 }
        val percent = if (known) (100.0 * active.sumOf { it.downloadedBytes } / active.sumOf { it.totalBytes }).toInt() else 0
        val builder = builder(DOWNLOADS, android.R.drawable.stat_sys_download)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_DEFERRED)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentTitle(app.getString(R.string.notify_downloading, active.size.coerceAtLeast(1)))
            .setContentText(single?.filename)
            .setOngoing(true)
            .setProgress(100, percent, !known)
            .setContentIntent(downloadsIntent())
        active.singleOrNull()?.let { builder.addAction(action(CANCEL, android.R.string.cancel, it.id)) }
        return builder.build()
    }
}

class DownloadAction : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as YuukaApp
        when (intent.action) {
            CANCEL -> intent.identifier?.let { app.downloadCoordinator.cancelDownload(it) }
            RETRY -> app.notifications.retry(intent.identifier)
            else -> app.notifications.clearAccount()
        }
    }
}
