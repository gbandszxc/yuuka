package com.github.gbandszxc.yuuka.browser

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CancellationException
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

class MediaStoreSaver(
    private val context: Context,
) {
    fun saveFromStream(
        inputStream: InputStream,
        filename: String,
        mimeType: String? = null,
        onBytesWritten: ((Long) -> Unit)? = null,
    ): Result<SavedMediaFile> {
        val (resolvedName, resolvedMime) = resolveFilenameAndMime(filename, mimeType)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, resolvedName)
            put(MediaStore.MediaColumns.MIME_TYPE, resolvedMime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, YUUKA_RELATIVE_PATH)
            // MediaStore requires IS_PENDING=1 during streaming so media scanners ignore incomplete files.
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }

        val itemUri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: return Result.failure(IOException("Failed to create MediaStore download entry"))

        var bytesWritten = 0L
        try {
            resolver.openOutputStream(itemUri)?.use { out ->
                val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                while (true) {
                    val read = inputStream.read(buffer)
                    if (read < 0) break
                    if (read > 0) {
                        out.write(buffer, 0, read)
                        bytesWritten += read
                        onBytesWritten?.invoke(bytesWritten)
                    }
                }
                out.flush()
            } ?: throw IOException("Unable to open MediaStore output stream")

            val clearPending = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
            }
            resolver.update(itemUri, clearPending, null, null)

            val actualName = queryDisplayName(itemUri) ?: resolvedName
            return Result.success(
                SavedMediaFile(
                    uri = itemUri,
                    displayName = actualName,
                    sizeBytes = bytesWritten,
                    mimeType = resolvedMime,
                ),
            )
        } catch (ce: CancellationException) {
            runCatching { resolver.delete(itemUri, null, null) }
            throw ce
        } catch (t: Throwable) {
            runCatching { resolver.delete(itemUri, null, null) }
            return Result.failure(t)
        }
    }

    fun saveBytes(
        bytes: ByteArray,
        filename: String,
        mimeType: String? = null,
    ): Result<SavedMediaFile> = ByteArrayInputStream(bytes).use { stream ->
        saveFromStream(stream, filename, mimeType)
    }

    fun saveBase64(
        base64Data: String,
        filename: String,
        mimeType: String? = null,
    ): Result<SavedMediaFile> {
        val decoded = decodeBase64OrDataUri(base64Data, mimeType)
            ?: return Result.failure(IllegalArgumentException("Invalid base64 payload"))
        return saveBytes(decoded.bytes, filename, decoded.mimeType)
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.MediaColumns.DISPLAY_NAME),
            null,
            null,
            null,
        )?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    data class DecodedPayload(
        val bytes: ByteArray,
        val mimeType: String?,
    )

    companion object {
        val YUUKA_RELATIVE_PATH: String = "${Environment.DIRECTORY_DOWNLOADS}/Yuuka"
        private const val DEFAULT_BUFFER_SIZE = 16 * 1024
        private val ILLEGAL_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")

        private val EXTENSION_TO_MIME = mapOf(
            "user.js" to "text/javascript",
            "js" to "text/javascript",
            "mjs" to "text/javascript",
            "json" to "application/json",
            "jpg" to "image/jpeg",
            "jpeg" to "image/jpeg",
            "png" to "image/png",
            "gif" to "image/gif",
            "webp" to "image/webp",
            "avif" to "image/avif",
            "svg" to "image/svg+xml",
            "mp4" to "video/mp4",
            "webm" to "video/webm",
            "mov" to "video/quicktime",
            "m3u8" to "application/vnd.apple.mpegurl",
            "mpd" to "application/dash+xml",
            "mp3" to "audio/mpeg",
            "m4a" to "audio/mp4",
            "aac" to "audio/aac",
            "flac" to "audio/flac",
            "pdf" to "application/pdf",
            "zip" to "application/zip",
            "apk" to "application/vnd.android.package-archive",
            "apks" to "application/zip",
            "apkm" to "application/zip",
            "xapk" to "application/zip",
            "txt" to "text/plain",
            "html" to "text/html",
            "htm" to "text/html",
        )

        private val MIME_TO_EXTENSION = mapOf(
            "image/jpeg" to "jpg",
            "image/png" to "png",
            "image/gif" to "gif",
            "image/webp" to "webp",
            "image/avif" to "avif",
            "image/svg+xml" to "svg",
            "video/mp4" to "mp4",
            "video/webm" to "webm",
            "video/quicktime" to "mov",
            "application/vnd.apple.mpegurl" to "m3u8",
            "application/x-mpegurl" to "m3u8",
            "application/dash+xml" to "mpd",
            "audio/mpeg" to "mp3",
            "audio/mp4" to "m4a",
            "audio/aac" to "aac",
            "audio/flac" to "flac",
            "text/javascript" to "js",
            "application/javascript" to "js",
            "application/json" to "json",
            "application/pdf" to "pdf",
            "application/zip" to "zip",
            "application/vnd.android.package-archive" to "apk",
            "text/plain" to "txt",
            "text/html" to "html",
        )

        fun decodeBase64OrDataUri(input: String, fallbackMime: String? = null): DecodedPayload? {
            val trimmed = input.trim()
            if (trimmed.isEmpty()) return null
            if (trimmed.startsWith("data:", ignoreCase = true)) {
                val commaIdx = trimmed.indexOf(',')
                if (commaIdx < 0) return null
                val meta = trimmed.substring(5, commaIdx)
                val dataPart = trimmed.substring(commaIdx + 1)
                val tokens = meta.split(';')
                val dataMime = tokens.firstOrNull()?.trim()?.takeIf { '/' in it } ?: fallbackMime
                val isBase64 = tokens.any { it.equals("base64", ignoreCase = true) }
                val bytes = if (isBase64) {
                    decodeRawBase64(dataPart) ?: return null
                } else {
                    URLDecoder.decode(dataPart, StandardCharsets.UTF_8).toByteArray(StandardCharsets.UTF_8)
                }
                return DecodedPayload(bytes, dataMime)
            }
            val bytes = decodeRawBase64(trimmed) ?: return null
            return DecodedPayload(bytes, fallbackMime)
        }

        private fun decodeRawBase64(raw: String): ByteArray? = runCatching {
            val needsUrlFix = raw.indexOf('-') >= 0 || raw.indexOf('_') >= 0
            val input = if (!needsUrlFix) {
                raw
            } else {
                buildString(raw.length) {
                    for (c in raw) {
                        append(when (c) {
                            '-' -> '+'
                            '_' -> '/'
                            else -> c
                        })
                    }
                }
            }
            Base64.decode(input, Base64.DEFAULT)
        }.getOrNull()

        fun sanitizeFilename(rawName: String): String {
            val withoutQuery = rawName
                .substringBefore('?')
                .substringBefore('#')
                .substringAfterLast('/')
                .substringAfterLast('\\')
                .trim()
            val cleaned = withoutQuery
                .replace(ILLEGAL_FILENAME_CHARS, "_")
                .trim(' ', '.')
            val nonEmpty = cleaned.ifBlank { "download_${System.currentTimeMillis()}" }
            if (nonEmpty.length <= 180) return nonEmpty
            val ext = extractExtension(nonEmpty)
            return if (ext != null && ext.length < 16) {
                val stem = nonEmpty.dropLast(ext.length + 1).take(160)
                "$stem.$ext"
            } else {
                nonEmpty.take(180)
            }
        }

        fun resolveFilenameAndMime(rawFilename: String, rawMimeType: String?): Pair<String, String> {
            val sanitized = sanitizeFilename(rawFilename)
            val normalizedInputMime = normalizeMimeType(rawMimeType)
            val fileExt = extractExtension(sanitized)
            val inferredMimeFromExt = fileExt?.let { inferMimeFromExtension(it) }

            val resolvedMime = when {
                normalizedInputMime != null && !isGenericMime(normalizedInputMime) -> normalizedInputMime
                inferredMimeFromExt != null -> inferredMimeFromExt
                normalizedInputMime != null -> normalizedInputMime
                else -> "application/octet-stream"
            }

            val finalName = if (fileExt == null && !isGenericMime(resolvedMime)) {
                val ext = inferExtensionFromMime(resolvedMime)
                if (ext != null) "$sanitized.$ext" else sanitized
            } else {
                sanitized
            }

            return finalName to resolvedMime
        }

        private fun extractExtension(filename: String): String? {
            if (filename.endsWith(".user.js", ignoreCase = true)) return "user.js"
            val lastDot = filename.lastIndexOf('.')
            if (lastDot <= 0 || lastDot >= filename.length - 1) return null
            val ext = filename.substring(lastDot + 1).lowercase(Locale.US)
            return ext.takeIf { it.length in 1..12 && it.all(Char::isLetterOrDigit) }
        }

        private fun inferMimeFromExtension(ext: String): String? {
            val lower = ext.lowercase(Locale.US)
            return EXTENSION_TO_MIME[lower]
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(lower)
        }

        private fun inferExtensionFromMime(mime: String): String? {
            val lower = mime.lowercase(Locale.US)
            return MIME_TO_EXTENSION[lower]
                ?: MimeTypeMap.getSingleton().getExtensionFromMimeType(lower)
        }

        private fun normalizeMimeType(rawMime: String?): String? {
            val cleaned = rawMime?.substringBefore(';')?.trim()?.lowercase(Locale.US)
            return cleaned?.takeIf { it.isNotEmpty() && '/' in it }
        }

        private fun isGenericMime(mime: String): Boolean =
            mime == "application/octet-stream" || mime == "binary/octet-stream"
    }
}
