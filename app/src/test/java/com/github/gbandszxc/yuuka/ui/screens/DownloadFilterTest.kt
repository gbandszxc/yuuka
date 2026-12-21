package com.github.gbandszxc.yuuka.ui.screens

import com.github.gbandszxc.yuuka.browser.DownloadRecord
import com.github.gbandszxc.yuuka.browser.DownloadStatus
import kotlin.test.Test
import kotlin.test.assertEquals

class DownloadFilterTest {
    private val bundle = DownloadRecord(
        "bundle", "https://cdn.example.org/demo.apks?version=2", "demo.apks", "application/zip",
        1024, 1024, DownloadStatus.Completed,
    )

    @Test
    fun mediaStoreSuffixPreservesBundleCategoryWithoutReclassifyingRealArchives() {
        val saved = bundle.copy(filename = "demo.apks.zip")
        val archived = saved.copy(url = "https://cdn.example.org/demo.apks.zip")
        assertEquals(DownloadCategory.Apps, bundle.fileCategory())
        assertEquals(DownloadCategory.Apps, saved.fileCategory())
        assertEquals(DownloadCategory.Archives, archived.fileCategory())
    }

    @Test
    fun queryAndTypeMustMatchTheSameRecordIncludingPausedDownloads() {
        val paused = bundle.copy(
            id = "paused", filename = "NOTES", mimeType = "Application/PDF; charset=utf-8",
            status = DownloadStatus.Paused,
        )
        val records = listOf(bundle, paused, paused.copy(id = "other", filename = "other.pdf", url = "https://example.net"))
        for (term in listOf("notes", "CDN.EXAMPLE")) {
            assertEquals(listOf(paused), records.filter(DownloadFilter(DownloadCategory.Documents, term)::matches))
        }
    }
}
