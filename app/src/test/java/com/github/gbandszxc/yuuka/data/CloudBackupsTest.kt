package com.github.gbandszxc.yuuka.data

import com.github.gbandszxc.yuuka.data.sync.BackupConflictException
import com.github.gbandszxc.yuuka.data.sync.BackupPart
import com.github.gbandszxc.yuuka.data.sync.BackupSummary
import com.github.gbandszxc.yuuka.data.sync.CloudBackups
import com.github.gbandszxc.yuuka.data.sync.CloudIndex
import com.github.gbandszxc.yuuka.data.sync.ResolvedWebDavCredentials
import com.github.gbandszxc.yuuka.data.sync.WebDavClient
import com.github.gbandszxc.yuuka.data.sync.WebDavClientException
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer

class CloudBackupsTest {
    private val config = ResolvedWebDavCredentials("https://example.org/dav/", "Yuuka", "", "")
    private val files = mutableMapOf<String, ByteArray>()
    private var version = 0
    private var rejectCommit = false
    private var corruptZip = false
    private var refuseDelete = false
    private var locked = false
    private var expired = false
    private var etags = true
    private var missingRoot = false
    private var conflict = false
    private val client = WebDavClient(OkHttpClient.Builder().addInterceptor { chain ->
        val request = chain.request()
        val path = request.url.encodedPath
        val index = path == "/dav/Yuuka/manifest.json"
        val lock = "yuuka-lock-" in path
        val status = when (request.method) {
            "PROPFIND" -> {
                check(request.header("Depth") == "0")
                if (!missingRoot) 207 else if (path == "/dav/Yuuka/") 404 else 409
            }
            "MKCOL" -> when {
                missingRoot -> {
                    check(path == "/dav/Yuuka/")
                    missingRoot = false
                    201
                }
                !lock || locked -> 405
                else -> { locked = true; 201 }
            }
            "HEAD" -> if (expired) 200 else 405
            "DELETE" -> when {
                lock -> {
                    if (expired) check(request.header("If-Unmodified-Since") != null)
                    expired = false
                    locked = false
                    204
                }
                refuseDelete -> 403
                files.remove(path) == null -> 404
                else -> 204
            }
            "GET" -> when {
                missingRoot || conflict -> 409
                path in files -> 200
                else -> 404
            }
            "PUT" -> {
                if (index && version > 0 && etags) check(request.header("If-Match") == "\"$version\"")
                else if (index && version > 0) check(locked)
                else check(request.header("If-None-Match") == "*")
                if (index && rejectCommit) {
                    412
                } else {
                    if (index) version++ else check(path.startsWith("/dav/Yuuka/backups/yuuka-"))
                    val bytes = Buffer().also { request.body!!.writeTo(it) }.readByteArray()
                    files[path] = if (corruptZip && !index) bytes.reversedArray() else bytes
                    201
                }
            }
            else -> error(request.method)
        }
        Response.Builder().protocol(Protocol.HTTP_1_1).request(request).code(status).message("DAV")
            .apply { if (index && etags) header("ETag", "\"$version\"") }
            .apply {
                if (expired && lock) {
                    header("Date", "Mon, 08 Dec 2025 10:30:00 GMT")
                    header("Last-Modified", "Mon, 08 Dec 2025 10:00:00 GMT")
                }
            }
            .body((files[path] ?: byteArrayOf()).toResponseBody()).build()
    }.build())
    private val store = CloudBackups(client)

    private fun tempFile(): File {
        val root = File("").absoluteFile.let { if (it.name == "app") it.parentFile else it }
        return File.createTempFile("cloud-", ".zip", File(root, "tmp").apply { mkdirs() })
    }

    private suspend fun upload(
        previous: CloudIndex,
        time: Long,
        manual: Boolean = false,
        reset: Boolean = false,
    ): CloudIndex {
        val file = tempFile()
        try {
            file.writeText("snapshot $time")
            val hash = MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }
            val summary = BackupSummary(
                UUID.randomUUID().toString(), time, "Phone", file.length(), hash, false, 1,
                mapOf(BackupPart.Bookmarks to 8), manual,
            )
            return store.publish(config, previous, summary, file, reset)
        } finally {
            file.delete()
        }
    }

    @Test
    fun deletedDirectoryIsEmptyButConflictsInAnExistingDirectoryAreNot() = runBlocking {
        missingRoot = true
        val empty = store.list(config)
        assertEquals(CloudIndex(), empty)
        assertEquals(null, client.getBytes(config.copy(remotePath = "Yuuka/vaults"), "account.json").getOrThrow())
        assertEquals(true, missingRoot)
        val first = upload(empty, 1)
        conflict = true
        assertEquals(409, assertFailsWith<WebDavClientException> { store.list(config) }.status)
        conflict = false
        assertEquals(first, store.list(config))
    }

    @Test
    fun rotationsProtectManualAndPreResetCopiesAndRetryOldDeletes() = runBlocking {
        val first = upload(store.list(config), 1)
        val second = upload(first, 2)
        assertEquals(listOf(2L), second.backups.map { it.createdAt })
        val saved = upload(second, 3, manual = true)
        val later = upload(saved, 4)
        assertEquals(listOf(4L, 3L, 2L), later.backups.map { it.createdAt })
        assertEquals(first.generation, later.generation)
        refuseDelete = true
        val reset = upload(later, 5, manual = true, reset = true)
        assertNotEquals(later.generation, reset.generation)
        assertEquals(listOf(5L, 4L, 3L), reset.backups.map { it.createdAt })
        refuseDelete = false
        val day = upload(reset, 86_400_001)
        val final = upload(day, 86_400_002)
        assertEquals(listOf(86_400_002L, 5L, 4L), final.backups.map { it.createdAt })
        assertEquals(final, store.list(config))
        assertEquals(3, files.count { it.key.endsWith(".zip") })
    }

    @Test
    fun corruptUploadsAndRacingCommitsLeaveThePreviousArchiveAvailable() = runBlocking {
        val original = upload(CloudIndex(), 100)
        corruptZip = true
        assertFailsWith<WebDavClientException> { upload(original, 200) }
        corruptZip = false
        rejectCommit = true
        assertFailsWith<BackupConflictException> { upload(original, 300) }
        assertEquals(original, store.list(config))
        assertEquals(1, files.count { it.key.endsWith(".zip") })
        val target = tempFile()
        try {
            val summary = original.backups.single()
            store.download(config, summary, target)
            val path = files.keys.single { it.endsWith(".zip") }
            files[path] = byteArrayOf(1)
            assertFailsWith<WebDavClientException> { store.download(config, summary, target) }
            assertEquals("snapshot 100", target.readText())
        } finally {
            target.delete()
        }
    }

    @Test
    fun withoutStrongETagLockAndRecheckBeforeReplacing() = runBlocking {
        etags = false
        val first = upload(CloudIndex(), 1)
        val second = upload(first, 2)
        assertFailsWith<BackupConflictException> { upload(first, 3) }
        assertEquals(false, locked)
        locked = true
        assertFailsWith<WebDavClientException> { upload(second, 4) }
        assertEquals(second, store.list(config))
        assertEquals(1, files.count { it.key.endsWith(".zip") })
        expired = true
        assertEquals(5L, upload(second, 5).backups.first().createdAt)
        assertEquals(false, locked)
    }
}
