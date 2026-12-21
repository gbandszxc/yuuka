package com.github.gbandszxc.yuuka.browser

import com.github.gbandszxc.yuuka.data.repository.DownloadSettings
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.ProtocolException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

internal class HttpDownload(private val client: OkHttpClient) {
    private val connections = Semaphore(DownloadSettings.threadRange.last)

    suspend fun <T> execute(
        request: Request,
        settings: DownloadSettings,
        onProgress: (Long) -> Unit,
        save: suspend (Response, suspend (OutputStream) -> Long) -> T,
    ): T = withContext(Dispatchers.IO) {
        connections.withPermit {
            suspend fun attempt(parallel: Boolean): T = withResponse(request) { response ->
                if (!response.isSuccessful || (response.code == 206 && request.header("Range") == null)) {
                    throw IOException("HTTP ${response.code}")
                }
                val size = response.body?.contentLength() ?: throw IOException("Empty response")
                val count = if (parallel) settings.segmentCount(size) else 1
                save(response) { output -> writeBody(response, output, size, count, onProgress) }
            }
            try {
                attempt(settings.threads > 1)
            } catch (_: RangeRejected) {
                currentCoroutineContext().ensureActive()
                attempt(false)
            }
        }
    }

    private suspend fun writeBody(
        response: Response,
        output: OutputStream,
        size: Long,
        count: Int,
        onProgress: (Long) -> Unit,
    ): Long {
        val channel = (output as? FileOutputStream)?.channel
        val validator = response.rangeValidator()
        if (count > 1 && validator != null && channel != null && channel.seekable()) {
            withConnections(count) { available ->
                if (available > 1) {
                    try {
                        copyRanges(response, validator, size, available, channel, onProgress)
                    } catch (_: ProtocolException) {
                        throw RangeRejected()
                    }
                    return size
                }
            }
        }
        return response.body!!.byteStream().copySequentially(output, size, onProgress)
    }

    private suspend inline fun <T> withConnections(limit: Int, block: (Int) -> T): T {
        var count = 1
        while (count < limit && connections.tryAcquire()) count++
        return try {
            block(count)
        } finally {
            repeat(count - 1) { connections.release() }
        }
    }

    private suspend fun <T> withResponse(request: Request, block: suspend (Response) -> T): T = coroutineScope {
        val call = client.newCall(request)
        val scope = this
        val cancellation = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                awaitCancellation()
            } finally {
                if (!scope.isActive) call.cancel()
            }
        }
        try {
            ensureActive()
            call.execute().use { block(it) }
        } catch (error: IOException) {
            ensureActive()
            throw error
        } finally {
            cancellation.cancel()
        }
    }

    private suspend fun copyRanges(
        first: Response,
        validator: String,
        size: Long,
        count: Int,
        channel: FileChannel,
        onProgress: (Long) -> Unit,
    ) = coroutineScope {
        val step = size / count
        var total = 0L
        val progressLock = Any()
        fun report(bytes: Int) = synchronized(progressLock) {
            total += bytes
            onProgress(total)
        }
        for (index in 1 until count) {
            val start = index * step
            val end = if (index == count - 1) size - 1 else start + step - 1
            launch {
                val request = first.request.newBuilder()
                    .header("Accept-Encoding", "identity")
                    .header("Range", "bytes=$start-$end")
                    .header("If-Range", validator)
                    .build()
                withResponse(request) { part ->
                    val body = part.body ?: throw RangeRejected()
                    if (part.code != 206 || part.request.url != first.request.url ||
                        part.header("Content-Range") != "bytes $start-$end/$size" ||
                        part.header("Content-Encoding")?.equals("identity", true) == false ||
                        part.header("ETag")?.let { it != first.header("ETag") } == true ||
                        part.header("Last-Modified")?.let { it != first.header("Last-Modified") } == true ||
                        body.contentLength().let { it >= 0 && it != end - start + 1 }
                    ) throw RangeRejected()
                    val input = body.byteStream()
                    input.copyRange(channel, start, end + 1, ::report)
                    if (input.read() != -1) throw RangeRejected()
                }
            }
        }
        first.body!!.byteStream().use { it.copyRange(channel, 0, step, ::report) }
    }

    private class RangeRejected : IOException()

    private suspend fun InputStream.copyRange(
        channel: FileChannel,
        start: Long,
        limit: Long,
        report: (Int) -> Unit,
    ) {
        val buffer = ByteBuffer.allocate(BUFFER_SIZE)
        var offset = start
        while (offset < limit) {
            currentCoroutineContext().ensureActive()
            val read = read(buffer.array(), 0, minOf(limit - offset, BUFFER_SIZE.toLong()).toInt())
            if (read < 0) throw RangeRejected()
            buffer.clear().limit(read)
            while (buffer.hasRemaining()) {
                val written = channel.write(buffer, offset)
                if (written <= 0) throw IOException("Cannot write download")
                offset += written
            }
            report(read)
        }
    }

    private suspend fun InputStream.copySequentially(
        output: OutputStream,
        size: Long,
        onProgress: (Long) -> Unit,
    ): Long {
        val bytes = ByteArray(BUFFER_SIZE)
        var total = 0L
        while (true) {
            currentCoroutineContext().ensureActive()
            val read = read(bytes)
            if (read < 0) break
            output.write(bytes, 0, read)
            total += read
            onProgress(total)
        }
        if (size >= 0 && total != size) throw IOException("Incomplete download")
        return total
    }

    private fun Response.rangeValidator(): String? {
        if (code != 200 || request.header("Range") != null || request.header("If-Range") != null ||
            header("Accept-Ranges")?.equals("bytes", true) != true ||
            header("Content-Encoding")?.equals("identity", true) == false
        ) return null
        return header("ETag")?.takeIf { it.startsWith('"') && it.endsWith('"') }
            ?: header("Last-Modified")?.takeIf { it.isNotBlank() }
    }

    private fun FileChannel.seekable() = try {
        position(0)
        true
    } catch (_: IOException) {
        false
    }

    private fun DownloadSettings.segmentCount(size: Long): Int {
        val minBytes = minSegmentMiB.coerceAtLeast(1) * 1024L * 1024L
        return (size / minBytes).coerceIn(1L, threads.coerceIn(DownloadSettings.threadRange).toLong()).toInt()
    }

    private companion object {
        const val BUFFER_SIZE = 64 * 1024
    }
}
