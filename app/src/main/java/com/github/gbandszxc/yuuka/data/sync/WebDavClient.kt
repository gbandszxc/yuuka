package com.github.gbandszxc.yuuka.data.sync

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

class WebDavClient(
    private val httpClient: OkHttpClient = defaultClient(),
) {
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
                    200, 207 -> return@executeIo "连接成功 (HTTP ${response.code})"
                    401, 403 -> throw IOException("WebDAV 认证失败 (HTTP ${response.code})")
                    404 -> Unit
                    405, 501 -> return@executeIo testWithOptions(baseUrl, auth)
                    else -> {
                        if (!response.isSuccessful) {
                            throw IOException("WebDAV PROPFIND 失败 (HTTP ${response.code})")
                        }
                        return@executeIo "连接成功 (HTTP ${response.code})"
                    }
                }
            }

            if (segments.isEmpty()) {
                throw IOException("WebDAV 根目录不可用 (HTTP 404)")
            }

            val rootRequest = Request.Builder()
                .url(buildDirectoryUrl(baseUrl, emptyList()))
                .header("Authorization", auth)
                .header("Depth", "0")
                .method("PROPFIND", PROPFIND_XML.toRequestBody(MEDIA_TYPE_XML))
                .build()

            httpClient.newCall(rootRequest).execute().use { rootResponse ->
                when (rootResponse.code) {
                    200, 207 -> "连接成功，同步目录将在首次同步时自动创建"
                    401, 403 -> throw IOException("WebDAV 认证失败 (HTTP ${rootResponse.code})")
                    405, 501 -> testWithOptions(baseUrl, auth)
                    else -> {
                        if (rootResponse.isSuccessful) {
                            "连接成功 (HTTP ${rootResponse.code})"
                        } else {
                            throw IOException("WebDAV 服务器不可用 (HTTP ${rootResponse.code})")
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
                        throw IOException("创建 WebDAV 目录失败: ${accumulated.joinToString("/")} (HTTP ${response.code})")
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
                            check(it.size <= maxBytes) { "云端 $fileName 文件过大，已停止同步" }
                        }
                    }
                    else -> throw IOException("WebDAV 下载 $fileName 失败 (HTTP ${response.code})")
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
                if (response.code == 412) throw IOException("云端文件已变化，请重新同步")
                if (!response.isSuccessful) {
                    throw IOException("WebDAV 上传 $fileName 失败 (HTTP ${response.code})")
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
                throw IOException("WebDAV 认证失败 (HTTP ${response.code})")
            }
            if (!response.isSuccessful) {
                throw IOException("WebDAV OPTIONS 探测失败 (HTTP ${response.code})")
            }
            return "连接成功 (HTTP ${response.code})"
        }
    }

    private fun parseBaseUrl(rawUrl: String): HttpUrl {
        val trimmed = rawUrl.trim()
        val parsed = trimmed.toHttpUrlOrNull()
            ?: throw IllegalArgumentException("无效的 WebDAV 服务器地址")
        if (parsed.scheme != "http" && parsed.scheme != "https") {
            throw IllegalArgumentException("WebDAV 地址必须使用 http 或 https")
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
                    throw IllegalArgumentException("非法远程路径段: $seg")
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
        require(cleanName.isNotEmpty() && '/' !in cleanName && cleanName != "." && cleanName != "..") {
            "非法远程文件名: $fileName"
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
        } catch (e: Throwable) {
            Result.failure(e)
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
