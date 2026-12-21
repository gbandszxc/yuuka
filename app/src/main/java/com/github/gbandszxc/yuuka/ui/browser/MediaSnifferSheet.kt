package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.webkit.WebView
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.browser.MediaStoreSaver
import com.github.gbandszxc.yuuka.browser.SniffedMediaItem
import com.github.gbandszxc.yuuka.browser.SniffedMediaKind
import com.github.gbandszxc.yuuka.browser.pageCookies
import com.github.gbandszxc.yuuka.data.net.SharedHttp
import com.github.gbandszxc.yuuka.data.net.SharedHttp.readBodyBytesCapped
import com.github.gbandszxc.yuuka.plugin.MediaSnifferPlugin
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GlassAnchoredSheet
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GroupedListRow
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import java.nio.ByteBuffer
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request

private enum class MediaCategoryFilter(@param:StringRes val labelRes: Int, val kind: SniffedMediaKind?) {
    All(R.string.devtools_media_all, null),
    Images(R.string.devtools_media_images, SniffedMediaKind.Image),
    Videos(R.string.devtools_media_videos, SniffedMediaKind.Video),
    Audio(R.string.devtools_media_audio, SniffedMediaKind.Audio),
}

private val MediaRowHeight = 100.dp

internal enum class AudioPlayStatus {
    Idle,
    Preparing,
    Playing,
    Paused,
    Error,
}

internal data class MediaRequestHeaders(
    val userAgent: String,
    val referer: String,
    val cookies: String,
) {
    fun toHeaderMap(): Map<String, String> = buildMap {
        if (userAgent.isNotBlank()) put("User-Agent", userAgent)
        if (referer.isNotBlank()) put("Referer", referer)
        if (cookies.isNotBlank()) put("Cookie", cookies)
    }
}

internal fun captureMediaHeaders(
    webView: WebView?,
    targetUrl: String,
    fallbackReferer: String,
): MediaRequestHeaders {
    val ua = runCatching { webView?.settings?.userAgentString.orEmpty() }.getOrDefault("")
    val pageUrl = runCatching { webView?.url.orEmpty() }.getOrDefault("")
    val rawReferer = fallbackReferer.ifBlank { pageUrl }
    val safeReferer = if (rawReferer.startsWith("https://", true) && targetUrl.startsWith("http://", true)) {
        ""
    } else {
        rawReferer
    }
    val cookies = if (webView != null && targetUrl.startsWith("http", true)) {
        runCatching { webView.pageCookies().getCookie(targetUrl).orEmpty() }.getOrDefault("")
    } else {
        ""
    }
    return MediaRequestHeaders(userAgent = ua, referer = safeReferer, cookies = cookies)
}

internal object MediaThumbnailLoader {
    private const val MAX_IMAGE_BYTES = 8L * 1024 * 1024
    private const val THUMB_EDGE_PX = 256
    private val imageSemaphore = Semaphore(4)
    private val videoSemaphore = Semaphore(2)
    private val httpClient by lazy {
        SharedHttp.client.newBuilder()
            .callTimeout(15, TimeUnit.SECONDS)
            .build()
    }

    suspend fun loadThumbnail(item: SniffedMediaItem, headers: MediaRequestHeaders): ImageBitmap? {
        val imageUrl = when (item.kind) {
            SniffedMediaKind.Image -> item.url
            SniffedMediaKind.Video -> item.posterUrl.takeIf { it.isNotBlank() }
            SniffedMediaKind.Audio -> return null
        }
        val cacheKey = "sniff:${imageUrl ?: item.url}"
        BitmapCaches.cachedSmall(cacheKey)?.let { return it }

        val decoded = if (imageUrl != null) {
            loadImageBitmap(imageUrl, headers, THUMB_EDGE_PX)
        } else if (isDirectVideoUrl(item.url)) {
            loadVideoFrame(item.url, headers)
        } else {
            null
        }
        if (decoded != null) {
            BitmapCaches.putSmall(cacheKey, decoded)
        }
        return decoded
    }

    suspend fun loadFullImage(url: String, headers: MediaRequestHeaders): ImageBitmap? =
        loadImageBitmap(url, headers, maxEdge = 1600)

    private suspend fun loadImageBitmap(
        url: String,
        headers: MediaRequestHeaders,
        maxEdge: Int,
    ): ImageBitmap? = imageSemaphore.withPermit {
        withContext(Dispatchers.IO) {
            runCatching {
                val bytes = if (url.startsWith("data:image/", ignoreCase = true)) {
                    MediaStoreSaver.decodeBase64OrDataUri(url)?.bytes ?: return@withContext null
                } else if (url.startsWith("http", ignoreCase = true)) {
                    val req = Request.Builder().url(url).apply {
                        headers.toHeaderMap().forEach { (k, v) -> header(k, v) }
                        header("Accept", "image/*")
                    }.build()
                    httpClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@withContext null
                        resp.readBodyBytesCapped(MAX_IMAGE_BYTES)
                    }
                } else {
                    return@withContext null
                }
                decodeDownsampled(bytes, maxEdge)
            }.getOrNull()
        }
    }

    private suspend fun loadVideoFrame(
        url: String,
        headers: MediaRequestHeaders,
    ): ImageBitmap? = videoSemaphore.withPermit {
        withTimeoutOrNull(4500L) {
            withContext(Dispatchers.IO) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(url, headers.toHeaderMap())
                    val frame: Bitmap? = retriever.getScaledFrameAtTime(
                        1_000_000L,
                        MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
                        THUMB_EDGE_PX,
                        THUMB_EDGE_PX,
                    ) ?: retriever.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                    frame?.asImageBitmap()
                } catch (_: Exception) {
                    null
                } finally {
                    runCatching { retriever.release() }
                }
            }
        }
    }

    private fun decodeDownsampled(bytes: ByteArray, maxEdge: Int): ImageBitmap {
        val source = ImageDecoder.createSource(ByteBuffer.wrap(bytes))
        return ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val w = info.size.width
            val h = info.size.height
            val longest = maxOf(w, h)
            if (longest > maxEdge) {
                val scale = maxEdge.toFloat() / longest
                decoder.setTargetSize(
                    (w * scale).toInt().coerceAtLeast(1),
                    (h * scale).toInt().coerceAtLeast(1),
                )
            }
        }.asImageBitmap()
    }

    private fun isDirectVideoUrl(url: String): Boolean {
        if (!url.startsWith("http", ignoreCase = true)) return false
        val path = url.substringBefore('?').substringBefore('#').lowercase(Locale.US)
        return path.endsWith(".mp4") || path.endsWith(".webm") ||
            path.endsWith(".mov") || path.endsWith(".mkv") || path.endsWith(".m4v")
    }
}

@Stable
private class MediaAudioPlayer(private val context: android.content.Context) {
    private var player: MediaPlayer? = null

    var activeUrl by mutableStateOf<String?>(null)
        private set
    var status by mutableStateOf(AudioPlayStatus.Idle)
        private set
    var positionMs by mutableIntStateOf(0)
        private set
    var durationMs by mutableIntStateOf(0)
        private set

    fun toggle(item: SniffedMediaItem, headers: MediaRequestHeaders) {
        if (activeUrl == item.url) {
            when (status) {
                AudioPlayStatus.Playing -> {
                    runCatching { player?.pause() }
                    status = AudioPlayStatus.Paused
                }
                AudioPlayStatus.Paused -> {
                    runCatching { player?.start() }
                    status = AudioPlayStatus.Playing
                }
                AudioPlayStatus.Preparing -> stop()
                AudioPlayStatus.Idle, AudioPlayStatus.Error -> start(item.url, headers)
            }
            return
        }
        start(item.url, headers)
    }

    private fun start(url: String, headers: MediaRequestHeaders) {
        stop()
        activeUrl = url
        status = AudioPlayStatus.Preparing
        positionMs = 0
        durationMs = 0
        val mp = MediaPlayer()
        player = mp
        runCatching {
            mp.setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build(),
            )
            mp.setDataSource(context, Uri.parse(url), headers.toHeaderMap())
            mp.setOnPreparedListener { ready ->
                if (player !== ready) return@setOnPreparedListener
                durationMs = ready.duration.coerceAtLeast(0)
                status = AudioPlayStatus.Playing
                ready.start()
            }
            mp.setOnCompletionListener { done ->
                if (player !== done) return@setOnCompletionListener
                positionMs = durationMs
                status = AudioPlayStatus.Paused
            }
            mp.setOnErrorListener { failed, _, _ ->
                if (player !== failed) return@setOnErrorListener true
                status = AudioPlayStatus.Error
                true
            }
            mp.prepareAsync()
        }.onFailure {
            status = AudioPlayStatus.Error
        }
    }

    fun seekTo(ms: Int) {
        val mp = player ?: return
        runCatching {
            mp.seekTo(ms.coerceIn(0, durationMs.coerceAtLeast(0)))
            positionMs = ms.coerceIn(0, durationMs.coerceAtLeast(0))
        }
    }

    fun syncPosition() {
        val mp = player ?: return
        if (status == AudioPlayStatus.Playing) {
            runCatching { positionMs = mp.currentPosition.coerceAtLeast(0) }
        }
    }

    fun stop() {
        val current = player
        player = null
        activeUrl = null
        status = AudioPlayStatus.Idle
        positionMs = 0
        durationMs = 0
        if (current != null) {
            runCatching {
                current.setOnPreparedListener(null)
                current.setOnCompletionListener(null)
                current.setOnErrorListener(null)
                current.reset()
                current.release()
            }
        }
    }
}

@Composable
private fun rememberMediaAudioPlayer(): MediaAudioPlayer {
    val context = LocalContext.current.applicationContext
    val controller = remember(context) { MediaAudioPlayer(context) }
    LaunchedEffect(controller.status, controller.activeUrl) {
        while (controller.status == AudioPlayStatus.Playing) {
            controller.syncPosition()
            delay(250L)
        }
    }
    DisposableEffect(controller) {
        onDispose { controller.stop() }
    }
    return controller
}

@Composable
internal fun MediaSnifferSheet(
    visible: Boolean,
    progress: Animatable<Float, AnimationVector1D>,
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onDismiss: () -> Unit,
) {
    BackHandler(enabled = visible, onBack = onDismiss)
    GlassAnchoredSheet(
        visible = visible,
        onDismiss = onDismiss,
        origin = TransformOrigin(0.5f, 0.96f),
        modifier = Modifier.browserToolSheetBounds(state.isCompactWidth),
        progress = progress,
    ) {
        val tab = state.activeTab
        LaunchedEffect(tab?.id, tab?.isHome) {
            if (tab?.isHome == false) actions.onRescanMedia()
        }

        MediaSnifferContent(
            items = state.sniffedMedia,
            webView = state.activeWebView,
            onRescan = actions.onRescanMedia,
            onClear = actions.onClearSniffedMedia,
            onOpenInTab = { url ->
                onDismiss()
                actions.onCreateTab(url, tab?.isIncognito == true)
            },
            onDownload = actions.onDownloadMedia,
            onShowToast = actions.onShowToast,
            onDismiss = onDismiss,
        )
    }
}

@Composable
private fun MediaSnifferContent(
    items: List<SniffedMediaItem>,
    webView: WebView?,
    onRescan: () -> Unit,
    onClear: () -> Unit,
    onOpenInTab: (String) -> Unit,
    onDownload: (url: String, title: String) -> Unit,
    onShowToast: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val context = LocalContext.current
    val audioPlayer = rememberMediaAudioPlayer()
    var selectedCategory by remember(items.isEmpty()) { mutableStateOf(MediaCategoryFilter.All) }
    var previewItem by remember { mutableStateOf<SniffedMediaItem?>(null) }
    var confirmingClear by remember { mutableStateOf(false) }

    val categories = remember(items) {
        val grouped = items.groupBy { it.kind }
        MediaCategoryFilter.entries.associateWith { filter ->
            filter.kind?.let { grouped[it].orEmpty() } ?: items
        }.filterValues { it.isNotEmpty() }
    }
    val category = selectedCategory.takeIf { it in categories } ?: MediaCategoryFilter.All
    val filtered = categories[category].orEmpty().asReversed()

    if (confirmingClear) {
        DeleteConfirmDialog(
            title = stringResource(R.string.devtools_clear_media_title),
            name = pluralStringResource(R.plurals.devtools_clear_media_body, items.size, items.size),
            onDismiss = { confirmingClear = false },
            onConfirm = {
                confirmingClear = false
                audioPlayer.stop()
                onClear()
            },
            confirmLabel = stringResource(R.string.common_clear),
        )
    }

    previewItem?.let { target ->
        val headers = remember(target.url, target.referer, webView) {
            captureMediaHeaders(webView, target.url, target.referer)
        }
        MediaPreviewDialog(
            item = target,
            headers = headers,
            onDismiss = { previewItem = null },
            onOpenInTab = {
                previewItem = null
                onOpenInTab(target.url)
            },
            onCopy = {
                copyToClipboard(context, target.url)
                onShowToast(context.getString(R.string.common_link_copied))
            },
            onDownload = { onDownload(target.url, target.title) },
        )
    }

    Column(
        modifier = Modifier.fillMaxWidth().padding(YuukaSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            Row(
                modifier = Modifier.weight(1f).selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                categories.forEach { (filter, resources) ->
                    MediaCategoryButton(
                        label = stringResource(filter.labelRes),
                        count = resources.size,
                        selected = category == filter,
                        onClick = { selectedCategory = filter },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            GlassCircleButton(
                icon = YuukaIcons.Close,
                contentDescription = stringResource(R.string.common_close),
                onClick = onDismiss,
                size = 40.dp,
            )
        }

        Box(
            modifier = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .height((MediaRowHeight * items.size).coerceIn(220.dp, 460.dp)),
            contentAlignment = Alignment.Center,
        ) {
            if (filtered.isEmpty()) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                ) {
                    Icon(
                        imageVector = YuukaIcons.MediaPlay,
                        contentDescription = null,
                        tint = colors.textMuted,
                        modifier = Modifier.size(34.dp),
                    )
                    Text(
                        text = stringResource(R.string.devtools_no_media),
                        color = colors.textSecondary,
                        style = YuukaType.bodyMedium,
                    )
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    itemsIndexed(filtered, key = { _, item -> item.url }) { index, media ->
                        val headers = remember(media.url, media.referer, webView) {
                            captureMediaHeaders(webView, media.url, media.referer)
                        }
                        SniffedMediaRow(
                            index = index,
                            count = filtered.size,
                            item = media,
                            headers = headers,
                            audioPlayer = audioPlayer,
                            onPreview = {
                                if (media.kind == SniffedMediaKind.Audio) {
                                    audioPlayer.toggle(media, headers)
                                } else {
                                    audioPlayer.stop()
                                    previewItem = media
                                }
                            },
                            onOpenInTab = { onOpenInTab(media.url) },
                            onCopy = {
                                copyToClipboard(context, media.url)
                                onShowToast(context.getString(R.string.common_link_copied))
                            },
                            onDownload = { onDownload(media.url, media.title) },
                        )
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            if (items.isNotEmpty()) {
                GlassButton(
                    text = stringResource(R.string.common_clear),
                    leadingIcon = YuukaIcons.Trash,
                    tone = GlassButtonTone.Danger,
                    onClick = { confirmingClear = true },
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
            }
            GlassButton(
                text = stringResource(R.string.devtools_rescan),
                leadingIcon = YuukaIcons.Refresh,
                onClick = onRescan,
                modifier = Modifier.weight(1f).heightIn(min = 48.dp),
            )
        }
    }
}

@Composable
private fun MediaCategoryButton(
    label: String,
    count: Int,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    Column(
        modifier = modifier
            .clip(YuukaShapes.control)
            .background(if (selected) colors.accentSoft else colors.surfaceElevated)
            .border(0.75.dp, if (selected) colors.accent else colors.divider, YuukaShapes.control)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(vertical = YuukaSpacing.sm),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = label,
            color = if (selected) colors.accent else colors.textPrimary,
            style = YuukaType.label,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = count.toString(),
            color = if (selected) colors.accent else colors.textSecondary,
            style = YuukaType.caption,
            maxLines = 1,
        )
    }
}

@Composable
private fun SniffedMediaRow(
    index: Int,
    count: Int,
    item: SniffedMediaItem,
    headers: MediaRequestHeaders,
    audioPlayer: MediaAudioPlayer,
    onPreview: () -> Unit,
    onOpenInTab: () -> Unit,
    onCopy: () -> Unit,
    onDownload: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    val isActiveAudio = item.kind == SniffedMediaKind.Audio && audioPlayer.activeUrl == item.url
    val audioStatus = if (isActiveAudio) audioPlayer.status else AudioPlayStatus.Idle

    val thumbBitmap by produceState<ImageBitmap?>(
        initialValue = if (item.kind == SniffedMediaKind.Audio) null else BitmapCaches.cachedSmall("sniff:${item.posterUrl.ifBlank { item.url }}"),
        key1 = item.url,
        key2 = item.posterUrl,
    ) {
        if (item.kind != SniffedMediaKind.Audio) {
            value = MediaThumbnailLoader.loadThumbnail(item, headers)
        }
    }

    GroupedListRow(
        index = index,
        count = count,
        contentPadding = PaddingValues(YuukaSpacing.md),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            if (item.kind == SniffedMediaKind.Audio) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(if (isActiveAudio) colors.accent else colors.accentSoft)
                        .clickable(role = Role.Button, onClick = onPreview),
                    contentAlignment = Alignment.Center,
                ) {
                    when (audioStatus) {
                        AudioPlayStatus.Preparing -> CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = if (isActiveAudio) colors.onAccent else colors.accent,
                        )
                        AudioPlayStatus.Playing -> Icon(
                            imageVector = YuukaIcons.Pause,
                            contentDescription = stringResource(R.string.devtools_media_pause),
                            tint = colors.onAccent,
                            modifier = Modifier.size(20.dp),
                        )
                        else -> Icon(
                            imageVector = YuukaIcons.MediaPlay,
                            contentDescription = stringResource(R.string.devtools_media_play),
                            tint = if (isActiveAudio) colors.onAccent else colors.accent,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            } else {
                Box(
                    modifier = Modifier
                        .size(64.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.surfaceSunken)
                        .border(0.75.dp, colors.divider, RoundedCornerShape(10.dp))
                        .clickable(role = Role.Button, onClick = onPreview),
                    contentAlignment = Alignment.Center,
                ) {
                    if (thumbBitmap != null) {
                        Image(
                            bitmap = thumbBitmap!!,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = if (item.kind == SniffedMediaKind.Video) YuukaIcons.Video else YuukaIcons.Image,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier.size(22.dp),
                        )
                    }
                    if (item.kind == SniffedMediaKind.Video) {
                        Box(
                            modifier = Modifier
                                .size(24.dp)
                                .clip(CircleShape)
                                .background(Color.Black.copy(alpha = 0.56f)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = YuukaIcons.MediaPlay,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(13.dp),
                            )
                        }
                        if (item.durationSec > 0) {
                            Text(
                                text = formatDuration(item.durationSec * 1000),
                                color = Color.White,
                                style = YuukaType.caption,
                                modifier = Modifier
                                    .align(Alignment.BottomEnd)
                                    .padding(3.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .background(Color.Black.copy(alpha = 0.65f))
                                    .padding(horizontal = 4.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = item.title.ifBlank { extractDisplayHost(item.url) },
                    color = colors.textPrimary,
                    style = YuukaType.label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val format = remember(item.url, item.mimeType, item.kind) { shortMediaFormat(item) }
                val details = when {
                    item.width > 0 && item.height > 0 -> "${item.width}×${item.height}"
                    item.kind == SniffedMediaKind.Audio && item.durationSec > 0 -> formatDuration(item.durationSec * 1000)
                    else -> null
                }
                if (format != null || details != null) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                    ) {
                        if (format != null) ValueChip(text = format, tint = colors.accentSoft, textColor = colors.accent)
                        if (details != null) ValueChip(text = details)
                    }
                }
                Text(
                    text = extractDisplayHost(item.url),
                    color = colors.textMuted,
                    style = YuukaType.caption,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(6.dp),
                horizontalAlignment = Alignment.End,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    SmallRoundActionButton(
                        icon = YuukaIcons.Copy,
                        contentDescription = stringResource(R.string.devtools_copy_media_url),
                        onClick = onCopy,
                    )
                    if (item.kind != SniffedMediaKind.Audio) {
                        SmallRoundActionButton(
                            icon = YuukaIcons.ExternalLink,
                            contentDescription = stringResource(R.string.devtools_open_in_tab),
                            onClick = onOpenInTab,
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(YuukaShapes.pill)
                        .background(colors.accent)
                        .clickable(role = Role.Button, onClick = onDownload),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = YuukaIcons.Download,
                        contentDescription = stringResource(R.string.devtools_download_media),
                        tint = colors.onAccent,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }

        if (isActiveAudio) {
            Spacer(Modifier.height(YuukaSpacing.xs))
            if (audioStatus == AudioPlayStatus.Error) {
                Text(
                    text = stringResource(R.string.devtools_media_preview_error),
                    color = colors.danger,
                    style = YuukaType.caption,
                )
            } else {
                val dur = audioPlayer.durationMs.coerceAtLeast(1)
                val pos = audioPlayer.positionMs.coerceIn(0, dur)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                ) {
                    Text(formatDuration(pos), color = colors.textMuted, style = YuukaType.caption)
                    Slider(
                        value = pos.toFloat() / dur.toFloat(),
                        onValueChange = { fraction ->
                            if (audioPlayer.durationMs > 0) {
                                audioPlayer.seekTo((fraction * audioPlayer.durationMs).toInt())
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                    Text(formatDuration(audioPlayer.durationMs), color = colors.textMuted, style = YuukaType.caption)
                }
            }
        }
    }
}

@Composable
private fun MediaPreviewDialog(
    item: SniffedMediaItem,
    headers: MediaRequestHeaders,
    onDismiss: () -> Unit,
    onOpenInTab: () -> Unit,
    onCopy: () -> Unit,
    onDownload: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassDialog(visible = true, onDismissRequest = onDismiss, maxWidth = 540.dp) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
            ) {
                Text(
                    text = item.title.ifBlank { extractDisplayHost(item.url) },
                    color = colors.textPrimary,
                    style = YuukaType.title,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                GlassCircleButton(
                    icon = YuukaIcons.Close,
                    contentDescription = stringResource(R.string.common_close),
                    onClick = onDismiss,
                    size = 40.dp,
                )
            }

            val previewBounds = Modifier
                .weight(1f, fill = false)
                .fillMaxWidth()
                .heightIn(min = 180.dp, max = 360.dp)
                .clip(YuukaShapes.control)
            if (item.kind == SniffedMediaKind.Image) {
                var loading by remember(item.url) { mutableStateOf(true) }
                val bitmap = produceState<ImageBitmap?>(initialValue = null, key1 = item.url) {
                    value = MediaThumbnailLoader.loadFullImage(item.url, headers)
                    loading = false
                }.value
                Box(
                    modifier = previewBounds.background(colors.surfaceSunken),
                    contentAlignment = Alignment.Center,
                ) {
                    if (bitmap == null && item.width > 0 && item.height > 0) {
                        Spacer(Modifier.aspectRatio(item.width.toFloat() / item.height))
                    }
                    when {
                        loading -> CircularProgressIndicator(color = colors.accent)
                        bitmap != null -> Image(
                            bitmap = bitmap,
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.aspectRatio(bitmap.width.toFloat() / bitmap.height),
                        )
                        else -> Text(
                            text = stringResource(R.string.devtools_media_preview_error),
                            color = colors.textMuted,
                            style = YuukaType.bodyMedium,
                        )
                    }
                }
            } else {
                var failed by remember(item.url) { mutableStateOf(false) }
                var videoRef by remember { mutableStateOf<VideoView?>(null) }
                DisposableEffect(item.url) {
                    onDispose {
                        runCatching { videoRef?.stopPlayback() }
                        videoRef = null
                    }
                }
                Box(
                    modifier = previewBounds.background(Color.Black),
                    contentAlignment = Alignment.Center,
                ) {
                    if (failed) {
                        Text(
                            text = stringResource(R.string.devtools_media_preview_error),
                            color = Color.White,
                            style = YuukaType.bodyMedium,
                        )
                    } else {
                        AndroidView(
                            factory = { ctx ->
                                VideoView(ctx).apply {
                                    videoRef = this
                                    val controller = MediaController(ctx)
                                    controller.setAnchorView(this)
                                    setMediaController(controller)
                                    setOnErrorListener { _, _, _ ->
                                        failed = true
                                        true
                                    }
                                    setOnPreparedListener { it.start() }
                                    setVideoURI(Uri.parse(item.url), headers.toHeaderMap())
                                }
                            },
                            modifier = Modifier.aspectRatio(16f / 9f),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GlassCircleButton(
                    icon = YuukaIcons.Copy,
                    contentDescription = stringResource(R.string.common_copy_link),
                    onClick = onCopy,
                )
                GlassCircleButton(
                    icon = YuukaIcons.ExternalLink,
                    contentDescription = stringResource(R.string.devtools_open_in_tab),
                    onClick = onOpenInTab,
                )
                GlassButton(
                    text = stringResource(R.string.devtools_download_action),
                    onClick = onDownload,
                    leadingIcon = YuukaIcons.Download,
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                )
            }
        }
    }
}

@Composable
internal fun SmallRoundActionButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    tint: Color = LocalYuukaColors.current.textPrimary,
    onClick: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(YuukaShapes.pill)
            .background(colors.surfaceElevated)
            .border(0.75.dp, colors.divider, YuukaShapes.pill)
            .clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(16.dp),
        )
    }
}

private fun shortMediaFormat(item: SniffedMediaItem): String? =
    when (val extension = MediaSnifferPlugin.mediaExtension(item.url, item.mimeType, item.kind)) {
        "m3u8" -> "HLS"
        "mpd" -> "DASH"
        else -> extension?.uppercase(Locale.US)
    }

private fun formatDuration(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    val min = totalSec / 60
    val sec = totalSec % 60
    return "%02d:%02d".format(min, sec)
}
