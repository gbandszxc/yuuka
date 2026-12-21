package com.github.gbandszxc.yuuka.browser

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.Base64
import android.webkit.MimeTypeMap
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.io.OutputStream
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.Locale

internal class DownloadDirectoryUnavailable(cause: Exception) : IOException(cause)

class MediaStoreSaver(
    private val context: Context,
) {
    suspend fun save(
        filename: String,
        mimeType: String?,
        directoryUri: String,
        onCreated: suspend (Uri) -> Unit = {},
        keepPartial: () -> Boolean = { false },
        write: suspend (OutputStream) -> Long,
    ): Result<SavedMediaFile> = runCatching {
        val (name, mime) = resolveFilenameAndMime(filename, mimeType)
        val resolver = context.contentResolver
        val uri = if (directoryUri.isBlank()) {
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                put(MediaStore.MediaColumns.MIME_TYPE, mime)
                put(MediaStore.MediaColumns.RELATIVE_PATH, YUUKA_RELATIVE_PATH)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        } else {
            try {
                val tree = Uri.parse(directoryUri)
                val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                DocumentsContract.createDocument(resolver, parent, mime, name)
                    ?: throw IOException("Cannot create document")
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                throw DownloadDirectoryUnavailable(error)
            }
        } ?: throw IOException("Cannot create download")

        try {
            onCreated(uri)
            val size = resolver.openOutputStream(uri)?.use { output -> write(output) }
                ?: throw IOException("Cannot open download")
            finish(uri, name, size, mime)
        } catch (error: Throwable) {
            if (error is RangeRejected || !keepPartial()) runCatching { delete(uri) }
            throw error
        }
    }.onFailure { if (it is CancellationException) throw it }

    suspend fun resume(
        uri: Uri,
        filename: String,
        mimeType: String,
        write: suspend (OutputStream) -> Long,
    ): SavedMediaFile {
        val output = try {
            context.contentResolver.openOutputStream(uri, "rw") ?: throw RangeRejected()
        } catch (_: java.io.FileNotFoundException) {
            throw RangeRejected()
        } catch (_: SecurityException) {
            throw RangeRejected()
        }
        val size = output.use { write(it) }
        return finish(uri, filename, size, mimeType)
    }

    private suspend fun finish(uri: Uri, name: String, size: Long, mime: String): SavedMediaFile {
        currentCoroutineContext().ensureActive()
        if (uri.authority == MediaStore.AUTHORITY) {
            val publish = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            if (context.contentResolver.update(uri, publish, null, null) != 1) throw IOException("Cannot publish download")
        }
        return SavedMediaFile(uri, queryDisplayName(uri) ?: name, size, mime)
    }

    fun delete(uri: Uri) {
        if (DocumentsContract.isDocumentUri(context, uri)) {
            DocumentsContract.deleteDocument(context.contentResolver, uri)
        } else {
            context.contentResolver.delete(uri, null, null)
        }
    }

    suspend fun saveBytes(
        bytes: ByteArray,
        filename: String,
        mimeType: String?,
        directoryUri: String,
    ): Result<SavedMediaFile> = save(filename, mimeType, directoryUri) { output ->
        output.write(bytes)
        bytes.size.toLong()
    }

    suspend fun saveBase64(
        base64Data: String,
        filename: String,
        mimeType: String?,
        directoryUri: String,
    ): Result<SavedMediaFile> {
        val decoded = decodeBase64OrDataUri(base64Data, mimeType)
            ?: return Result.failure(IllegalArgumentException("Invalid base64 payload"))
        return saveBytes(decoded.bytes, filename, decoded.mimeType, directoryUri)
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
        private val ILLEGAL_FILENAME_CHARS = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F]")

        private val EXTENSION_TO_MIME = mapOf(
            "user.js" to "text/javascript",
            "js" to "text/javascript",
            "mjs" to "text/javascript",
            "webp" to "image/webp",
            "avif" to "image/avif",
            "m3u8" to "application/vnd.apple.mpegurl",
            "mpd" to "application/dash+xml",
            "apk" to "application/vnd.android.package-archive",
            "apks" to "application/zip",
            "apkm" to "application/zip",
            "xapk" to "application/zip",
        )

        private val MIME_TO_EXTENSION = mapOf(
            "image/jpeg" to "jpg",
            "image/webp" to "webp",
            "image/avif" to "avif",
            "application/vnd.apple.mpegurl" to "m3u8",
            "application/x-mpegurl" to "m3u8",
            "application/dash+xml" to "mpd",
            "text/javascript" to "js",
            "application/javascript" to "js",
            "application/vnd.android.package-archive" to "apk",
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
                ?: MimeTypeMap.getSingleton()?.getMimeTypeFromExtension(lower)
        }

        private fun inferExtensionFromMime(mime: String): String? {
            val lower = mime.lowercase(Locale.US)
            return MIME_TO_EXTENSION[lower]
                ?: MimeTypeMap.getSingleton()?.getExtensionFromMimeType(lower)
        }

        private fun normalizeMimeType(rawMime: String?): String? {
            val cleaned = rawMime?.substringBefore(';')?.trim()?.lowercase(Locale.US)
            return cleaned?.takeIf { it.isNotEmpty() && '/' in it }
        }

        private fun isGenericMime(mime: String): Boolean =
            mime == "application/octet-stream" || mime == "binary/octet-stream"
    }
}
