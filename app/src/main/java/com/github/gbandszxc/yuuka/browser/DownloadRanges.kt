package com.github.gbandszxc.yuuka.browser

import com.github.gbandszxc.yuuka.data.repository.DownloadSettings
import java.io.IOException

internal class RangeRejected : IOException()

data class DownloadRanges(
    val url: String,
    val validator: String,
    val size: Long,
    val written: List<Long>,
) {
    init {
        require(size > 0 && written.size in DownloadSettings.threadRange && size >= written.size)
        require(validator.isNotBlank() && url.isNotBlank())
        require(written.indices.all { written[it] in 0..(limit(it) - start(it)) })
    }

    val downloaded: Long get() = written.sum()
    val fileExtent: Long get() = written.indices.maxOf { if (written[it] == 0L) 0L else next(it) }

    private fun start(index: Int) = (size / written.size) * index
    fun next(index: Int) = start(index) + written[index]
    fun limit(index: Int) = if (index == written.lastIndex) size else start(index + 1)

    fun advance(index: Int, bytes: Int): DownloadRanges {
        require(bytes > 0)
        return copy(written = written.toMutableList().apply { this[index] += bytes.toLong() })
    }
}
