package com.github.gbandszxc.yuuka.browser

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.Context
import android.os.Bundle
import android.provider.MediaStore
import android.content.Intent
import android.net.Uri
import android.webkit.URLUtil
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.data.net.SharedHttp
import com.github.gbandszxc.yuuka.data.repository.DownloadSettings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class DownloadCoordinator(
    private val context: Context,
    private val account: () -> String,
    private val onTransfer: (DownloadRecord) -> Unit,
    private val settingsFor: suspend (String) -> DownloadSettings,
    okHttpClient: OkHttpClient = defaultOkHttpClient(),
    private val mediaStoreSaver: MediaStoreSaver = MediaStoreSaver(context),
    private val persistenceSink: DownloadPersistenceSink? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val _downloads = MutableStateFlow<List<DownloadRecord>>(emptyList())
    val downloads: StateFlow<List<DownloadRecord>> = _downloads.asStateFlow()

    private val http = HttpDownload(okHttpClient)
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val observers = ConcurrentHashMap<String, DownloadObserver>()

    private class DownloadObserver(val progress: ((Long, Long) -> Unit)?) {
        val result = CompletableDeferred<Result<DownloadRecord>>()
    }

    private class PauseRequested : CancellationException("Download paused")

    private fun register(id: String, job: Job): Boolean {
        if (activeJobs.putIfAbsent(id, job) != null) {
            job.cancel()
            return false
        }
        job.invokeOnCompletion { activeJobs.remove(id, job) }
        job.start()
        return true
    }

    init {
        if (persistenceSink != null) {
            scope.launch { reloadFromPersistence() }
        }
    }

    suspend fun reloadFromPersistence() {
        val owner = account()
        val loaded = persistenceSink?.loadDownloads(owner).orEmpty()
        val live = _downloads.value.filter { it.isActive || it.accountId == owner || it.incognito }
        val ids = live.mapTo(hashSetOf()) { it.id }
        val interrupted = mutableListOf<DownloadRecord>()
        val persisted = loaded.filterNot { it.id in ids }.map { record ->
            if (!record.isActive) record else record.copy(
                status = DownloadStatus.Paused,
                downloadedBytes = record.ranges?.downloaded ?: 0L,
                errorMessage = null,
                updatedAtMs = System.currentTimeMillis(),
            ).also { interrupted.add(it) }
        }
        if (interrupted.isNotEmpty()) {
            interrupted.forEach { persistenceSink?.upsertDownload(it) }
        }
        if (owner == account()) _downloads.update { current ->
            val retained = current.filter { it.isActive || it.accountId == owner || it.incognito }
            (retained + persisted).distinctBy { it.id }.sortedByDescending { it.createdAtMs }
        }
    }

    fun enqueueDownload(
        incognito: Boolean,
        url: String,
        suggestedFilename: String? = null,
        headers: Map<String, String> = emptyMap(),
        cookies: String = "",
        userAgent: String = "",
        onProgress: ((Long, Long) -> Unit)? = null,
        referer: String = "",
        mimeTypeHint: String = "",
    ): String {
        val id = UUID.randomUUID().toString()
        val owner = account()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            executeDownload(
                incognito = incognito,
                owner = owner,
                id = id,
                url = url,
                suggestedFilename = suggestedFilename,
                headers = headers,
                cookies = cookies,
                userAgent = userAgent,
                onProgress = onProgress,
                referer = referer,
                mimeTypeHint = mimeTypeHint,
            )
        }
        register(id, job)
        return id
    }

    suspend fun downloadFromUrl(
        incognito: Boolean,
        url: String,
        suggestedFilename: String? = null,
        headers: Map<String, String> = emptyMap(),
        cookies: String = "",
        userAgent: String = "",
        onProgress: ((Long, Long) -> Unit)? = null,
        referer: String = "",
        mimeTypeHint: String = "",
    ): Result<DownloadRecord> = coroutineScope {
        val id = UUID.randomUUID().toString()
        val observer = DownloadObserver(onProgress)
        observers[id] = observer
        val job = launch(start = CoroutineStart.LAZY) {
            executeDownload(
                incognito = incognito,
                owner = account(),
                id = id,
                url = url,
                suggestedFilename = suggestedFilename,
                headers = headers,
                cookies = cookies,
                userAgent = userAgent,
                onProgress = onProgress,
                referer = referer,
                mimeTypeHint = mimeTypeHint,
            )
        }
        register(id, job)
        try {
            observer.result.await()
        } catch (cancelled: CancellationException) {
            cancelDownload(id)
            throw cancelled
        } finally {
            observers.remove(id)
        }
    }

    suspend fun saveBlob(
        incognito: Boolean,
        base64Data: String,
        mimeType: String,
        filename: String,
    ): Result<DownloadRecord> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val owner = account()
        val savedResult = mediaStoreSaver.saveBase64(base64Data, filename, mimeType, settingsFor(owner).directoryUri)
        savedResult.map { saved ->
            val record = DownloadRecord(
                id = id,
                incognito = incognito,
                accountId = owner,
                url = "blob://$filename",
                filename = saved.displayName,
                mimeType = saved.mimeType,
                totalBytes = saved.sizeBytes,
                downloadedBytes = saved.sizeBytes,
                status = DownloadStatus.Completed,
                contentUri = saved.uri.toString(),
                createdAtMs = now,
                updatedAtMs = System.currentTimeMillis(),
            )
            upsertRecord(record)
            record
        }.onFailure { err ->
            val failed = DownloadRecord(
                id = id,
                incognito = incognito,
                accountId = owner,
                url = "blob://$filename",
                filename = MediaStoreSaver.sanitizeFilename(filename),
                mimeType = mimeType.ifBlank { "application/octet-stream" },
                totalBytes = 0L,
                downloadedBytes = 0L,
                status = DownloadStatus.Failed,
                errorMessage = downloadError(err, R.string.download_error_save_blob),
                createdAtMs = now,
                updatedAtMs = System.currentTimeMillis(),
            )
            upsertRecord(failed)
        }
    }

    fun pauseDownload(id: String): Job? {
        if (_downloads.value.none { it.id == id && it.canPause }) return null
        return activeJobs[id]?.also { it.cancel(PauseRequested()) }
    }

    fun cancelDownload(id: String): Job? {
        activeJobs[id]?.let { it.cancel(); return it }
        val paused = _downloads.value.firstOrNull { it.id == id && it.status == DownloadStatus.Paused } ?: return null
        val job = scope.launch(start = CoroutineStart.LAZY) {
            discardPartial(paused)
            upsertRecord(paused.copy(
                status = DownloadStatus.Cancelled, contentUri = null, ranges = null,
                downloadedBytes = 0, errorMessage = null, updatedAtMs = System.currentTimeMillis(),
            ))
        }
        return job.takeIf { register(id, it) }
    }

    private fun discardPartial(record: DownloadRecord) {
        if (record.isUnfinished) record.contentUri?.let { runCatching { mediaStoreSaver.delete(Uri.parse(it)) } }
    }

    internal fun forgetFinishedRecords(ids: Set<String>) {
        _downloads.update { records -> records.filterNot { !it.isUnfinished && it.id in ids } }
    }

    fun deleteDownload(id: String, deleteMediaStoreFile: Boolean = false) {
        val existing = _downloads.value.firstOrNull { it.id == id } ?: return
        val job = cancelDownload(id)
        scope.launch {
            job?.join()
            val targetUri = _downloads.value.firstOrNull { it.id == id }?.contentUri
            _downloads.update { list -> list.filterNot { it.id == id } }
            if (deleteMediaStoreFile && !targetUri.isNullOrBlank()) {
                runCatching {
                    mediaStoreSaver.delete(Uri.parse(targetUri))
                }
            }
            if (!existing.incognito) persistenceSink?.deleteDownload(id, existing.accountId)
        }
    }

    fun retryDownload(id: String): Boolean {
        val record = _downloads.value.firstOrNull { it.id == id } ?: return false
        if (record.isActive || record.status == DownloadStatus.Completed || record.url.isBlank() || record.url.startsWith("blob://")) return false
        val headers = parseHeadersJson(record.headersJson)
        val job = scope.launch(start = CoroutineStart.LAZY) {
            executeDownload(
                id = id,
                incognito = record.incognito,
                owner = record.accountId,
                url = record.url,
                suggestedFilename = record.filename,
                headers = headers,
                cookies = record.cookies,
                userAgent = record.userAgent,
                onProgress = observers[id]?.progress,
                referer = record.referer,
                mimeTypeHint = record.mimeType,
                previous = record,
            )
        }
        return register(id, job)
    }

    suspend fun removedDownloadIds(records: List<DownloadRecord>): Set<String> = withContext(Dispatchers.IO) {
        val (media, documents) = records.filter { it.status == DownloadStatus.Completed }
            .partition { Uri.parse(it.contentUri.orEmpty()).authority == MediaStore.AUTHORITY }
        val missing = mutableSetOf<String>()
        for (record in documents) {
            currentCoroutineContext().ensureActive()
            val uri = record.contentUri?.let(Uri::parse)
            val removed = uri == null || runCatching {
                context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.DISPLAY_NAME), null, null, null)
                    ?.use { !it.moveToFirst() }
            }.getOrNull() == true
            if (removed) missing.add(record.id)
        }
        if (media.isEmpty()) return@withContext missing
        val available = mutableSetOf<Long>()
        try {
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID),
                Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE) },
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) available.add(cursor.getLong(0))
            } ?: return@withContext missing
        } catch (_: SecurityException) {
            return@withContext missing
        }
        media.filter { record ->
            record.contentUri?.substringAfterLast('/')?.toLongOrNull() !in available
        }.mapTo(missing) { it.id }
    }

    fun openDownloadedFile(context: Context, record: DownloadRecord): Boolean {
        val source = Uri.parse(record.contentUri ?: return false)
        val mime = record.mimeType.ifBlank { "*/*" }
        val uri = if (mime.startsWith("image/") && source.authority == MediaStore.AUTHORITY) {
            val id = source.lastPathSegment?.toLongOrNull() ?: return false
            val volume = source.pathSegments.firstOrNull() ?: return false
            ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(volume), id)
        } else source
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        return try {
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            try {
                val fallback = Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(uri, "*/*")
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(fallback)
                true
            } catch (_: Exception) {
                false
            }
        } catch (_: Exception) {
            false
        }
    }

    private suspend fun executeDownload(
        incognito: Boolean,
        owner: String,
        id: String,
        url: String,
        suggestedFilename: String?,
        headers: Map<String, String>,
        cookies: String,
        userAgent: String,
        onProgress: ((Long, Long) -> Unit)?,
        referer: String,
        mimeTypeHint: String,
        previous: DownloadRecord? = null,
    ): Result<DownloadRecord> = withContext(Dispatchers.IO) {
        val createdAt = previous?.createdAtMs ?: System.currentTimeMillis()
        if (url.startsWith("data:", ignoreCase = true)) {
            return@withContext handleDataUriDownload(
                incognito = incognito,
                owner = owner,
                id = id,
                dataUri = url,
                suggestedFilename = suggestedFilename,
                mimeTypeHint = mimeTypeHint,
                createdAt = createdAt,
            )
        }

        val initialName = suggestedFilename?.takeIf { it.isNotBlank() }
            ?: inferFilenameFromUrl(url, null, mimeTypeHint)
        val initialMime = mimeTypeHint.ifBlank { "application/octet-stream" }
        var record = DownloadRecord(
            incognito = incognito,
            accountId = owner,
            id = id,
            url = url,
            filename = MediaStoreSaver.sanitizeFilename(initialName),
            mimeType = initialMime,
            totalBytes = previous?.ranges?.size ?: -1L,
            downloadedBytes = previous?.ranges?.downloaded ?: 0L,
            contentUri = previous?.contentUri,
            ranges = previous?.ranges,
            status = DownloadStatus.Pending,
            createdAtMs = createdAt,
            updatedAtMs = System.currentTimeMillis(),
            userAgent = userAgent,
            cookies = cookies,
            referer = referer,
            headersJson = encodeHeadersJson(headers),
        )
        try {
            upsertRecord(record)
            val requestBuilder = Request.Builder().url(url)
            val lowerHeaderKeys = headers.keys.map { it.lowercase() }.toSet()
            for ((key, value) in headers) {
                if (key.isNotBlank()) requestBuilder.header(key, value)
            }
            if (userAgent.isNotBlank() && "user-agent" !in lowerHeaderKeys) {
                requestBuilder.header("User-Agent", userAgent)
            }
            if (cookies.isNotBlank() && "cookie" !in lowerHeaderKeys) {
                requestBuilder.header("Cookie", cookies)
            }
            if (referer.isNotBlank() && "referer" !in lowerHeaderKeys) {
                requestBuilder.header("Referer", referer)
            }

            val settings = settingsFor(owner)
            val request = requestBuilder.build()
            var lastCheckpoint = 0L
            suspend fun checkpoint(ranges: DownloadRanges) {
                record = record.copy(ranges = ranges, downloadedBytes = ranges.downloaded)
                val now = android.os.SystemClock.elapsedRealtime()
                if (!incognito && (lastCheckpoint == 0L || now - lastCheckpoint >= 1500L)) {
                    persistenceSink?.upsertDownload(record)
                    lastCheckpoint = now
                }
            }
            var lastEmitAt = 0L
            fun progress(written: Long) {
                val now = System.currentTimeMillis()
                if (now - lastEmitAt < PROGRESS_THROTTLE_MS) return
                lastEmitAt = now
                record = record.copy(downloadedBytes = written, updatedAtMs = now)
                upsertRecordInMemory(record)
                onProgress?.invoke(written, record.totalBytes)
            }

            suspend fun resume(): SavedMediaFile? {
                val uri = record.contentUri ?: return null
                val ranges = record.ranges
                if (ranges != null) {
                    record = record.copy(status = DownloadStatus.Running)
                    upsertRecord(record)
                    try {
                        return mediaStoreSaver.resume(Uri.parse(uri), record.filename, record.mimeType) { output ->
                            http.resume(request, settings, ranges, output, ::checkpoint, ::progress)
                        }
                    } catch (_: RangeRejected) {
                        currentCoroutineContext().ensureActive()
                    }
                }
                discardPartial(record)
                record = record.copy(ranges = null, contentUri = null, downloadedBytes = 0L, totalBytes = -1L)
                lastCheckpoint = 0L
                upsertRecord(record)
                return null
            }

            val saved = resume() ?: http.execute(request, settings, ::progress, ::checkpoint) { response, write ->
                val finalUrl = response.request.url.toString()
                val contentDisposition = response.header("Content-Disposition")
                val headerMime = response.header("Content-Type")?.substringBefore(';')?.trim()
                val effectiveMime = when {
                    !headerMime.isNullOrBlank() && headerMime != "application/octet-stream" -> headerMime
                    mimeTypeHint.isNotBlank() -> mimeTypeHint
                    else -> headerMime ?: "application/octet-stream"
                }
                val resolvedFilename = resolveDownloadFilename(
                    suggestedFilename = suggestedFilename,
                    contentDisposition = contentDisposition,
                    url = finalUrl,
                    mimeType = effectiveMime,
                )
                val contentLength = response.body!!.contentLength()
                record = record.copy(
                    filename = resolvedFilename,
                    mimeType = effectiveMime,
                    totalBytes = contentLength,
                    downloadedBytes = 0L,
                    status = DownloadStatus.Running,
                    updatedAtMs = System.currentTimeMillis(),
                )
                upsertRecord(record)

                mediaStoreSaver.save(
                    resolvedFilename, effectiveMime, settings.directoryUri,
                    onCreated = {
                        record = record.copy(contentUri = it.toString())
                        if (!incognito) persistenceSink?.upsertDownload(record)
                    },
                    keepPartial = { record.ranges != null },
                    write = write,
                ).onFailure {
                    if (it is RangeRejected) {
                        record = record.copy(ranges = null, contentUri = null, downloadedBytes = 0L)
                        upsertRecord(record)
                    }
                }.getOrThrow()
            }
            val completed = record.copy(
                filename = saved.displayName,
                mimeType = saved.mimeType,
                totalBytes = saved.sizeBytes,
                downloadedBytes = saved.sizeBytes,
                status = DownloadStatus.Completed,
                contentUri = saved.uri.toString(),
                ranges = null,
                errorMessage = null,
                updatedAtMs = System.currentTimeMillis(),
            )
            withContext(NonCancellable) { upsertRecord(completed) }
            record = completed
            onProgress?.invoke(saved.sizeBytes, completed.totalBytes)
            Result.success(completed)
        } catch (error: Throwable) {
            if (record.status == DownloadStatus.Completed) return@withContext Result.success(record)
            val interruption = try {
                currentCoroutineContext().ensureActive()
                error as? CancellationException
            } catch (cancelled: CancellationException) {
                cancelled
            }
            val status = when {
                interruption is PauseRequested -> DownloadStatus.Paused
                interruption != null -> DownloadStatus.Cancelled
                record.ranges != null -> DownloadStatus.Paused
                else -> DownloadStatus.Failed
            }
            val retained = record.ranges.takeIf { status == DownloadStatus.Paused }
            if (retained == null) discardPartial(record)
            val failed = record.copy(
                status = status,
                ranges = retained,
                downloadedBytes = retained?.downloaded ?: 0L,
                contentUri = record.contentUri.takeIf { retained != null },
                errorMessage = if (interruption != null) null else downloadError(error, R.string.download_error_failed),
                updatedAtMs = System.currentTimeMillis(),
            )
            withContext(NonCancellable) { upsertRecord(failed) }
            currentCoroutineContext().ensureActive()
            Result.failure(error)
        }
    }

    private fun downloadError(error: Throwable, fallback: Int): String =
        context.getString(if (error is DownloadDirectoryUnavailable) R.string.download_directory_unavailable else fallback)

    private suspend fun handleDataUriDownload(
        incognito: Boolean,
        owner: String,
        id: String,
        dataUri: String,
        suggestedFilename: String?,
        mimeTypeHint: String,
        createdAt: Long,
    ): Result<DownloadRecord> {
        val decoded = MediaStoreSaver.decodeBase64OrDataUri(dataUri, mimeTypeHint.ifBlank { null })
        val name = suggestedFilename?.takeIf { it.isNotBlank() } ?: "download_$createdAt"
        val result = if (decoded == null) {
            Result.failure(IllegalArgumentException(context.getString(R.string.download_error_invalid_data_uri)))
        } else {
            mediaStoreSaver.saveBytes(decoded.bytes, name, decoded.mimeType, settingsFor(owner).directoryUri)
        }
        return result.onFailure { error ->
            val failed = DownloadRecord(
                id = id,
                accountId = owner,
                incognito = incognito,
                url = dataUri.take(128),
                filename = suggestedFilename?.takeIf { it.isNotBlank() } ?: "download",
                mimeType = mimeTypeHint.ifBlank { "application/octet-stream" },
                totalBytes = 0L,
                downloadedBytes = 0L,
                status = DownloadStatus.Failed,
                errorMessage = downloadError(
                    error, if (decoded == null) R.string.download_error_invalid_data_uri else R.string.download_error_save_blob,
                ),
                createdAtMs = createdAt,
                updatedAtMs = System.currentTimeMillis(),
            )
            upsertRecord(failed)
        }.map { saved ->
            val completed = DownloadRecord(
                id = id,
                accountId = owner,
                incognito = incognito,
                url = dataUri.take(256),
                filename = saved.displayName,
                mimeType = saved.mimeType,
                totalBytes = saved.sizeBytes,
                downloadedBytes = saved.sizeBytes,
                status = DownloadStatus.Completed,
                contentUri = saved.uri.toString(),
                createdAtMs = createdAt,
                updatedAtMs = System.currentTimeMillis(),
            )
            upsertRecord(completed)
            completed
        }
    }

    private suspend fun upsertRecord(record: DownloadRecord) {
        if (!record.incognito) persistenceSink?.upsertDownload(record)
        if ((!record.isUnfinished && record.incognito) || (!record.isActive && !record.incognito && record.accountId != account())) {
            _downloads.update { list -> list.filterNot { it.id == record.id } }
        } else {
            upsertRecordInMemory(record)
        }
        if (record.status != DownloadStatus.Running && record.status != DownloadStatus.Paused) onTransfer(record)
        if (!record.isUnfinished) {
            observers[record.id]?.result?.complete(
                when (record.status) {
                    DownloadStatus.Completed -> Result.success(record)
                    DownloadStatus.Cancelled -> Result.failure(CancellationException("Download cancelled"))
                    else -> Result.failure(java.io.IOException(record.errorMessage))
                },
            )
        }
    }

    private fun upsertRecordInMemory(record: DownloadRecord) {
        _downloads.update { current ->
            val idx = current.indexOfFirst { it.id == record.id }
            if (idx >= 0) {
                current.toMutableList().apply { this[idx] = record }
            } else {
                listOf(record) + current
            }
        }
    }

    companion object {
        private const val PROGRESS_THROTTLE_MS = 120L

        fun defaultOkHttpClient(): OkHttpClient = SharedHttp.client.newBuilder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .writeTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        internal fun resolveDownloadFilename(
            suggestedFilename: String?,
            contentDisposition: String?,
            url: String,
            mimeType: String?,
        ): String {
            val explicit = suggestedFilename?.trim()?.takeIf {
                it.isNotEmpty() && !it.equals("download", ignoreCase = true) && !it.equals("download.bin", ignoreCase = true)
            }
            if (explicit != null) return explicit
            val fromCd = parseContentDispositionFilename(contentDisposition)
            if (!fromCd.isNullOrBlank()) return fromCd
            return inferFilenameFromUrl(url, contentDisposition, mimeType)
        }

        internal fun parseContentDispositionFilename(header: String?): String? {
            if (header.isNullOrBlank()) return null
            CD_EXT_REGEX.find(header)?.groupValues?.getOrNull(1)?.let { encoded ->
                val decoded = runCatching {
                    URLDecoder.decode(encoded.trim().trim('"'), StandardCharsets.UTF_8)
                }.getOrNull()
                if (!decoded.isNullOrBlank()) return decoded
            }
            CD_QUOTED_REGEX.find(header)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let {
                return it
            }
            CD_PLAIN_REGEX.find(header)?.groupValues?.getOrNull(1)?.trim()?.trim('"')?.takeIf { it.isNotEmpty() }?.let {
                return it
            }
            return null
        }

        private val CD_EXT_REGEX = Regex("filename\\*\\s*=\\s*(?:UTF-8|utf-8)''([^;]+)", RegexOption.IGNORE_CASE)
        private val CD_QUOTED_REGEX = Regex("filename\\s*=\\s*\"([^\"]+)\"", RegexOption.IGNORE_CASE)
        private val CD_PLAIN_REGEX = Regex("filename\\s*=\\s*([^;\\s]+)", RegexOption.IGNORE_CASE)

        private fun inferFilenameFromUrl(url: String, contentDisposition: String?, mimeType: String?): String {
            val guessed = runCatching { URLUtil.guessFileName(url, contentDisposition, mimeType) }.getOrNull()
            if (!guessed.isNullOrBlank() && guessed != "downloadfile.bin") return guessed
            val pathSegment = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
            return pathSegment.ifBlank { "download_${System.currentTimeMillis()}" }
        }

        private fun encodeHeadersJson(headers: Map<String, String>): String {
            if (headers.isEmpty()) return "{}"
            return JSONObject().apply {
                headers.forEach { (k, v) -> put(k, v) }
            }.toString()
        }

        private fun parseHeadersJson(json: String): Map<String, String> {
            if (json.isBlank() || json == "{}") return emptyMap()
            return runCatching {
                val obj = JSONObject(json)
                buildMap {
                    val keys = obj.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        put(key, obj.optString(key, ""))
                    }
                }
            }.getOrDefault(emptyMap())
        }
    }
}
