package com.github.gbandszxc.yuuka.userscript

import com.github.gbandszxc.yuuka.data.net.SharedHttp
import java.io.IOException
import java.nio.charset.Charset
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

internal val greasyForkPageRegex = Regex(
    "^https?://(?:www\\.)?(greasyfork\\.org|sleazyfork\\.org)(?:/[a-zA-Z0-9_-]+)?/scripts/(\\d+)(?:-[^/?#]*)?(?:/?(?:[?#].*)?)?$",
    RegexOption.IGNORE_CASE,
)

enum class UserscriptError {
    EmptyUrl,
    MissingHeader,
    StateChanged,
    IdMismatch,
    MissingUpdateUrl,
    VersionChanged,
    ContentMismatch,
}

class UserscriptException(val error: UserscriptError) : IllegalStateException(error.name)

class UserscriptInstaller(
    private val store: UserscriptStore,
    private val okHttpClient: OkHttpClient = SharedHttp.client,
) {
    private val anchorTagRegex = Regex("<a\\b([^>]*)>", RegexOption.IGNORE_CASE)
    private val classAttrRegex = Regex("\\bclass\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)
    private val hrefAttrRegex = Regex("\\bhref\\s*=\\s*[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE)

    suspend fun previewFromUrl(url: String): Result<UserscriptPreview> = runCatching {
        val trimmed = url.trim()
        if (trimmed.isEmpty()) throw UserscriptException(UserscriptError.EmptyUrl)

        val (resolvedUrl, sourceCode) = resolveAndFetchScript(trimmed)
        val metadata = UserscriptMetadataParser.parse(sourceCode)
            ?: throw UserscriptException(UserscriptError.MissingHeader)

        UserscriptPreview(
            metadata = metadata.copy(downloadUrl = metadata.downloadUrl ?: resolvedUrl),
            sourceCode = sourceCode,
            resolvedDownloadUrl = resolvedUrl,
        )
    }

    suspend fun installFromUrl(url: String): Result<InstalledUserscript> = runCatching {
        val preview = previewFromUrl(url).getOrThrow()
        installFromSource(preview.sourceCode, preview.resolvedDownloadUrl).getOrThrow()
    }

    suspend fun installFromSource(
        sourceCode: String,
        downloadUrl: String? = null,
        replacing: InstalledUserscript? = null,
    ): Result<InstalledUserscript> = runCatching {
        val parsed = UserscriptMetadataParser.parse(sourceCode)
            ?: throw UserscriptException(UserscriptError.MissingHeader)

        val metadata = if (parsed.downloadUrl.isNullOrBlank() && !downloadUrl.isNullOrBlank()) {
            parsed.copy(downloadUrl = downloadUrl.trim())
        } else {
            parsed
        }

        val cachedResources = fetchAllResources(metadata)
        val existing = store.getScript(metadata.id)
        if (replacing != null && existing != replacing) {
            throw UserscriptException(UserscriptError.StateChanged)
        }
        val now = System.currentTimeMillis()
        val installed = InstalledUserscript(
            id = metadata.id,
            metadata = metadata,
            sourceCode = sourceCode,
            enabled = existing?.enabled ?: true,
            installedAt = existing?.installedAt ?: now,
            updatedAt = now,
        )

        store.saveScript(installed)
        store.replaceCachedResources(metadata.id, cachedResources)
        installed
    }

    suspend fun checkUpdate(script: InstalledUserscript): String? {
        val url = script.metadata.checkUrl ?: return null
        val meta = previewFromUrl(url).getOrThrow().metadata
        if (meta.id != script.id) throw UserscriptException(UserscriptError.IdMismatch)
        return meta.version.takeIf { UserscriptMetadataParser.compareVersions(it, script.metadata.version) > 0 }
    }

    suspend fun applyUpdate(script: InstalledUserscript, version: String): Result<InstalledUserscript> = runCatching {
        val checkUrl = script.metadata.checkUrl ?: throw UserscriptException(UserscriptError.MissingUpdateUrl)

        val (resolvedCheckUrl, checkPayload) = resolveAndFetchScript(checkUrl)
        val remoteMeta = UserscriptMetadataParser.parse(checkPayload)
            ?: throw UserscriptException(UserscriptError.MissingHeader)

        if (remoteMeta.id != script.id || version != remoteMeta.version ||
            UserscriptMetadataParser.compareVersions(version, script.metadata.version) <= 0
        ) {
            throw UserscriptException(UserscriptError.VersionChanged)
        }

        val codeUrl = remoteMeta.downloadUrl?.takeIf { it.isNotBlank() }
            ?: script.metadata.downloadUrl?.takeIf { it.isNotBlank() }
            ?: resolvedCheckUrl

        // @updateURL often serves a lightweight .meta.js stub without code body.
        val needsSeparateDownload = codeUrl != resolvedCheckUrl ||
            stripHeaderBlock(checkPayload).isBlank()

        val (finalDownloadUrl, finalSource) = if (needsSeparateDownload) {
            resolveAndFetchScript(codeUrl)
        } else {
            resolvedCheckUrl to checkPayload
        }

        val meta = UserscriptMetadataParser.parse(finalSource)
        if (meta?.id != script.id || meta.version != version || stripHeaderBlock(finalSource).isBlank()) {
            throw UserscriptException(UserscriptError.ContentMismatch)
        }
        installFromSource(finalSource, finalDownloadUrl, replacing = script).getOrThrow()
    }

    private suspend fun resolveAndFetchScript(url: String): Pair<String, String> {
        val gfMatch = greasyForkPageRegex.matchEntire(url)
        if (gfMatch == null) {
            val payload = fetchText(url)
            return payload.finalUrl to payload.text
        }

        val host = gfMatch.groupValues[1].lowercase()
        val scriptId = gfMatch.groupValues[2]
        val fallbackUrl = "https://update.$host/scripts/$scriptId/script.user.js"

        val pageResult = runCatching { fetchText(url) }.getOrNull()
        if (pageResult != null) {
            if (!pageResult.contentType.contains("html", ignoreCase = true) &&
                UserscriptMetadataParser.parse(pageResult.text) != null
            ) {
                return pageResult.finalUrl to pageResult.text
            }
            val extractedHref = extractInstallLinkHref(pageResult.text, pageResult.finalUrl.toHttpUrlOrNull())
            if (!extractedHref.isNullOrBlank()) {
                val scriptResponse = fetchText(extractedHref)
                return scriptResponse.finalUrl to scriptResponse.text
            }
        }

        val fallbackResponse = fetchText(fallbackUrl)
        return fallbackResponse.finalUrl to fallbackResponse.text
    }

    private fun extractInstallLinkHref(html: String, baseUrl: HttpUrl?): String? {
        for (tagMatch in anchorTagRegex.findAll(html)) {
            val attrs = tagMatch.groupValues[1]
            val classAttr = classAttrRegex.find(attrs)?.groupValues?.get(1) ?: continue
            val classes = classAttr.split(Regex("\\s+"))
            if ("install-link" !in classes) continue

            val rawHref = hrefAttrRegex.find(attrs)?.groupValues?.get(1)?.trim().orEmpty()
            if (rawHref.isEmpty()) continue
            val unescaped = rawHref.replace("&amp;", "&")
            return baseUrl?.resolve(unescaped)?.toString() ?: unescaped
        }
        return null
    }

    private suspend fun fetchAllResources(metadata: UserscriptMetadata): List<CachedUserscriptResource> =
        coroutineScope {
            val baseUrl = metadata.downloadUrl?.toHttpUrlOrNull()

            val requireJobs = metadata.requires.distinct().map { rawUrl ->
                async(Dispatchers.IO) {
                    val resolved = resolveResourceUrl(rawUrl, baseUrl)
                    val fetched = fetchText(resolved)
                    CachedUserscriptResource(
                        scriptId = metadata.id,
                        name = rawUrl,
                        url = rawUrl,
                        kind = CachedUserscriptResource.KIND_REQUIRE,
                        contentText = fetched.text,
                        dataUri = null,
                    )
                }
            }

            val resourceJobs = metadata.resources.map { spec ->
                async(Dispatchers.IO) {
                    if (spec.url.startsWith("data:", ignoreCase = true)) {
                        CachedUserscriptResource(
                            scriptId = metadata.id,
                            name = spec.name,
                            url = spec.url,
                            kind = CachedUserscriptResource.KIND_RESOURCE,
                            contentText = decodeTextFromDataUri(spec.url),
                            dataUri = spec.url,
                        )
                    } else {
                        val resolved = resolveResourceUrl(spec.url, baseUrl)
                        val fetched = fetchBytes(resolved)
                        val cleanMime = fetched.mimeType.substringBefore(';').trim()
                            .ifEmpty { "application/octet-stream" }
                        val base64 = Base64.getEncoder().encodeToString(fetched.bytes)
                        val dataUri = "data:$cleanMime;base64,$base64"
                        val contentText = if (isTextMime(cleanMime)) {
                            fetched.bytes.toString(fetched.charset)
                        } else {
                            null
                        }
                        CachedUserscriptResource(
                            scriptId = metadata.id,
                            name = spec.name,
                            url = spec.url,
                            kind = CachedUserscriptResource.KIND_RESOURCE,
                            contentText = contentText,
                            dataUri = dataUri,
                        )
                    }
                }
            }

            requireJobs.awaitAll() + resourceJobs.awaitAll()
        }

    private fun resolveResourceUrl(rawUrl: String, baseUrl: HttpUrl?): String {
        val trimmed = rawUrl.trim()
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true) ||
            trimmed.startsWith("data:", ignoreCase = true)
        ) {
            return trimmed
        }
        return baseUrl?.resolve(trimmed)?.toString() ?: trimmed
    }

    private data class TextFetchResult(
        val finalUrl: String,
        val text: String,
        val contentType: String,
    )

    private data class BytesFetchResult(
        val bytes: ByteArray,
        val mimeType: String,
        val charset: Charset,
    )

    private suspend fun fetchText(url: String): TextFetchResult = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} fetching $url")
            }
            val body = response.body ?: throw IOException("Empty response body from $url")
            val contentType = response.header("Content-Type").orEmpty()
            TextFetchResult(
                finalUrl = response.request.url.toString(),
                text = body.string(),
                contentType = contentType,
            )
        }
    }

    private suspend fun fetchBytes(url: String): BytesFetchResult = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .get()
            .build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} fetching $url")
            }
            val body = response.body ?: throw IOException("Empty response body from $url")
            val mediaType = body.contentType()
            val mime = mediaType?.let { "${it.type}/${it.subtype}" } ?: "application/octet-stream"
            val charset = mediaType?.charset(Charsets.UTF_8) ?: Charsets.UTF_8
            BytesFetchResult(
                bytes = body.bytes(),
                mimeType = mime,
                charset = charset,
            )
        }
    }

    private fun isTextMime(mime: String): Boolean {
        val lower = mime.lowercase()
        return lower.startsWith("text/") ||
            lower == "application/json" ||
            lower == "application/javascript" ||
            lower == "application/x-javascript" ||
            lower == "application/ecmascript" ||
            lower == "application/xml" ||
            lower == "application/xhtml+xml" ||
            lower == "image/svg+xml" ||
            lower.endsWith("+json") ||
            lower.endsWith("+xml")
    }

    private fun decodeTextFromDataUri(dataUri: String): String? {
        val commaIdx = dataUri.indexOf(',')
        if (commaIdx < 5) return null
        val header = dataUri.substring(5, commaIdx)
        val payload = dataUri.substring(commaIdx + 1)
        val mime = header.substringBefore(';').ifEmpty { "text/plain" }
        if (!isTextMime(mime)) return null
        return if (header.endsWith(";base64", ignoreCase = true)) {
            runCatching {
                String(Base64.getDecoder().decode(payload), Charsets.UTF_8)
            }.getOrNull()
        } else {
            runCatching {
                java.net.URLDecoder.decode(payload.replace("+", "%2B"), Charsets.UTF_8.name())
            }.getOrNull()
        }
    }

    private fun stripHeaderBlock(source: String): String {
        val normalized = source.replace("\r\n", "\n")
        val endMarker = "// ==/UserScript=="
        val idx = normalized.indexOf(endMarker)
        return if (idx >= 0) normalized.substring(idx + endMarker.length).trim() else normalized.trim()
    }

    private companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 15; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Yuuka/1.0 Safari/537.36"
    }
}
