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
import com.github.gbandszxc.yuuka.data.crypto.loginOrigin
import com.github.gbandszxc.yuuka.data.repository.NotificationAccess
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.YuukaApp

internal const val SOURCE_TAB = "yuuka.source"
internal const val DOWNLOADS = "downloads"
private const val RESULT = 2
private const val SOURCE_ID = 3
private const val CANCEL = "cancel"
private const val PAUSE = "pause"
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
    private class Source {
        var tab = ""
        var lastPost = -3000L
        var pending: Runnable? = null
    }
    private val sources = mutableMapOf<String, Source>()
    var browserVisible = false
    var requestPermission: (() -> Unit)? = null
    var downloadsVisible = false
    var askingPermission = false

    init {
        channel(DOWNLOADS, R.string.notify_downloads)
        channel(NotificationAccess.SCRIPTS, R.string.notify_scripts)
        channel(NotificationAccess.WEB, R.string.notify_pages)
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

    fun clearSources(access: NotificationAccess? = null) {
        for (key in sources.keys.toList()) {
            val channel = if (key.startsWith("https://")) NotificationAccess.WEB else NotificationAccess.SCRIPTS
            if (access != null && access.account == app.repository.activeAccountId.value &&
                channel in access.grants && key in access.grants) continue
            sources.remove(key)?.pending?.let(main::removeCallbacks)
            manager.cancel(key, SOURCE_ID)
        }
    }

    fun openSource(key: String?) {
        val source = sources.remove(key) ?: return
        source.pending?.let(main::removeCallbacks)
        val tab = app.tabManager.tabs.value.firstOrNull { it.id == source.tab && !it.isIncognito } ?: return
        if (key?.startsWith("https://") == true && loginOrigin(tab.url) != key) return
        app.tabManager.selectTab(source.tab)
    }

    fun page(tab: String, origin: String, title: String, body: String) {
        if (browserVisible && app.tabManager.activeTabId.value == tab) return
        if (!app.repository.notificationAccess.value.allowsPage(
                app.repository.activeAccountId.value, app.tabManager.getLiveWebView(tab)?.url, origin, true,
            )) return
        val text = listOf(title, body).filter { it.isNotBlank() }.joinToString(" · ")
        postSource(tab, NotificationAccess.WEB, origin, origin.removePrefix("https://"), text)
    }

    fun script(tab: String, id: String, message: String): Boolean {
        val access = app.repository.notificationAccess.value
        if (!access.allowsScript(app.repository.activeAccountId.value, id)) return false
        val name = scriptNames[id] ?: return false
        return postSource(tab, NotificationAccess.SCRIPTS, NotificationAccess.script(id), name, message)
    }

    var scriptNames: Map<String, String> = emptyMap()

    private fun postSource(tab: String, channel: String, key: String, title: String, message: String): Boolean {
        if (message.isBlank() || !manager.areNotificationsEnabled() ||
            manager.getNotificationChannel(channel).importance == NotificationManager.IMPORTANCE_NONE) return false
        val now = SystemClock.elapsedRealtime()
        val source = sources.getOrPut(key) { Source() }
        source.pending?.let(main::removeCallbacks)
        val wait = 3000 - (now - source.lastPost)
        if (wait > 0) {
            val update = Runnable {
                if (channel == NotificationAccess.WEB) {
                    if (loginOrigin(app.tabManager.getLiveWebView(tab)?.url) == key) page(tab, key, "", message)
                } else script(tab, key.removePrefix("script."), message)
            }
            source.pending = update
            main.postDelayed(update, wait)
            return true
        }
        source.pending = null
        source.tab = tab
        source.lastPost = now
        val open = PendingIntent.getActivity(
            app, 0, Intent(app, MainActivity::class.java).setAction(SOURCE_TAB).setIdentifier(key),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = builder(channel, R.drawable.ic_notification)
            .setSubText(app.getString(if (channel == NotificationAccess.WEB) R.string.notify_pages else R.string.notify_scripts))
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(Notification.BigTextStyle().bigText(message))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        manager.notify(key, SOURCE_ID, notification)
        return true
    }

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
                (downloadsVisible && !record.incognito)) return@post
            batch.add(record, SystemClock.elapsedRealtime())
            main.removeCallbacks(publish)
            main.postDelayed(publish, 350)
        }
    }

    fun clearDownloads() {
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
        if (askingPermission || results.isEmpty()) return@Runnable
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
        clearDownloads()
        failed.forEach { app.downloadCoordinator.retryDownload(it.id) }
    }

    fun progress(active: List<DownloadRecord>): Notification {
        val single = active.singleOrNull()?.takeIf { !it.incognito && it.accountId == app.repository.activeAccountId.value }
        val known = active.isNotEmpty() && active.all { it.totalBytes > 0 }
        val percent = if (known) {
            (100 * active.sumOf { it.downloadedBytes.toDouble() } / active.sumOf { it.totalBytes.toDouble() })
                .toInt().coerceIn(0, 100)
        } else 0
        val builder = builder(DOWNLOADS, android.R.drawable.stat_sys_download)
            .setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_DEFERRED)
            .setCategory(Notification.CATEGORY_PROGRESS)
            .setContentTitle(app.getString(R.string.notify_downloading, active.size.coerceAtLeast(1)))
            .setContentText(single?.filename)
            .setOngoing(true)
            .setProgress(100, percent, !known)
            .setContentIntent(downloadsIntent())
        if (android.os.Build.VERSION.SDK_INT >= 36 && known) {
            builder.setStyle(Notification.ProgressStyle().setProgress(percent))
        }
        active.singleOrNull()?.let {
            if (it.canPause) builder.addAction(action(PAUSE, R.string.download_pause, it.id))
            builder.addAction(action(CANCEL, android.R.string.cancel, it.id))
        }
        return builder.build()
    }
}

class DownloadAction : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as YuukaApp
        when (intent.action) {
            CANCEL -> intent.identifier?.let { app.downloadCoordinator.cancelDownload(it) }
            PAUSE -> intent.identifier?.let { app.downloadCoordinator.pauseDownload(it) }
            RETRY -> app.notifications.retry(intent.identifier)
            else -> app.notifications.clearDownloads()
        }
    }
}
