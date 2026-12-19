package com.github.gbandszxc.yuuka.data.sync

import android.content.Context
import androidx.annotation.StringRes
import com.github.gbandszxc.yuuka.R
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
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
) : IOException(message, cause)

class WebDavClient(
    private val httpClient: OkHttpClient = defaultClient(),
    private val context: Context? = null,
) {
    private fun msg(@StringRes id: Int, fallback: String, vararg args: Any): String =
        context?.getString(id, *args) ?: fallback

    suspend fun testConnection(config: ResolvedWebDavCredentials): Result<String> {
        return executeIo {
            val baseUrl = parseBaseUrl(config.serverUrl)
            val segments = parseRemoteSegments(config.remotePath)
            val auth = Credentials.basic(config.username, config.password, Charsets.UTF_8)
            val targetUrl = buildDirectoryUrl(baseUrl, segments)

            val propfindBody = PROPFIND_XML.toRequestBody(MEDIA_TYPE_XML)
            val targetRequest = Request.Builder()
                .url(targetUrl)
                .header("Authorization", auth)
                .header("Depth", "0")
                .method("PROPFIND", propfindBody)
                .build()

            httpClient.newCall(targetRequest).execute().use { response ->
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

            val rootRequest = Request.Builder()
                .url(buildDirectoryUrl(baseUrl, emptyList()))
                .header("Authorization", auth)
                .header("Depth", "0")
                .method("PROPFIND", PROPFIND_XML.toRequestBody(MEDIA_TYPE_XML))
                .build()

            httpClient.newCall(rootRequest).execute().use { rootResponse ->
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
                    // WebDAV servers return 405, 301/302, or 409 when a collection already exists.
                    val ok = response.code in MKCOL_SUCCESS_CODES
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

    suspend fun getBytes(
        config: ResolvedWebDavCredentials,
        fileName: String,
        maxBytes: Int? = null,
        onVersion: ((String?) -> Unit)? = null,
    ): Result<ByteArray?> {
        return executeIo {
            val baseUrl = parseBaseUrl(config.serverUrl)
            val segments = parseRemoteSegments(config.remotePath)
            val fileUrl = buildFileUrl(baseUrl, segments, fileName)
            val auth = Credentials.basic(config.username, config.password, Charsets.UTF_8)

            val request = Request.Builder()
                .url(fileUrl)
                .header("Authorization", auth)
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                when {
                    response.code == 404 -> null
                    response.isSuccessful -> {
                        onVersion?.invoke(response.header("ETag"))
                        if (maxBytes == null) response.body?.bytes() ?: ByteArray(0)
                        else response.peekBody(maxBytes + 1L).bytes().also {
                            if (it.size > maxBytes) {
                                throw WebDavClientException(
                                    msg(
                                        R.string.webdav_error_file_too_large,
                                        "Cloud file $fileName is too large; sync stopped",
                                        fileName,
                                    ),
                                )
                            }
                        }
                    }
                    else -> throw WebDavClientException(
                        msg(
                            R.string.webdav_error_download,
                            "Failed to download $fileName from WebDAV (HTTP ${response.code})",
                            fileName,
                            response.code,
                        ),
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
    ): Result<Unit> {
        return executeIo {
            val baseUrl = parseBaseUrl(config.serverUrl)
            val segments = parseRemoteSegments(config.remotePath)
            val fileUrl = buildFileUrl(baseUrl, segments, fileName)
            val auth = Credentials.basic(config.username, config.password, Charsets.UTF_8)

            val request = Request.Builder()
                .url(fileUrl)
                .header("Authorization", auth)
                .apply { condition?.let { header(it.first, it.second) } }
                .put(bytes.toRequestBody(mediaType.toMediaType()))
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.code == 412) {
                    throw WebDavClientException(
                        msg(R.string.webdav_error_conflict, "Cloud file changed. Sync again."),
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
                    )
                }
            }
        }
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
        private val MKCOL_SUCCESS_CODES = setOf(200, 201, 204, 301, 302, 405, 409)
        private const val PROPFIND_XML =
            "<?xml version=\"1.0\" encoding=\"utf-8\"?><d:propfind xmlns:d=\"DAV:\"><d:prop><d:resourcetype/></d:prop></d:propfind>"

        private fun defaultClient(): OkHttpClient {
            return OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .writeTimeout(30, TimeUnit.SECONDS)
                .build()
        }
    }
}
