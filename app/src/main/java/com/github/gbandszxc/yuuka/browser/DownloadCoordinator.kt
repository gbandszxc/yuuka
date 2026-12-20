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
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.IOException
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

class DownloadCoordinator(
    private val context: Context,
    private val account: () -> String,
    private val onTransfer: (DownloadRecord) -> Unit,
    private val okHttpClient: OkHttpClient = defaultOkHttpClient(),
    private val mediaStoreSaver: MediaStoreSaver = MediaStoreSaver(context),
    private val persistenceSink: DownloadPersistenceSink? = null,
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val _downloads = MutableStateFlow<List<DownloadRecord>>(emptyList())
    val downloads: StateFlow<List<DownloadRecord>> = _downloads.asStateFlow()

    private val activeCalls = ConcurrentHashMap<String, Call>()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val cancelledIds = ConcurrentHashMap.newKeySet<String>()

    init {
        if (persistenceSink != null) {
            scope.launch { reloadFromPersistence() }
        }
    }

    suspend fun reloadFromPersistence() {
        val owner = account()
        val loaded = persistenceSink?.loadDownloads(owner).orEmpty()
        val live = _downloads.value.filter { it.isActive || it.accountId == owner }
        val ids = live.mapTo(hashSetOf()) { it.id }
        val interrupted = mutableListOf<DownloadRecord>()
        val persisted = loaded.filterNot { it.id in ids }.map { record ->
            if (!record.isActive) record else record.copy(
                status = DownloadStatus.Failed,
                errorMessage = context.getString(R.string.download_error_interrupted),
                updatedAtMs = System.currentTimeMillis(),
            ).also { interrupted.add(it) }
        }
        if (interrupted.isNotEmpty()) {
            interrupted.forEach { persistenceSink?.upsertDownload(it) }
        }
        if (owner == account()) _downloads.update { current ->
            val retained = current.filter { it.isActive || it.accountId == owner }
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
        val job = scope.launch {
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
        activeJobs[id] = job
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
    ): Result<DownloadRecord> {
        val id = UUID.randomUUID().toString()
        return executeDownload(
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

    suspend fun saveBlob(
        incognito: Boolean,
        base64Data: String,
        mimeType: String,
        filename: String,
    ): Result<DownloadRecord> = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val id = UUID.randomUUID().toString()
        val owner = account()
        val savedResult = mediaStoreSaver.saveBase64(base64Data, filename, mimeType)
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
                errorMessage = context.getString(R.string.download_error_save_blob),
                createdAtMs = now,
                updatedAtMs = System.currentTimeMillis(),
            )
            upsertRecord(failed)
        }
    }

    fun cancelDownload(id: String): Job? {
        val existing = _downloads.value.firstOrNull { it.id == id && it.isActive }
        val activeCall = activeCalls.remove(id)
        val activeJob = activeJobs.remove(id)
        if (activeCall != null || activeJob != null || existing != null) {
            cancelledIds += id
        }
        activeCall?.cancel()
        activeJob?.cancel()
        if (existing == null) {
            cancelledIds.remove(id)
            return null
        }
        val updated = existing.copy(status = DownloadStatus.Cancelled, updatedAtMs = System.currentTimeMillis())
        if (updated.incognito) {
            _downloads.update { records -> records.filterNot { it.id == id } }
            cancelledIds.remove(id)
            return null
        }
        upsertRecordInMemory(updated)
        return scope.launch {
            persistenceSink?.upsertDownload(updated)
            cancelledIds.remove(id)
        }
    }

    internal fun forgetFinishedRecords(ids: Set<String>) {
        _downloads.update { records -> records.filterNot { !it.isActive && it.id in ids } }
    }

    fun deleteDownload(id: String, deleteMediaStoreFile: Boolean = false) {
        val existing = _downloads.value.firstOrNull { it.id == id } ?: return
        if (existing.isActive) {
            cancelledIds += id
            activeCalls.remove(id)?.cancel()
            activeJobs.remove(id)?.cancel()
        }
        _downloads.update { list -> list.filterNot { it.id == id } }
        scope.launch {
            val targetUri = existing.contentUri
            if (deleteMediaStoreFile && !targetUri.isNullOrBlank()) {
                runCatching {
                    context.contentResolver.delete(Uri.parse(targetUri), null, null)
                }
            }
            if (!existing.incognito) persistenceSink?.deleteDownload(id, existing.accountId)
        }
    }

    fun retryDownload(id: String): Boolean {
        val record = _downloads.value.firstOrNull { it.id == id } ?: return false
        if (record.isActive || record.url.isBlank() || record.url.startsWith("blob://")) return false
        val headers = parseHeadersJson(record.headersJson)
        val job = scope.launch {
            executeDownload(
                id = id,
                incognito = record.incognito,
                owner = record.accountId,
                url = record.url,
                suggestedFilename = record.filename,
                headers = headers,
                cookies = record.cookies,
                userAgent = record.userAgent,
                onProgress = null,
                referer = record.referer,
                mimeTypeHint = record.mimeType,
                preserveCreatedAtMs = record.createdAtMs,
            )
        }
        activeJobs[id] = job
        return true
    }

    suspend fun removedDownloadIds(records: List<DownloadRecord>): Set<String> = withContext(Dispatchers.IO) {
        val candidates = records.filter { it.status == DownloadStatus.Completed }
        if (candidates.isEmpty()) return@withContext emptySet()
        val available = mutableSetOf<Long>()
        try {
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Downloads._ID),
                Bundle().apply { putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_EXCLUDE) },
                null,
            )?.use { cursor ->
                while (cursor.moveToNext()) available.add(cursor.getLong(0))
            } ?: return@withContext emptySet()
        } catch (_: SecurityException) {
            return@withContext emptySet()
        }
        candidates.filter { record ->
            record.contentUri?.substringAfterLast('/')?.toLongOrNull() !in available
        }.mapTo(mutableSetOf()) { it.id }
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
        preserveCreatedAtMs: Long? = null,
    ): Result<DownloadRecord> = withContext(Dispatchers.IO) {
        cancelledIds.remove(id)
        val createdAt = preserveCreatedAtMs ?: System.currentTimeMillis()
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
            totalBytes = -1L,
            downloadedBytes = 0L,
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

            val call = okHttpClient.newCall(requestBuilder.build())
            activeCalls[id] = call

            call.execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("HTTP ${response.code} ${response.message}".trim())
                }
                val body = response.body ?: throw IOException("Empty response body")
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
                val contentLength = body.contentLength()
                record = record.copy(
                    filename = resolvedFilename,
                    mimeType = effectiveMime,
                    totalBytes = contentLength,
                    status = DownloadStatus.Running,
                    updatedAtMs = System.currentTimeMillis(),
                )
                upsertRecord(record)

                var lastEmitAt = 0L
                val saveResult = body.byteStream().use { input ->
                    mediaStoreSaver.saveFromStream(
                        inputStream = input,
                        filename = resolvedFilename,
                        mimeType = effectiveMime,
                    ) { written ->
                        if (id in cancelledIds) {
                            throw CancellationException("Download cancelled")
                        }
                        val now = System.currentTimeMillis()
                        if (now - lastEmitAt >= PROGRESS_THROTTLE_MS || (contentLength > 0 && written >= contentLength)) {
                            lastEmitAt = now
                            record = record.copy(
                                downloadedBytes = written,
                                updatedAtMs = now,
                            )
                            upsertRecordInMemory(record)
                            onProgress?.invoke(written, contentLength)
                        }
                    }
                }

                val saved = saveResult.getOrThrow()
                val completed = record.copy(
                    filename = saved.displayName,
                    mimeType = saved.mimeType,
                    totalBytes = if (contentLength > 0L) contentLength else saved.sizeBytes,
                    downloadedBytes = saved.sizeBytes,
                    status = DownloadStatus.Completed,
                    contentUri = saved.uri.toString(),
                    errorMessage = null,
                    updatedAtMs = System.currentTimeMillis(),
                )
                upsertRecord(completed)
                onProgress?.invoke(saved.sizeBytes, completed.totalBytes)
                Result.success(completed)
            }
        } catch (ce: CancellationException) {
            withContext(NonCancellable) {
                val cancelled = record.copy(
                    status = DownloadStatus.Cancelled,
                    updatedAtMs = System.currentTimeMillis(),
                )
                upsertRecord(cancelled)
            }
            if (id in cancelledIds) {
                Result.failure(ce)
            } else {
                throw ce
            }
        } catch (t: Throwable) {
            val status = if (id in cancelledIds) DownloadStatus.Cancelled else DownloadStatus.Failed
            val failed = record.copy(
                status = status,
                errorMessage = if (status == DownloadStatus.Cancelled) {
                    null
                } else {
                    context.getString(R.string.download_error_failed)
                },
                updatedAtMs = System.currentTimeMillis(),
            )
            withContext(NonCancellable) {
                upsertRecord(failed)
            }
            Result.failure(t)
        } finally {
            activeCalls.remove(id)
            activeJobs.remove(id)
            cancelledIds.remove(id)
        }
    }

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
            mediaStoreSaver.saveBytes(decoded.bytes, name, decoded.mimeType)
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
                errorMessage = error.message,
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
        if (!record.isActive && (record.incognito || record.accountId != account())) {
            _downloads.update { list -> list.filterNot { it.id == record.id } }
        } else {
            upsertRecordInMemory(record)
        }
        if (record.status != DownloadStatus.Running) onTransfer(record)
        if (!record.incognito) persistenceSink?.upsertDownload(record)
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
