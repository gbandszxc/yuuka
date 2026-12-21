package com.github.gbandszxc.yuuka.ui.screens

import android.content.Context
import android.graphics.ImageDecoder
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.browser.DownloadRecord
import com.github.gbandszxc.yuuka.browser.DownloadStatus
import com.github.gbandszxc.yuuka.ui.browser.BitmapCaches
import com.github.gbandszxc.yuuka.ui.browser.isExternalContentUri
import com.github.gbandszxc.yuuka.ui.decodeScaledBitmap
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.nio.ByteBuffer

private const val ThumbnailEdgePx = 256
private val thumbnailSlots = Semaphore(2)

@Composable
internal fun DownloadFileIcon(record: DownloadRecord, removed: Boolean) {
    val colors = LocalYuukaColors.current
    val category = remember(record.filename, record.mimeType, record.url) { record.fileCategory() }
    val media = category == DownloadCategory.Images || category == DownloadCategory.Video || category == DownloadCategory.Audio
    val preview = media && record.status == DownloadStatus.Completed
    val thumbnail = if (preview && !removed) rememberDownloadThumbnail(record, category) else null

    Box(
        modifier = Modifier.size(if (preview) 48.dp else 40.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (thumbnail == null) {
            val (background, tint) = when {
                removed -> colors.surfaceElevated to colors.textMuted
                record.status == DownloadStatus.Failed -> colors.dangerSoft to colors.danger
                record.isActive || record.status == DownloadStatus.Completed -> colors.accentSoft to colors.accent
                else -> colors.surfaceElevated to colors.textSecondary
            }
            Icon(
                imageVector = category.icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(40.dp).background(background, CircleShape).padding(10.dp),
            )
        } else {
            Image(
                bitmap = thumbnail,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(YuukaShapes.chip).background(colors.surfaceSunken),
            )
            if (category != DownloadCategory.Images) {
                Icon(
                    imageVector = if (category == DownloadCategory.Video) YuukaIcons.MediaPlay else YuukaIcons.Audio,
                    contentDescription = null,
                    tint = Color.White,
                    modifier = Modifier.align(Alignment.BottomEnd).padding(3.dp)
                        .size(18.dp).background(Color.Black.copy(alpha = 0.64f), CircleShape).padding(3.dp),
                )
            }
        }
    }
}

@Composable
private fun rememberDownloadThumbnail(record: DownloadRecord, category: DownloadCategory): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    val source = record.contentUri ?: return null
    val cacheKey = "download:${record.id}:${record.updatedAtMs}:$category:$source"
    return key(cacheKey) {
        produceState(initialValue = BitmapCaches.cachedSmall(cacheKey)) {
            if (value != null) return@produceState
            val uri = Uri.parse(source)
            if (!context.isExternalContentUri(uri)) return@produceState
            value = thumbnailSlots.withPermit {
                withContext(Dispatchers.IO) {
                    readThumbnail(context, uri, category)
                }
            }?.also { BitmapCaches.putSmall(cacheKey, it) }
        }.value
    }
}

private fun readThumbnail(context: Context, uri: Uri, category: DownloadCategory): ImageBitmap? {
    return try {
        when (category) {
            DownloadCategory.Images -> {
                val source = ImageDecoder.createSource(context.contentResolver, uri)
                decodeScaledBitmap(source, ThumbnailEdgePx)
            }
            DownloadCategory.Video, DownloadCategory.Audio -> MediaMetadataRetriever().use { retriever ->
                retriever.setDataSource(context, uri)
                if (category == DownloadCategory.Video) {
                    retriever.getScaledFrameAtTime(
                        0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, ThumbnailEdgePx, ThumbnailEdgePx,
                    )
                } else {
                    retriever.embeddedPicture?.let { bytes ->
                        decodeScaledBitmap(ImageDecoder.createSource(ByteBuffer.wrap(bytes)), ThumbnailEdgePx)
                    }
                }
            }
            else -> null
        }?.asImageBitmap()
    } catch (_: Exception) {
        null
    }
}

private val DownloadCategory.icon: ImageVector
    get() = when (this) {
        DownloadCategory.All -> YuukaIcons.Download
        DownloadCategory.Images -> YuukaIcons.Image
        DownloadCategory.Video -> YuukaIcons.Video
        DownloadCategory.Audio -> YuukaIcons.Audio
        DownloadCategory.Documents -> YuukaIcons.FileDoc
        DownloadCategory.Apps -> YuukaIcons.TabGrid
        DownloadCategory.Archives -> YuukaIcons.Archive
        DownloadCategory.Other -> YuukaIcons.File
    }
