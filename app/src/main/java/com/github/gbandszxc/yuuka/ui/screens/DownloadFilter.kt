package com.github.gbandszxc.yuuka.ui.screens

import com.github.gbandszxc.yuuka.browser.DownloadRecord

internal enum class DownloadCategory {
    All, Images, Video, Audio, Documents, Apps, Archives, Other,
}

internal fun DownloadRecord.fileCategory(): DownloadCategory {
    val extension = filename.substringAfterLast('.', "").lowercase()
    return when (extension) {
        "apk", "aab", in bundleExtensions -> DownloadCategory.Apps
        "jpg", "jpeg", "png", "gif", "webp", "avif", "heic", "heif", "bmp", "svg", "ico", "tif", "tiff" -> DownloadCategory.Images
        "mp4", "mkv", "mov", "webm", "avi", "flv", "m4v", "3gp", "ts", "m3u8", "mpd" -> DownloadCategory.Video
        "mp3", "m4a", "flac", "aac", "wav", "ogg", "opus", "wma", "amr", "m4b" -> DownloadCategory.Audio
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "md", "csv", "rtf",
        "epub", "mobi", "odt", "ods", "odp" -> DownloadCategory.Documents
        "zip" -> if (isBundleArchive()) DownloadCategory.Apps else DownloadCategory.Archives
        "rar", "7z", "tar", "gz", "tgz", "bz2", "xz", "zst" -> DownloadCategory.Archives
        else -> categoryFromMime(mimeType.substringBefore(';').trim().lowercase())
    }
}

private val bundleExtensions = setOf("apks", "apkm", "xapk")

private fun DownloadRecord.isBundleArchive(): Boolean {
    // MediaStore can append .zip to a bundle served as application/zip.
    val stem = filename.substringBeforeLast('.')
    if (stem.substringAfterLast('.', "").lowercase() !in bundleExtensions) return false
    val original = url.substringBefore('?').substringBefore('#').substringAfterLast('/')
    return original.equals(stem, ignoreCase = true)
}

private fun categoryFromMime(mime: String): DownloadCategory = when (mime) {
    "application/vnd.android.package-archive" -> DownloadCategory.Apps
    "application/vnd.apple.mpegurl", "application/dash+xml" -> DownloadCategory.Video
    "application/msword", "application/vnd.ms-excel", "application/vnd.ms-powerpoint",
    "application/pdf", "application/epub+zip", "application/rtf" -> DownloadCategory.Documents
    "application/zip", "application/x-zip-compressed", "application/x-7z-compressed",
    "application/x-rar-compressed", "application/vnd.rar", "application/x-tar",
    "application/gzip", "application/x-gzip", "application/x-xz", "application/x-bzip2" -> DownloadCategory.Archives
    else -> when {
        mime.startsWith("image/") -> DownloadCategory.Images
        mime.startsWith("video/") -> DownloadCategory.Video
        mime.startsWith("audio/") -> DownloadCategory.Audio
        mime.startsWith("text/") || mime.startsWith("application/vnd.openxmlformats-officedocument.") ||
            mime.startsWith("application/vnd.oasis.opendocument.") -> DownloadCategory.Documents
        else -> DownloadCategory.Other
    }
}

internal data class DownloadFilter(val category: DownloadCategory, val query: String) {
    val active get() = category != DownloadCategory.All || query.isNotEmpty()

    fun matches(record: DownloadRecord): Boolean {
        if (category != DownloadCategory.All && category != record.fileCategory()) return false
        return query.isEmpty() || record.filename.contains(query, ignoreCase = true) ||
            (!record.url.startsWith("data:", ignoreCase = true) && record.url.contains(query, ignoreCase = true))
    }
}
