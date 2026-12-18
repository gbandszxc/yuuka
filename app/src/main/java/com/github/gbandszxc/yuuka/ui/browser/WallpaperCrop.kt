package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import java.io.ByteArrayOutputStream
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun rememberWallpaperPicker(
    initialOpacity: Int,
    onSave: suspend (ByteArray, Int) -> Unit,
    onShowToast: (String) -> Unit,
): () -> Unit {
    return rememberImagePicker(initialOpacity, avatar = false, onShowToast) { bytes, opacity ->
        onSave(bytes, opacity)
        onShowToast("主页壁纸已更新")
    }
}

@Composable
internal fun rememberAvatarPicker(onSave: suspend (ByteArray) -> Unit): () -> Unit {
    val context = LocalContext.current
    return rememberImagePicker(100, avatar = true, onShowToast = {
        android.widget.Toast.makeText(context, it, android.widget.Toast.LENGTH_SHORT).show()
    }) { bytes, _ -> onSave(bytes) }
}

@Composable
private fun rememberImagePicker(
    initialOpacity: Int,
    avatar: Boolean,
    onShowToast: (String) -> Unit,
    onSave: suspend (ByteArray, Int) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var image by remember { mutableStateOf<Bitmap?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) scope.launch {
            image = withContext(Dispatchers.IO) {
                runCatching {
                    ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                        val (w, h) = info.size.width to info.size.height
                        val scale = minOf(1f, 2400f / maxOf(w, h))
                        decoder.setTargetSize((w * scale).roundToInt().coerceAtLeast(1), (h * scale).roundToInt().coerceAtLeast(1))
                    }
                }.getOrNull()
            }
            if (image == null) onShowToast("无法读取图片，请更换图片重试")
        }
    }
    image?.let { bitmap ->
        ImageCrop(bitmap, avatar, initialOpacity, onDismiss = { image = null }) { bytes, opacity ->
            onSave(bytes, opacity)
            image = null
        }
    }
    return { launcher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
}

@Composable
internal fun WallpaperOpacity(value: Int, onPreview: (Int) -> Unit = {}, onCommit: (Int) -> Unit) {
    val colors = LocalYuukaColors.current
    var draft by remember(value) { mutableIntStateOf(value) }
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("不透明度", color = colors.textPrimary, style = YuukaType.bodyMedium)
        Slider(
            value = draft.toFloat(),
            valueRange = 0f..100f,
            onValueChange = {
                draft = it.roundToInt()
                onPreview(draft)
            },
            onValueChangeFinished = { onCommit(draft) },
            modifier = Modifier.weight(1f),
        )
        Text("$draft%", color = colors.textSecondary, style = YuukaType.label)
    }
}

@Composable
private fun ImageCrop(
    bitmap: Bitmap,
    avatar: Boolean,
    initialOpacity: Int,
    onDismiss: () -> Unit,
    onSave: suspend (ByteArray, Int) -> Unit,
) {
    val window = LocalWindowInfo.current.containerSize
    if (window.width == 0 || window.height == 0) return
    val aspect = if (avatar) 1f else window.width.toFloat() / window.height
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    val image = remember(bitmap) { bitmap.asImageBitmap() }
    val baseWidth = minOf(bitmap.width.toFloat(), bitmap.height * aspect)
    var zoom by remember(aspect) { mutableFloatStateOf(1f) }
    var center by remember(aspect) { mutableStateOf(Offset(bitmap.width / 2f, bitmap.height / 2f)) }
    var opacity by remember { mutableIntStateOf(initialOpacity) }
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
            Modifier.fillMaxSize().background(colors.canvas).safeDrawingPadding().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val title = when {
                failed -> "保存失败，请重试"
                avatar -> "裁切头像"
                else -> "裁切壁纸"
            }
            Text(title, color = colors.textPrimary, style = YuukaType.headline)
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Canvas(
                    Modifier.aspectRatio(aspect).border(1.dp, colors.outline)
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
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("缩放", color = colors.textPrimary, style = YuukaType.bodyMedium)
                Slider(
                    value = zoom,
                    valueRange = 1f..8f,
                    onValueChange = { setCrop(it, center) },
                    enabled = !saving,
                    modifier = Modifier.weight(1f),
                )
                Text("${(zoom * 100).roundToInt()}%", color = colors.textSecondary, style = YuukaType.label)
            }
            if (!avatar) WallpaperOpacity(opacity, onPreview = { opacity = it }) { opacity = it }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GlassButton("取消", onDismiss, Modifier.weight(1f), GlassButtonTone.Tonal, enabled = !saving)
                GlassButton("应用", modifier = Modifier.weight(1f), enabled = !saving, onClick = {
                    saving = true
                    scope.launch {
                        try {
                            val bytes = withContext(Dispatchers.Default) {
                                val crop = Bitmap.createBitmap(bitmap, left, top, width, height)
                                val output = if (avatar) Bitmap.createScaledBitmap(crop, 200, 200, true) else crop
                                val format = if (avatar) Bitmap.CompressFormat.WEBP_LOSSY else Bitmap.CompressFormat.JPEG
                                ByteArrayOutputStream().use {
                                    if (!output.compress(format, 92, it)) throw java.io.IOException()
                                    it.toByteArray()
                                }
                            }
                            onSave(bytes, opacity)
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
