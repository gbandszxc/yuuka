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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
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
        onRanges: suspend (DownloadRanges) -> Unit = {},
        save: suspend (Response, suspend (OutputStream) -> Long) -> T,
    ): T = withContext(Dispatchers.IO) {
        connections.withPermit {
            suspend fun attempt(parallel: Boolean): T = withResponse(request) { response ->
                if (!response.isSuccessful || (response.code == 206 && request.header("Range") == null)) {
                    throw IOException("HTTP ${response.code}")
                }
                val size = response.body?.contentLength() ?: throw IOException("Empty response")
                val count = if (parallel) settings.segmentCount(size) else 1
                save(response) { output ->
                    val channel = (output as? FileOutputStream)?.channel
                    val validator = response.rangeValidator()
                    if (!parallel || size <= 0 || validator == null || channel == null || !channel.seekable()) {
                        response.body!!.byteStream().copySequentially(output, size, onProgress)
                    } else {
                        withConnections(count) { available ->
                            val initial = DownloadRanges(response.request.url.toString(), validator, size, List(available) { 0L })
                            onRanges(initial)
                            transfer(response.request, initial, channel, available, response, onRanges, onProgress)
                        }
                    }
                }
            }
            try {
                attempt(true)
            } catch (_: RangeRejected) {
                currentCoroutineContext().ensureActive()
                attempt(false)
            }
        }
    }

    suspend fun resume(
        request: Request,
        settings: DownloadSettings,
        ranges: DownloadRanges,
        output: OutputStream,
        onRanges: suspend (DownloadRanges) -> Unit,
        onProgress: (Long) -> Unit,
    ): Long = withContext(Dispatchers.IO) {
        val channel = (output as? FileOutputStream)?.channel ?: throw RangeRejected()
        if (!channel.seekable() || channel.size() !in ranges.fileExtent..ranges.size) throw RangeRejected()
        val limit = minOf(settings.threads, ranges.written.size)
        connections.withPermit {
            withConnections(limit) { available ->
                transfer(request, ranges, channel, available, null, onRanges, onProgress)
            }
        }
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

    private suspend fun transfer(
        request: Request,
        initial: DownloadRanges,
        channel: FileChannel,
        workers: Int,
        first: Response?,
        onRanges: suspend (DownloadRanges) -> Unit,
        onProgress: (Long) -> Unit,
    ): Long = coroutineScope {
        var ranges = initial
        val lock = Mutex()
        suspend fun report(index: Int, bytes: Int) {
            lock.withLock {
                ranges = ranges.advance(index, bytes)
                onRanges(ranges)
                onProgress(ranges.downloaded)
            }
        }
        val remaining = initial.written.indices.filter { initial.next(it) < initial.limit(it) }
        repeat(minOf(workers, remaining.size)) { worker ->
            launch {
                for (position in worker until remaining.size step workers) {
                    val index = remaining[position]
                    val start = initial.next(index)
                    val limit = initial.limit(index)
                    try {
                        if (first != null && index == 0) {
                            first.body!!.byteStream().use { input ->
                                input.copyRange(channel, start, limit) { report(index, it) }
                            }
                        } else {
                            val partRequest = request.newBuilder()
                                .header("Accept-Encoding", "identity")
                                .header("Range", "bytes=$start-${limit - 1}")
                                .header("If-Range", initial.validator)
                                .build()
                            withResponse(partRequest) { part ->
                                part.validateRange(initial, start, limit)
                                val input = part.body!!.byteStream()
                                input.copyRange(channel, start, limit) { report(index, it) }
                                if (input.read() != -1) throw RangeRejected()
                            }
                        }
                    } catch (_: ProtocolException) {
                        throw RangeRejected()
                    }
                }
            }
        }
        initial.size
    }

    private fun Response.validateRange(ranges: DownloadRanges, start: Long, limit: Long) {
        val length = body?.contentLength() ?: throw RangeRejected()
        val validatorHeader = if (ranges.validator.startsWith('"')) "ETag" else "Last-Modified"
        if (code != 206 || request.url.toString() != ranges.url ||
            header("Content-Range") != "bytes $start-${limit - 1}/${ranges.size}" ||
            header("Content-Encoding")?.equals("identity", true) == false ||
            header(validatorHeader)?.let { it != ranges.validator } == true ||
            (length >= 0 && length != limit - start)
        ) throw RangeRejected()
    }

    private suspend fun InputStream.copyRange(
        channel: FileChannel,
        start: Long,
        limit: Long,
        report: suspend (Int) -> Unit,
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
