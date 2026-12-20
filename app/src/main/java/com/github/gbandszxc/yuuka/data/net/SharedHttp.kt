package com.github.gbandszxc.yuuka.data.net

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.security.MessageDigest
import okhttp3.OkHttpClient
import okhttp3.Response

internal object SharedHttp {
    val client: OkHttpClient by lazy { OkHttpClient() }

    fun readBytesCapped(stream: InputStream, maxBytes: Long): ByteArray {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0L
        while (true) {
            val read = stream.read(buffer)
            if (read < 0) break
            total += read
            if (total > maxBytes) throw MaxBytesExceededException(maxBytes)
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    fun Response.readBodyBytesCapped(maxBytes: Long): ByteArray {
        val body = body ?: return ByteArray(0)
        val contentLength = body.contentLength()
        if (contentLength > maxBytes) throw MaxBytesExceededException(maxBytes)
        return body.byteStream().use { readBytesCapped(it, maxBytes) }
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHex()

    fun ByteArray.toHex(): String = joinToString("") { "%02x".format(it) }
}

internal class MaxBytesExceededException(val limit: Long) :
    java.io.IOException("Response exceeded limit of $limit bytes")
