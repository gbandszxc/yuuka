package com.github.gbandszxc.yuuka.browser

import com.github.gbandszxc.yuuka.data.repository.DownloadSettings
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.random.Random
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test

class HttpDownloadTest {
    private val request = Request.Builder().url("https://example.org/file").header("Cookie", "session=test").build()
    private val bytes = Random(42).nextBytes(3 * 1024 * 1024 + 17)
    private val settings = DownloadSettings(threads = 6, minSegmentMiB = 1)

    @Test
    fun parallelRangesRespectMinimumSizeAndReassembleUnevenTail() = runBlocking {
        val gate = CountDownLatch(2)
        val requests = ConcurrentLinkedQueue<Request>()
        val download = engine { req ->
            requests.add(req)
            if (req.header("Range") != null) {
                gate.countDown()
                check(gate.await(5, TimeUnit.SECONDS))
            }
            response(req)
        }
        val progress = mutableListOf<Long>()
        verifyFile(download, settings) { progress.add(it) }
        assertEquals(3, requests.size)
        requests.drop(1).forEach {
            assertEquals("session=test", it.header("Cookie"))
            assertEquals("\"version\"", it.header("If-Range"))
        }
        assertTrue(progress.zipWithNext().all { (a, b) -> a < b })
        assertEquals(bytes.size.toLong(), progress.last())
    }

    @Test
    fun mismatchedRangeDiscardsPartialFileAndRestartsOnlyOnce() = runBlocking {
        val requests = ConcurrentLinkedQueue<Request>()
        val download = engine { req ->
            requests.add(req)
            response(req).newBuilder().apply {
                if (req.header("Range") != null) header("Content-Range", "bytes 0-1/2")
            }.build()
        }
        verifyFile(download, settings)
        assertEquals(2, requests.count { it.header("Range") == null })
        assertTrue(requests.any { it.header("Range") != null })
    }

    @Test
    fun smallFilesSingleThreadAndMissingValidatorsUseOneRequest() = runBlocking {
        var count = 0
        val download = engine {
            count++
            response(it).newBuilder().apply { if (count == 3) removeHeader("ETag") }.build()
        }
        verifyFile(download, DownloadSettings())
        verifyFile(download, settings.copy(threads = 1))
        verifyFile(download, settings)
        assertEquals(3, count)
    }

    @Test
    fun cancellingAllRangesReleasesSlotsForTheNextDownload() = runBlocking {
        val started = CountDownLatch(2)
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            if (chain.request().header("Range") != null && started.count > 0) {
                started.countDown()
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8)
                while (!chain.call().isCanceled() && System.nanoTime() < deadline) Thread.sleep(5)
                throw IOException("Cancelled")
            }
            response(chain.request())
        }.build()
        val download = HttpDownload(client)
        val job = launch(Dispatchers.IO) { verifyFile(download, settings) }
        assertTrue(started.await(5, TimeUnit.SECONDS))
        withTimeout(3000) { job.cancelAndJoin() }
        verifyFile(download, settings)
    }

    @Test
    fun interruptedSegmentsResumeOnlyMissingBytesWithFewerConnections() = runBlocking {
        val file = File.createTempFile("resume", ".bin", File("../tmp").apply { mkdirs() })
        try {
            val requests = ConcurrentLinkedQueue<Request>()
            val download = engine { requests.add(it); response(it) }
            var saved: DownloadRanges? = null
            assertFailsWith<IOException> {
                download.execute(request, settings, {}, { ranges ->
                    saved = ranges
                    if (ranges.downloaded >= 500_000) throw IOException("Disconnected")
                }) { _, write -> file.outputStream().use { write(it) } }
            }
            val checkpoint = requireNotNull(saved)
            assertTrue(checkpoint.downloaded in 1L until bytes.size.toLong())
            requests.clear()
            RandomAccessFile(file, "rw").use { handle ->
                java.io.FileOutputStream(handle.fd).use { output ->
                    download.resume(request, settings.copy(threads = 1), checkpoint, output, { saved = it }, {})
                }
            }
            assertEquals(checkpoint.written.indices.filter { checkpoint.next(it) < checkpoint.limit(it) }.map {
                "bytes=${checkpoint.next(it)}-${checkpoint.limit(it) - 1}"
            }, requests.map { it.header("Range") })
            assertEquals(bytes.size.toLong(), saved?.downloaded)
            assertContentEquals(bytes, file.readBytes())
        } finally {
            file.delete()
        }
    }

    @Test
    fun changedValidatorRejectsResumeBeforeWriting() = runBlocking {
        val file = File.createTempFile("resume", ".bin", File("../tmp").apply { mkdirs() })
        try {
            val initial = DownloadRanges(request.url.toString(), "\"old\"", bytes.size.toLong(), listOf(100L))
            val prefix = bytes.copyOf(100)
            file.outputStream().use { output ->
                output.write(prefix)
                assertFailsWith<RangeRejected> {
                    engine(::response).resume(request, settings, initial, output, {}, {})
                }
            }
            assertContentEquals(prefix, file.readBytes())
        } finally {
            file.delete()
        }
    }

    private fun engine(respond: (Request) -> Response) =
        HttpDownload(OkHttpClient.Builder().addInterceptor { respond(it.request()) }.build())

    private fun response(request: Request): Response {
        val range = request.header("Range")?.removePrefix("bytes=")
        val start = range?.substringBefore('-')?.toInt() ?: 0
        val end = range?.substringAfter('-')?.toInt() ?: bytes.lastIndex
        return Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            .code(if (range == null) 200 else 206).message("OK")
            .header("Accept-Ranges", "bytes").header("ETag", "\"version\"")
            .apply { if (range != null) header("Content-Range", "bytes $start-$end/${bytes.size}") }
            .body(bytes.copyOfRange(start, end + 1).toResponseBody()).build()
    }

    private suspend fun verifyFile(download: HttpDownload, options: DownloadSettings, progress: (Long) -> Unit = {}) {
        val directory = File("../tmp").apply { mkdirs() }
        val file = File.createTempFile("ranges", ".bin", directory)
        try {
            val size = download.execute(request, options, progress) { _, write ->
                file.outputStream().use { write(it) }
            }
            assertEquals(bytes.size.toLong(), size)
            assertContentEquals(bytes, file.readBytes())
        } finally {
            file.delete()
        }
    }
}
