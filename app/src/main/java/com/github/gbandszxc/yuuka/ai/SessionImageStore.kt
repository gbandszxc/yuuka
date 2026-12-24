package com.github.gbandszxc.yuuka.ai

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class SessionImageStore(private val rootDir: File) {
    private val safeCharsRegex = Regex("[^a-zA-Z0-9_-]")

    fun clearAll() {
        val canonicalRoot = rootDir.canonicalFile
        if (!canonicalRoot.exists()) return
        canonicalRoot.listFiles()?.forEach { child ->
            runCatching { child.deleteRecursively() }
        }
    }

    fun clearSession(sessionKey: String) {
        val dir = resolveSessionDir(sessionKey, create = false) ?: return
        if (dir.exists()) {
            runCatching { dir.deleteRecursively() }
        }
    }

    fun clearSessions(sessionKeys: Collection<String>) {
        for (key in sessionKeys) {
            clearSession(key)
        }
    }

    fun deleteImage(attachment: AgentImageAttachment) {
        val canonicalRoot = rootDir.canonicalFile
        val file = runCatching { File(attachment.filePath).canonicalFile }.getOrNull() ?: return
        if (file.path.startsWith(canonicalRoot.path + File.separator) && file.exists()) {
            runCatching { file.delete() }
        }
    }

    suspend fun saveBitmap(
        sessionKey: String,
        bitmap: Bitmap,
        source: AgentImageSource,
        label: String = "",
        sourceUrl: String = "",
        maxEdge: Int = MAX_EDGE_PX,
    ): AgentImageAttachment = withContext(Dispatchers.IO) {
        val safeEdge = maxEdge.coerceIn(64, MAX_EDGE_PX)
        val scaled = scaleDownIfNeeded(bitmap, safeEdge)
        val ownedScaled = scaled !== bitmap
        try {
            val encodeResult = encodeBitmapBounded(scaled)
            val id = newImageId()
            val dir = requireNotNull(resolveSessionDir(sessionKey, create = true)) {
                "Invalid session key"
            }
            val ext = if (encodeResult.mimeType == MIME_PNG) "png" else "jpg"
            val target = File(dir, "$id.$ext")
            target.writeBytes(encodeResult.bytes)
            pruneSessionFiles(dir)
            AgentImageAttachment(
                id = id,
                filePath = target.absolutePath,
                mimeType = encodeResult.mimeType,
                width = scaled.width,
                height = scaled.height,
                byteSize = encodeResult.bytes.size.toLong(),
                source = source,
                label = label.trim().take(120),
                sourceUrl = sourceUrl.trim().take(500),
            )
        } finally {
            if (ownedScaled && !scaled.isRecycled) {
                scaled.recycle()
            }
        }
    }

    suspend fun saveEncodedBytes(
        sessionKey: String,
        bytes: ByteArray,
        source: AgentImageSource,
        label: String = "",
        sourceUrl: String = "",
        maxEdge: Int = MAX_EDGE_PX,
    ): AgentImageAttachment = withContext(Dispatchers.IO) {
        require(bytes.isNotEmpty() && bytes.size <= MAX_INPUT_BYTES) {
            "Image size out of supported range"
        }
        val safeEdge = maxEdge.coerceIn(64, MAX_EDGE_PX)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
            "Unable to decode image"
        }
        var sample = 1
        while (bounds.outWidth / sample > safeEdge * 2 || bounds.outHeight / sample > safeEdge * 2) {
            sample *= 2
        }
        val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
        val decoded = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, decodeOpts)
            ?: error("Unable to decode image")
        try {
            saveBitmap(
                sessionKey = sessionKey,
                bitmap = decoded,
                source = source,
                label = label,
                sourceUrl = sourceUrl,
                maxEdge = safeEdge,
            )
        } finally {
            if (!decoded.isRecycled) {
                decoded.recycle()
            }
        }
    }

    internal fun saveBytesDirect(
        sessionKey: String,
        bytes: ByteArray,
        mimeType: String,
        width: Int,
        height: Int,
        source: AgentImageSource,
        label: String = "",
        sourceUrl: String = "",
    ): AgentImageAttachment {
        require(bytes.isNotEmpty() && bytes.size <= MAX_FILE_BYTES) {
            "Image exceeds byte limit"
        }
        val id = newImageId()
        val dir = requireNotNull(resolveSessionDir(sessionKey, create = true)) {
            "Invalid session key"
        }
        val ext = when {
            mimeType.equals(MIME_PNG, ignoreCase = true) -> "png"
            mimeType.equals("image/webp", ignoreCase = true) -> "webp"
            else -> "jpg"
        }
        val target = File(dir, "$id.$ext")
        target.writeBytes(bytes)
        pruneSessionFiles(dir)
        return AgentImageAttachment(
            id = id,
            filePath = target.absolutePath,
            mimeType = mimeType,
            width = width,
            height = height,
            byteSize = bytes.size.toLong(),
            source = source,
            label = label.trim().take(120),
            sourceUrl = sourceUrl.trim().take(500),
        )
    }

    fun encodeBase64(attachment: AgentImageAttachment): String? {
        val canonicalRoot = rootDir.canonicalFile
        val file = runCatching { File(attachment.filePath).canonicalFile }.getOrNull() ?: return null
        if (!file.path.startsWith(canonicalRoot.path + File.separator)) return null
        if (!file.isFile || file.length() <= 0L || file.length() > MAX_FILE_BYTES) return null
        return runCatching { Base64.getEncoder().encodeToString(file.readBytes()) }.getOrNull()
    }

    internal fun sessionDirectory(sessionKey: String): File? = resolveSessionDir(sessionKey, create = false)

    private fun resolveSessionDir(sessionKey: String, create: Boolean): File? {
        val sanitized = sessionKey.trim().replace(safeCharsRegex, "_")
        if (sanitized.isEmpty()) return null
        val canonicalRoot = rootDir.canonicalFile
        if (create && !canonicalRoot.exists()) {
            canonicalRoot.mkdirs()
        }
        val candidate = File(canonicalRoot, sanitized).canonicalFile
        if (candidate.parentFile != canonicalRoot) return null
        if (create && !candidate.exists()) {
            candidate.mkdirs()
        }
        return candidate
    }

    private fun pruneSessionFiles(dir: File) {
        val files = dir.listFiles()?.filter { it.isFile }.orEmpty()
        if (files.size <= MAX_IMAGES_PER_SESSION) return
        val toRemove = files.sortedBy { it.lastModified() }.take(files.size - MAX_IMAGES_PER_SESSION)
        toRemove.forEach { runCatching { it.delete() } }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxEdge: Int): Bitmap {
        val maxSide = maxOf(bitmap.width, bitmap.height)
        if (maxSide <= maxEdge) return bitmap
        val scale = maxEdge.toFloat() / maxSide.toFloat()
        val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
        val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }

    private data class EncodedImage(val bytes: ByteArray, val mimeType: String)

    private fun encodeBitmapBounded(bitmap: Bitmap): EncodedImage {
        val out = ByteArrayOutputStream()
        if (bitmap.hasAlpha()) {
            out.reset()
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            if (out.size() <= MAX_PNG_BYTES) {
                return EncodedImage(out.toByteArray(), MIME_PNG)
            }
        }
        val opaque = if (bitmap.hasAlpha()) {
            Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also { copy ->
                val canvas = Canvas(copy)
                canvas.drawColor(Color.WHITE)
                canvas.drawBitmap(bitmap, 0f, 0f, null)
            }
        } else {
            bitmap
        }
        try {
            val qualities = intArrayOf(85, 72, 58)
            var lastBytes = ByteArray(0)
            for (q in qualities) {
                out.reset()
                opaque.compress(Bitmap.CompressFormat.JPEG, q, out)
                lastBytes = out.toByteArray()
                if (lastBytes.size <= MAX_FILE_BYTES) {
                    return EncodedImage(lastBytes, MIME_JPEG)
                }
            }
            return EncodedImage(lastBytes, MIME_JPEG)
        } finally {
            if (opaque !== bitmap && !opaque.isRecycled) {
                opaque.recycle()
            }
        }
    }

    private fun newImageId(): String = "img_${UUID.randomUUID().toString().replace("-", "").take(16)}"

    companion object {
        const val MAX_EDGE_PX = 1280
        const val MAX_FILE_BYTES = 2 * 1024 * 1024
        const val MAX_IMAGES_PER_SESSION = 24
        private const val MAX_PNG_BYTES = 3 * 1024 * 1024 / 2
        private const val MAX_INPUT_BYTES = 16 * 1024 * 1024
        const val MIME_PNG = "image/png"
        const val MIME_JPEG = "image/jpeg"
    }
}
