package com.github.gbandszxc.yuuka.data.sync

import android.content.Context
import androidx.annotation.StringRes
import com.github.gbandszxc.yuuka.R
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.github.gbandszxc.yuuka.data.net.MaxBytesExceededException
import com.github.gbandszxc.yuuka.data.net.SharedHttp
import com.github.gbandszxc.yuuka.data.net.SharedHttp.readBodyBytesCapped
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody

data class ResolvedWebDavCredentials(
    val serverUrl: String,
    val remotePath: String,
    val username: String,
    val password: String,
)

class WebDavClientException(
    message: String,
    cause: Throwable? = null,
    val status: Int? = null,
) : IOException(message, cause)

class WebDavClient(
    private val httpClient: OkHttpClient = defaultClient(),
    private val context: Context? = null,
) {
    internal fun msg(@StringRes id: Int, fallback: String, vararg args: Any): String =
        context?.getString(id, *args) ?: fallback

    suspend fun testConnection(config: ResolvedWebDavCredentials): Result<String> {
        return executeIo {
            val baseUrl = parseBaseUrl(config.serverUrl)
            val segments = parseRemoteSegments(config.remotePath)
            val auth = Credentials.basic(config.username, config.password, Charsets.UTF_8)
            val targetUrl = buildDirectoryUrl(baseUrl, segments)

            probeDirectory(targetUrl, auth).use { response ->
                when (response.code) {
                    200, 207 -> return@executeIo msg(
                        R.string.webdav_conn_success_http,
                        "Connected (HTTP ${response.code})",
                        response.code,
                    )
                    401, 403 -> throw WebDavClientException(
                        msg(
                            R.string.webdav_error_auth,
                            "WebDAV authentication failed (HTTP ${response.code})",
                            response.code,
                        ),
                    )
                    404 -> Unit
                    405, 501 -> return@executeIo testWithOptions(baseUrl, auth)
                    else -> {
                        if (!response.isSuccessful) {
                            throw WebDavClientException(
                                msg(
                                    R.string.webdav_error_propfind,
                                    "WebDAV PROPFIND failed (HTTP ${response.code})",
                                    response.code,
                                ),
                            )
                        }
                        return@executeIo msg(
                            R.string.webdav_conn_success_http,
                            "Connected (HTTP ${response.code})",
                            response.code,
                        )
                    }
                }
            }

            if (segments.isEmpty()) {
                throw WebDavClientException(
                    msg(
                        R.string.webdav_error_root_unavailable,
                        "WebDAV root folder unavailable (HTTP 404)",
                    ),
                )
            }

            probeDirectory(buildDirectoryUrl(baseUrl, emptyList()), auth).use { rootResponse ->
                when (rootResponse.code) {
                    200, 207 -> msg(
                        R.string.webdav_conn_success_create_dir,
                        "Connected; sync folder will be created on first sync",
                    )
                    401, 403 -> throw WebDavClientException(
                        msg(
                            R.string.webdav_error_auth,
                            "WebDAV authentication failed (HTTP ${rootResponse.code})",
                            rootResponse.code,
                        ),
                    )
                    405, 501 -> testWithOptions(baseUrl, auth)
                    else -> {
                        if (rootResponse.isSuccessful) {
                            msg(
                                R.string.webdav_conn_success_http,
                                "Connected (HTTP ${rootResponse.code})",
                                rootResponse.code,
                            )
                        } else {
                            throw WebDavClientException(
                                msg(
                                    R.string.webdav_error_server_unavailable,
                                    "WebDAV server unavailable (HTTP ${rootResponse.code})",
                                    rootResponse.code,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    private fun probeDirectory(url: HttpUrl, auth: String) = httpClient.newCall(
        Request.Builder().url(url)
            .header("Authorization", auth)
            .header("Depth", "0")
            .method("PROPFIND", PROPFIND_XML.toRequestBody(MEDIA_TYPE_XML))
            .build(),
    ).execute()

    // Some WebDAV servers return 409 for a missing ancestor. A conflict alone never means an empty backup.
    private fun missingParent(config: ResolvedWebDavCredentials): Boolean {
        val base = parseBaseUrl(config.serverUrl)
        val segments = parseRemoteSegments(config.remotePath)
        val auth = Credentials.basic(config.username, config.password, Charsets.UTF_8)
        for (depth in segments.size downTo 1) {
            when (probeDirectory(buildDirectoryUrl(base, segments.take(depth)), auth).use { it.code }) {
                404 -> return true
                409 -> continue
                else -> return false
            }
        }
        return false
    }

    suspend fun ensureRemoteDirectory(config: ResolvedWebDavCredentials): Result<Unit> {
        return executeIo {
            val baseUrl = parseBaseUrl(config.serverUrl)
            val segments = parseRemoteSegments(config.remotePath)
            if (segments.isEmpty()) return@executeIo Unit
            val auth = Credentials.basic(config.username, config.password, Charsets.UTF_8)

            val accumulated = mutableListOf<String>()
            for (segment in segments) {
                accumulated.add(segment)
                val dirUrl = buildDirectoryUrl(baseUrl, accumulated)
                val request = Request.Builder()
                    .url(dirUrl)
                    .header("Authorization", auth)
                    .method("MKCOL", null)
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    val ok = response.code in MKCOL_SUCCESS_CODES ||
                        (response.code == 409 && probeDirectory(dirUrl, auth).use { it.code == 200 || it.code == 207 })
                    if (!ok) {
                        val path = accumulated.joinToString("/")
                        throw WebDavClientException(
                            msg(
                                R.string.webdav_error_mkdir,
                                "Failed to create WebDAV folder: $path (HTTP ${response.code})",
                                path,
                                response.code,
                            ),
                        )
                    }
                }
            }
        }
    }

    private fun fileRequest(config: ResolvedWebDavCredentials, name: String): Request.Builder =
        Request.Builder()
            .url(buildFileUrl(parseBaseUrl(config.serverUrl), parseRemoteSegments(config.remotePath), name))
            .header("Authorization", Credentials.basic(config.username, config.password, Charsets.UTF_8))

    suspend fun getBytes(
        config: ResolvedWebDavCredentials,
        fileName: String,
        maxBytes: Int? = null,
        onVersion: ((String?) -> Unit)? = null,
    ): Result<ByteArray?> {
        return executeIo {
            val request = fileRequest(config, fileName).header("Cache-Control", "no-cache").get().build()

            httpClient.newCall(request).execute().use { response ->
                when {
                    response.code == 404 || (response.code == 409 && missingParent(config)) -> null
                    response.isSuccessful -> {
                        onVersion?.invoke(response.header("ETag"))
                        if (maxBytes == null) response.body?.bytes() ?: ByteArray(0)
                        else try {
                            response.readBodyBytesCapped(maxBytes.toLong())
                        } catch (_: MaxBytesExceededException) {
                            throw WebDavClientException(
                                msg(
                                    R.string.webdav_error_file_too_large,
                                    "Cloud file $fileName is too large; sync stopped",
                                    fileName,
                                ),
                            )
                        }
                    }
                    else -> throw WebDavClientException(
                        msg(
                            R.string.webdav_error_download,
                            "Failed to download $fileName from WebDAV (HTTP ${response.code})",
                            fileName,
                            response.code,
                        ),
                        status = response.code,
                    )
                }
            }
        }
    }

    suspend fun putBytes(
        config: ResolvedWebDavCredentials,
        fileName: String,
        bytes: ByteArray,
        mediaType: String,
        condition: Pair<String, String>? = null,
    ): Result<Unit> = put(config, fileName, bytes.toRequestBody(mediaType.toMediaType()), condition)

    internal suspend fun putArchive(config: ResolvedWebDavCredentials, name: String, file: File) =
        put(config, name, file.asRequestBody("application/zip".toMediaType()), "If-None-Match" to "*")

    private suspend fun put(
        config: ResolvedWebDavCredentials,
        fileName: String,
        body: RequestBody,
        condition: Pair<String, String>?,
    ): Result<Unit> {
        return executeIo {
            val request = fileRequest(config, fileName)
                .apply { condition?.let { header(it.first, it.second) } }
                .put(body)
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.code == 412) {
                    throw WebDavClientException(
                        msg(R.string.webdav_error_conflict, "Cloud file changed. Sync again."),
                        status = 412,
                    )
                }
                if (!response.isSuccessful) {
                    throw WebDavClientException(
                        msg(
                            R.string.webdav_error_upload,
                            "Failed to upload $fileName to WebDAV (HTTP ${response.code})",
                            fileName,
                            response.code,
                        ),
                        status = response.code,
                    )
                }
            }
        }
    }

    internal suspend fun readArchive(
        config: ResolvedWebDavCredentials,
        name: String,
        summary: BackupSummary,
        target: File?,
    ): Result<Unit> = executeIo {
        val request = fileRequest(config, name).header("Cache-Control", "no-cache").get().build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw WebDavClientException(
                    msg(R.string.webdav_error_download, "Failed to download $name (HTTP ${response.code})", name, response.code),
                )
            }
            val digest = MessageDigest.getInstance("SHA-256")
            val input = response.body?.byteStream() ?: throw invalidArchive()
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            target?.outputStream().use { output ->
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    total += read
                    if (total > summary.size) throw invalidArchive()
                    digest.update(buffer, 0, read)
                    output?.write(buffer, 0, read)
                }
            }
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            if (total != summary.size || hash != summary.sha256) throw invalidArchive()
        }
    }

    private fun invalidArchive() = WebDavClientException(
        msg(R.string.cloud_invalid_archive, "Backup size or checksum mismatch"),
    )

    internal suspend fun delete(config: ResolvedWebDavCredentials, name: String): Result<Boolean> = executeIo {
        val request = fileRequest(config, name).delete().build()
        httpClient.newCall(request).execute().use { it.isSuccessful || it.code == 404 }
    }

    internal suspend fun acquireLock(config: ResolvedWebDavCredentials): Result<Unit> = executeIo {
        val request = lockRequest(config).method("MKCOL", null).build()
        fun create() = httpClient.newCall(request).execute().use { it.code == 201 }
        if (create()) return@executeIo

        // A failed client may leave a lock. Only use the server clock to expire it.
        val head = lockRequest(config).head().header("Cache-Control", "no-cache").build()
        val expired = httpClient.newCall(head).execute().use { response ->
            fun time(header: String?) = runCatching {
                ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toEpochSecond()
            }.getOrNull()
            val modified = response.header("Last-Modified")
            val now = time(response.header("Date"))
            val then = time(modified)
            if (response.isSuccessful && now != null && then != null && now - then >= 600) modified else null
        }
        if (expired != null && releaseLock(config, expired) && create()) return@executeIo
        throw WebDavClientException(
            msg(R.string.cloud_write_locked, "Cloud write lock unavailable. Retry in ten minutes."),
        )
    }

    private fun lockRequest(config: ResolvedWebDavCredentials): Request.Builder {
        val path = parseRemoteSegments(config.remotePath)
        require(path.last().startsWith("yuuka-lock-") && path.dropLast(1).last() == "backups")
        return Request.Builder()
            .url(buildDirectoryUrl(parseBaseUrl(config.serverUrl), path))
            .header("Authorization", Credentials.basic(config.username, config.password, Charsets.UTF_8))
    }

    internal suspend fun unlock(config: ResolvedWebDavCredentials) = executeIo { releaseLock(config) }

    private fun releaseLock(config: ResolvedWebDavCredentials, modified: String? = null): Boolean {
        val request = lockRequest(config).apply {
            if (modified != null) header("If-Unmodified-Since", modified)
        }.delete().build()
        return httpClient.newCall(request).execute().use { it.isSuccessful || it.code == 404 }
    }

    private fun testWithOptions(baseUrl: HttpUrl, auth: String): String {
        val optionsRequest = Request.Builder()
            .url(buildDirectoryUrl(baseUrl, emptyList()))
            .header("Authorization", auth)
            .method("OPTIONS", null)
            .build()
        httpClient.newCall(optionsRequest).execute().use { response ->
            if (response.code == 401 || response.code == 403) {
                throw WebDavClientException(
                    msg(
                        R.string.webdav_error_auth,
                        "WebDAV authentication failed (HTTP ${response.code})",
                        response.code,
                    ),
                )
            }
            if (!response.isSuccessful) {
                throw WebDavClientException(
                    msg(
                        R.string.webdav_error_options,
                        "WebDAV OPTIONS check failed (HTTP ${response.code})",
                        response.code,
                    ),
                )
            }
            return msg(
                R.string.webdav_conn_success_http,
                "Connected (HTTP ${response.code})",
                response.code,
            )
        }
    }

    private fun parseBaseUrl(rawUrl: String): HttpUrl {
        val trimmed = rawUrl.trim()
        val parsed = trimmed.toHttpUrlOrNull()
            ?: throw WebDavClientException(
                msg(R.string.webdav_error_invalid_url, "Invalid WebDAV server URL"),
            )
        if (parsed.scheme != "http" && parsed.scheme != "https") {
            throw WebDavClientException(
                msg(R.string.webdav_error_invalid_scheme, "WebDAV URL must use http or https"),
            )
        }
        return parsed
    }

    private fun parseRemoteSegments(remotePath: String): List<String> {
        val trimmed = remotePath.trim().trim('/')
        if (trimmed.isEmpty()) return emptyList()
        return trimmed.split('/')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .onEach { seg ->
                if (seg == "." || seg == "..") {
                    throw WebDavClientException(
                        msg(
                            R.string.webdav_error_invalid_path_seg,
                            "Invalid remote path segment: $seg",
                            seg,
                        ),
                    )
                }
            }
    }

    private fun buildDirectoryUrl(baseUrl: HttpUrl, segments: List<String>): HttpUrl {
        val builder = baseUrl.newBuilder()
        for (segment in segments) {
            builder.addPathSegment(segment)
        }
        if (segments.isNotEmpty() || baseUrl.pathSegments.lastOrNull()?.isNotEmpty() == true) {
            builder.addPathSegment("")
        }
        return builder.build()
    }

    private fun buildFileUrl(baseUrl: HttpUrl, segments: List<String>, fileName: String): HttpUrl {
        val cleanName = fileName.trim().trim('/')
        if (cleanName.isEmpty() || '/' in cleanName || cleanName == "." || cleanName == "..") {
            throw WebDavClientException(
                msg(
                    R.string.webdav_error_invalid_filename,
                    "Invalid remote filename: $fileName",
                    fileName,
                ),
            )
        }
        val builder = baseUrl.newBuilder()
        for (segment in segments) {
            builder.addPathSegment(segment)
        }
        builder.addPathSegment(cleanName)
        return builder.build()
    }

    private suspend inline fun <T> executeIo(crossinline block: () -> T): Result<T> {
        return try {
            Result.success(withContext(Dispatchers.IO) { block() })
        } catch (e: CancellationException) {
            throw e
        } catch (e: WebDavClientException) {
            Result.failure(e)
        } catch (e: Throwable) {
            Result.failure(
                WebDavClientException(
                    msg(R.string.webdav_error_connection_failed, "WebDAV connection failed"),
                    e,
                ),
            )
        }
    }

    companion object {
        private val MEDIA_TYPE_XML = "application/xml; charset=utf-8".toMediaType()
        private val MKCOL_SUCCESS_CODES = setOf(200, 201, 204, 301, 302, 405)
        private const val PROPFIND_XML =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/></d:prop></d:propfind>"

        private fun defaultClient(): OkHttpClient {
            return SharedHttp.client.newBuilder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()
        }
    }
}
