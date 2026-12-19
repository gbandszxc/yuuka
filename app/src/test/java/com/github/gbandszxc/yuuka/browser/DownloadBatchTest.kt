package com.github.gbandszxc.yuuka.browser

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadBatchTest {
    @Test
    fun retriesReplaceFailuresAndPrivateDownloadsNeverExposeNamesOrRetryActions() {
        val batch = DownloadBatch()
        val failed = DownloadRecord("a", "https://example.org/file", "secret", "text/plain", 32, 0, DownloadStatus.Failed)
        batch.add(failed, 0)
        assertTrue(batch.results.getValue("a").retryable)
        batch.add(failed.copy(id = "b", incognito = true), 55_000)
        batch.add(failed.copy(status = DownloadStatus.Completed), 100_000)
        assertEquals(2, batch.results.size)
        assertFalse(batch.results.getValue("a").failed)
        assertNull(batch.results.getValue("b").filename)
        assertFalse(batch.results.getValue("b").retryable)
        batch.add(failed.copy(id = "c"), 160_001)
        assertEquals(setOf("c"), batch.results.keys)
    }
}
