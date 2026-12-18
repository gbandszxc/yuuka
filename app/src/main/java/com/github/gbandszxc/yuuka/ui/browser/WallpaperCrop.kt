package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.github.gbandszxc.yuuka.ui.components.GlassSlider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.gbandszxc.yuuka.data.repository.BrowserSettings
import com.github.gbandszxc.yuuka.data.repository.HomeTextColor
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun WallpaperControls(
    path: String?,
    settings: BrowserSettings,
    onSave: suspend (ByteArray?, Int, HomeTextColor) -> Unit,
    onClear: suspend () -> Unit,
    onShowToast: (String) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    var preview by remember(path) { mutableStateOf(false) }
    var clearing by remember(path) { mutableStateOf(false) }
    val pick = rememberImagePicker(
        settings = settings,
        previewPath = path.takeIf { preview },
        onClose = { preview = false },
        onShowToast = onShowToast,
    ) { bytes, opacity, color ->
        onSave(bytes, opacity, color)
        onShowToast("主页壁纸已更新")
    }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("壁纸", color = colors.textPrimary, style = YuukaType.bodyMedium, modifier = Modifier.weight(1f))
        if (path != null) {
            ValueChip("预览", Modifier.clip(YuukaShapes.pill).clickable { preview = true }, colors.accentSoft, colors.accent)
        }
        ValueChip(if (path != null) "更换" else "选择图片", Modifier.clip(YuukaShapes.pill).clickable(onClick = pick))
        if (path != null) {
            ValueChip("清除", Modifier.clip(YuukaShapes.pill).clickable { clearing = true }, colors.dangerSoft, colors.danger)
        }
    }
    if (clearing) {
        DeleteConfirmDialog(
            title = "清除主页壁纸？",
            name = "恢复默认背景",
            onDismiss = { clearing = false },
            onConfirm = {
                clearing = false
                scope.launch {
                    onClear()
                    onShowToast("已恢复默认背景")
                }
            },
            confirmLabel = "清除",
        )
    }
}

@Composable
internal fun rememberAvatarPicker(onSave: suspend (ByteArray) -> Unit): () -> Unit {
    val context = LocalContext.current
    return rememberImagePicker(onShowToast = {
        (context.applicationContext as com.github.gbandszxc.yuuka.YuukaApp).showToast(it)
    }) { bytes, _, _ -> onSave(checkNotNull(bytes)) }
}

internal suspend fun decodeHomeImage(source: () -> ImageDecoder.Source): Bitmap? = withContext(Dispatchers.IO) {
    runCatching {
        ImageDecoder.decodeBitmap(source()) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val (w, h) = info.size.width to info.size.height
            val scale = minOf(1f, 2400f / maxOf(w, h))
            decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
        }
    }.getOrNull()
}

@Composable
private fun rememberImagePicker(
    settings: BrowserSettings? = null,
    previewPath: String? = null,
    onClose: () -> Unit = {},
    onShowToast: (String) -> Unit,
    onSave: suspend (ByteArray?, Int, HomeTextColor) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by remember(previewPath) { mutableStateOf<Bitmap?>(null) }
    suspend fun open(source: () -> ImageDecoder.Source) {
        image = decodeHomeImage(source)
        if (image == null) {
            onClose()
            onShowToast("无法读取图片，请更换图片重试")
        }
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch { open { ImageDecoder.createSource(context.contentResolver, uri) } }
    }
    LaunchedEffect(previewPath) {
        if (previewPath != null) open { ImageDecoder.createSource(File(previewPath)) }
    }
    image?.let { bitmap ->
        ImageCrop(bitmap, settings, previewPath != null, onDismiss = { image = null; onClose() }) { bytes, opacity, mode ->
            onSave(bytes, opacity, mode)
            image = null
            onClose()
        }
    }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

internal fun Bitmap.homeTextColor(
    mode: HomeTextColor,
    background: Color,
    opacity: Int,
    left: Int = 0,
    top: Int = 0,
    w: Int = width,
    h: Int = height,
): Color {
    if (mode != HomeTextColor.Auto) return if (mode == HomeTextColor.Light) Color.White else Color.Black
    var luminance = 0f
    for (row in 4..8) {
        for (col in 1..9) {
            val pixel = Color(getPixel(left + w * col / 10, top + h * row / 10))
            luminance += pixel.copy(alpha = pixel.alpha * opacity / 100f).compositeOver(background).luminance()
        }
    }
    return if (luminance / 45 < 0.179f) Color.White else Color.Black
}

@Composable
private fun ImageCrop(
    bitmap: Bitmap,
    settings: BrowserSettings?,
    preview: Boolean,
    onDismiss: () -> Unit,
    onSave: suspend (ByteArray?, Int, HomeTextColor) -> Unit,
) {
    val avatar = settings == null
    val window = LocalWindowInfo.current.containerSize
    if (window.width == 0 || window.height == 0) return
    val shortWindow = with(LocalDensity.current) { window.height.toDp() < 440.dp }
    val aspect = if (avatar) 1f else window.width.toFloat() / window.height
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val baseWidth = minOf(bitmap.width.toFloat(), bitmap.height * aspect)
    var zoom by remember(aspect) { mutableFloatStateOf(1f) }
    var center by remember(aspect) { mutableStateOf(Offset(bitmap.width / 2f, bitmap.height / 2f)) }
    var opacity by remember { mutableIntStateOf(settings?.homeWallpaperOpacity ?: 100) }
    var mode by remember { mutableStateOf(settings?.homeTextColor ?: HomeTextColor.Auto) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val width = (baseWidth / zoom).roundToInt().coerceIn(1, bitmap.width)
    val height = (baseWidth / aspect / zoom).roundToInt().coerceIn(1, bitmap.height)
    val left = (center.x - width / 2f).roundToInt().coerceIn(0, bitmap.width - width)
    val top = (center.y - height / 2f).roundToInt().coerceIn(0, bitmap.height - height)

    fun setCrop(next: Float, moved: Offset) {
        val dx = baseWidth / next / 2f
        val dy = (dx / aspect).coerceAtMost(bitmap.height / 2f)
        center = Offset(
            moved.x.coerceIn(dx, bitmap.width - dx),
            moved.y.coerceIn(dy, bitmap.height - dy),
        )
        zoom = next
    }

    Dialog(
        onDismissRequest = { if (!saving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            Modifier.fillMaxSize().background(colors.canvas).safeDrawingPadding()
                .then(if (shortWindow) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val title = when {
                failed -> "保存失败，请重试"
                avatar -> "裁切头像"
                else -> "壁纸预览"
            }
            Text(title, color = colors.textPrimary, style = YuukaType.headline)
            val previewSize = if (shortWindow) Modifier.height(172.dp) else Modifier.weight(1f)
            Box(previewSize.fillMaxWidth(), contentAlignment = Alignment.Center) {
                Box(Modifier.aspectRatio(aspect)) {
                    Canvas(
                        Modifier.matchParentSize().border(1.dp, colors.outline)
                            .pointerInput(bitmap, aspect, saving) {
                                if (saving) return@pointerInput
                                detectTransformGestures { focus, pan, factor, _ ->
                                    val next = (zoom * factor).coerceIn(1f, 8f)
                                    val half = Offset(size.width / 2f, size.height / 2f)
                                    val scale = baseWidth / size.width
                                    val point = center + (focus - half) * (scale / zoom)
                                    val moved = point - (focus - half + pan) * (scale / next)
                                    setCrop(next, moved)
                                }
                            },
                    ) {
                        drawImage(
                            image, srcOffset = IntOffset(left, top), srcSize = IntSize(width, height),
                            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
                            alpha = opacity / 100f,
                        )
                        if (avatar) drawAvatarMask()
                    }
                    if (!avatar) {
                        val tint = remember(mode, colors.canvas, opacity, left, top, width, height) {
                            bitmap.homeTextColor(mode, colors.canvas, opacity, left, top, width, height)
                        }
                        Text(
                            "书签     历史",
                            color = tint,
                            style = YuukaType.label,
                            modifier = Modifier.align(Alignment.Center).fillMaxHeight(0.32f).wrapContentHeight(Alignment.Bottom),
                        )
                    }
                }
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("缩放", color = colors.textPrimary, style = YuukaType.bodyMedium)
                GlassSlider(
                    value = zoom,
                    valueRange = 1f..8f,
                    onValueChange = { setCrop(it, center) },
                    enabled = !saving,
                    modifier = Modifier.weight(1f),
                )
                Text("${(zoom * 100).roundToInt()}%", color = colors.textSecondary, style = YuukaType.label)
            }
            if (!avatar) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("不透明度", color = colors.textPrimary, style = YuukaType.bodyMedium)
                    GlassSlider(
                        value = opacity.toFloat(),
                        valueRange = 0f..100f,
                        onValueChange = { opacity = it.roundToInt() },
                        enabled = !saving,
                        modifier = Modifier.weight(1f),
                    )
                    Text("$opacity%", color = colors.textSecondary, style = YuukaType.label)
                }
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("文字颜色", color = colors.textPrimary, style = YuukaType.bodyMedium)
                    GlassSegmentedPill(
                        options = HomeTextColor.entries,
                        selected = mode,
                        labelOf = { it.label },
                        onSelect = { if (!saving) mode = it },
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassButton("取消", onDismiss, Modifier.weight(1f), GlassButtonTone.Tonal, enabled = !saving)
                GlassButton("应用", modifier = Modifier.weight(1f), enabled = !saving, onClick = {
                    saving = true
                    scope.launch {
                        try {
                            val unchanged = preview && zoom == 1f &&
                                center == Offset(bitmap.width / 2f, bitmap.height / 2f)
                            val bytes = if (unchanged) null else withContext(Dispatchers.Default) {
                                val crop = Bitmap.createBitmap(bitmap, left, top, width, height)
                                val output = if (avatar) Bitmap.createScaledBitmap(crop, 200, 200, true) else crop
                                val format = if (avatar) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.JPEG
                                ByteArrayOutputStream().use {
                                    if (!output.compress(format, 92, it)) throw java.io.IOException()
                                    it.toByteArray()
                                }
                            }
                            onSave(bytes, opacity, mode)
                        } catch (error: kotlinx.coroutines.CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            failed = true
                        } finally {
                            saving = false
                        }
                    }
                })
            }
        }
    }
}

private fun DrawScope.drawAvatarMask() {
    val bounds = Rect(Offset.Zero, size)
    val mask = Path().apply {
        fillType = PathFillType.EvenOdd
        addRect(bounds)
        addOval(bounds)
    }
    drawPath(mask, Color.Gray.copy(alpha = 0.72f))
    drawCircle(Color.White, style = Stroke(1.dp.toPx()))
    val grid = Color.White.copy(alpha = 0.65f)
    for (i in 1..2) {
        val p = size.width * i / 3
        drawLine(grid, Offset(p, 0f), Offset(p, size.height), 0.75.dp.toPx())
        drawLine(grid, Offset(0f, p), Offset(size.width, p), 0.75.dp.toPx())
    }
}
