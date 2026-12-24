package com.github.gbandszxc.yuuka.ai

import java.io.File
import java.nio.file.Files
import java.util.Base64
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SessionImageStoreTest {
    private val tempRoot: File = Files.createTempDirectory("yuuka-img-store-").toFile()

    @AfterTest
    fun cleanup() {
        tempRoot.deleteRecursively()
    }

    @Test
    fun savesEncodesDeletesAndClearsPerSessionAndAll() {
        val store = SessionImageStore(tempRoot)
        val payloadA = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4)
        val payloadB = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 5, 6, 7)

        val imgA = store.saveBytesDirect(
            sessionKey = "dt_s1",
            bytes = payloadA,
            mimeType = SessionImageStore.MIME_PNG,
            width = 100,
            height = 80,
            source = AgentImageSource.PageImage,
            label = "logo",
        )
        val imgB = store.saveBytesDirect(
            sessionKey = "dt_s2",
            bytes = payloadB,
            mimeType = SessionImageStore.MIME_JPEG,
            width = 200,
            height = 100,
            source = AgentImageSource.UserUpload,
            label = "shot",
        )

        assertTrue(File(imgA.filePath).isFile)
        assertTrue(File(imgB.filePath).isFile)
        assertEquals(Base64.getEncoder().encodeToString(payloadA), store.encodeBase64(imgA))
        assertEquals(Base64.getEncoder().encodeToString(payloadB), store.encodeBase64(imgB))

        store.clearSession("dt_s1")
        assertFalse(File(imgA.filePath).exists())
        assertNull(store.encodeBase64(imgA))
        assertTrue(File(imgB.filePath).isFile)

        store.deleteImage(imgB)
        assertFalse(File(imgB.filePath).exists())

        val imgC = store.saveBytesDirect(
            sessionKey = "us_s3",
            bytes = payloadA,
            mimeType = SessionImageStore.MIME_PNG,
            width = 10,
            height = 10,
            source = AgentImageSource.PageScreenshot,
        )
        assertTrue(File(imgC.filePath).isFile)
        store.clearAll()
        assertFalse(File(imgC.filePath).exists())
        assertTrue(tempRoot.listFiles().isNullOrEmpty())
    }

    @Test
    fun sanitizesSessionKeysPreventsTraversalAndPrunesOldImages() {
        val store = SessionImageStore(tempRoot)
        val outside = File(tempRoot.parentFile, "yuuka-outside-${System.nanoTime()}.png").apply {
            writeBytes(byteArrayOf(1, 2, 3))
        }
        try {
            val escaped = AgentImageAttachment(
                id = "bad",
                filePath = outside.absolutePath,
                mimeType = SessionImageStore.MIME_PNG,
                width = 1,
                height = 1,
                byteSize = 3,
                source = AgentImageSource.UserUpload,
            )
            store.deleteImage(escaped)
            assertTrue(outside.isFile)
            assertNull(store.encodeBase64(escaped))

            val traversal = store.saveBytesDirect(
                sessionKey = "../escape/key",
                bytes = byteArrayOf(1, 2, 3, 4),
                mimeType = SessionImageStore.MIME_PNG,
                width = 4,
                height = 4,
                source = AgentImageSource.PageImage,
            )
            val savedFile = File(traversal.filePath).canonicalFile
            assertTrue(savedFile.path.startsWith(tempRoot.canonicalFile.path + File.separator))

            repeat(SessionImageStore.MAX_IMAGES_PER_SESSION + 5) { idx ->
                val saved = store.saveBytesDirect(
                    sessionKey = "dt_prune",
                    bytes = byteArrayOf(idx.toByte(), 2, 3),
                    mimeType = SessionImageStore.MIME_JPEG,
                    width = 10,
                    height = 10,
                    source = AgentImageSource.PageScreenshot,
                )
                File(saved.filePath).setLastModified(1_000L + idx * 100L)
            }
            val dir = assertNotNull(store.sessionDirectory("dt_prune"))
            val remaining = dir.listFiles()?.filter { it.isFile }.orEmpty()
            assertEquals(SessionImageStore.MAX_IMAGES_PER_SESSION, remaining.size)
        } finally {
            outside.delete()
        }
    }
}
