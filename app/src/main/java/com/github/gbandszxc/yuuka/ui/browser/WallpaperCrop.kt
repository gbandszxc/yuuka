package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.Bitmap
import android.graphics.ImageDecoder
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Icon
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.vector.ImageVector
import com.github.gbandszxc.yuuka.data.repository.HomeStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.github.gbandszxc.yuuka.data.repository.BrowserSettings
import com.github.gbandszxc.yuuka.data.repository.HomeTextColor
import com.github.gbandszxc.yuuka.data.repository.WallpaperEdit
import com.github.gbandszxc.yuuka.data.repository.WallpaperFrame
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceActions
import com.github.gbandszxc.yuuka.ui.BrowserWorkspaceState
import com.github.gbandszxc.yuuka.ui.components.DeleteConfirmDialog
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassCircleButton
import com.github.gbandszxc.yuuka.ui.components.GlassSegmentedPill
import com.github.gbandszxc.yuuka.ui.components.GlassSlider
import com.github.gbandszxc.yuuka.ui.components.GlassSwitch
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

internal fun HomeTextColor.onCanvas(default: Color): Color = when (this) {
    HomeTextColor.Auto -> default
    HomeTextColor.Light -> Color.White
    HomeTextColor.Dark -> Color.Black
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
    if (mode != HomeTextColor.Auto) return mode.onCanvas(background)
    var luminance = 0f
    for (row in 4..8) {
        for (col in 1..9) {
            val pixel = Color(getPixel(left + w * col / 10, top + h * row / 10))
            luminance += pixel.copy(alpha = pixel.alpha * opacity / 100f).compositeOver(background).luminance()
        }
    }
    return if (luminance / 45 < 0.179f) Color.White else Color.Black
}

private class CropSelection(val bitmap: Bitmap, private val aspect: Float, initial: WallpaperFrame? = null) {
    val image = bitmap.asImageBitmap()
    private val baseWidth = minOf(bitmap.width.toFloat(), bitmap.height * aspect)
    private val origin = Offset(bitmap.width / 2f, bitmap.height / 2f)
    private var center by mutableStateOf(origin)
    var zoom by mutableFloatStateOf(1f)
        private set
    init {
        if (initial != null) setZoom(initial.zoom, Offset(initial.x * bitmap.width, initial.y * bitmap.height))
    }

    private val frame get() = WallpaperFrame(zoom, center.x / bitmap.width, center.y / bitmap.height)
    private val start = frame
    val unchanged get() = frame == start
    val width get() = (baseWidth / zoom).roundToInt().coerceIn(1, bitmap.width)
    val height get() = (baseWidth / aspect / zoom).roundToInt().coerceIn(1, bitmap.height)
    val left get() = (center.x - width / 2f).roundToInt().coerceIn(0, bitmap.width - width)
    val top get() = (center.y - height / 2f).roundToInt().coerceIn(0, bitmap.height - height)

    fun setZoom(next: Float, moved: Offset = center) {
        val dx = (baseWidth / next / 2f).coerceAtMost(origin.x)
        val dy = (dx / aspect).coerceAtMost(origin.y)
        center = Offset(
            moved.x.coerceIn(dx, bitmap.width - dx),
            moved.y.coerceIn(dy, bitmap.height - dy),
        )
        zoom = next
    }

    fun reset() = setZoom(1f, origin)

    fun moveTo(horizontal: Boolean, position: Int) {
        val moved = if (horizontal) Offset(position + width / 2f, center.y) else Offset(center.x, position + height / 2f)
        setZoom(zoom, moved)
    }

    fun transform(focus: Offset, pan: Offset, factor: Float, size: IntSize) {
        val next = (zoom * factor).coerceIn(1f, 8f)
        val half = Offset(size.width / 2f, size.height / 2f)
        val scale = baseWidth / size.width
        val point = center + (focus - half) * (scale / zoom)
        setZoom(next, point - (focus - half + pan) * (scale / next))
    }

    private fun cropped() = Bitmap.createBitmap(bitmap, left, top, width, height)

    suspend fun encodeAvatar(): ByteArray = withContext(Dispatchers.Default) {
        Bitmap.createScaledBitmap(cropped(), 200, 200, true).encode(Bitmap.CompressFormat.WEBP_LOSSY)
    }

    suspend fun encodeWallpaper(includeSource: Boolean, background: Color): WallpaperEdit = withContext(Dispatchers.Default) {
        val source = if (bitmap.hasAlpha()) {
            Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888).also {
                val canvas = android.graphics.Canvas(it)
                canvas.drawColor(background.toArgb())
                canvas.drawBitmap(bitmap, 0f, 0f, null)
            }
        } else bitmap
        val selection = Bitmap.createBitmap(source, left, top, width, height)
        WallpaperEdit(selection.encode(), if (includeSource) source.encode() else null, frame)
    }

    private fun Bitmap.encode(format: Bitmap.CompressFormat = Bitmap.CompressFormat.JPEG) =
        ByteArrayOutputStream().use {
            if (!compress(format, 92, it)) throw java.io.IOException()
            it.toByteArray()
        }
}

@Composable
private fun CropImage(crop: CropSelection, opacity: Int = 100, avatar: Boolean = false) {
    Canvas(Modifier.fillMaxSize()) {
        drawImage(
            crop.image, srcOffset = IntOffset(crop.left, crop.top), srcSize = IntSize(crop.width, crop.height),
            dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()),
            alpha = opacity / 100f,
        )
        if (avatar) drawAvatarMask()
    }
}

@Composable
private fun SliderRow(
    value: Float,
    opacity: Boolean = false,
    enabled: Boolean,
    onChange: (Float) -> Unit,
) {
    val colors = LocalYuukaColors.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        val label = if (opacity) "不透明度" else "缩放"
        val percent = if (opacity) value.roundToInt() else (value * 100).roundToInt()
        GlassSlider(
            value, onChange, if (opacity) 0f..100f else 1f..8f,
            lowIcon = if (opacity) YuukaIcons.SunDim else YuukaIcons.ZoomOut,
            highIcon = if (opacity) YuukaIcons.Sun else YuukaIcons.ZoomIn,
            modifier = Modifier.weight(1f).semantics { contentDescription = label },
            enabled = enabled,
        )
        Text("$percent%", color = colors.textSecondary, style = YuukaType.label,
            textAlign = TextAlign.End, modifier = Modifier.width(54.dp))
    }
}

@Composable
internal fun rememberAvatarPicker(
    title: String = "裁切头像",
    allowUrl: Boolean = false,
    onSave: suspend (ByteArray) -> Unit,
): () -> Unit {
    var crop by remember { mutableStateOf<CropSelection?>(null) }
    val pick = rememberImagePicker(allowUrl) { crop = CropSelection(it, 1f) }
    crop?.let { selected ->
        val colors = LocalYuukaColors.current
        val scope = rememberCoroutineScope()
        var saving by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        Dialog(
            onDismissRequest = { if (!saving) crop = null },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Column(
                Modifier.fillMaxSize().background(colors.canvas).safeDrawingPadding().padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(if (failed) "保存失败，请重试" else title, color = colors.textPrimary, style = YuukaType.headline)
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Box(Modifier.aspectRatio(1f).pointerInput(selected, saving) {
                        if (!saving) detectTransformGestures { focus, pan, factor, _ ->
                            selected.transform(focus, pan, factor, size)
                        }
                    }) {
                        CropImage(selected, avatar = true)
                    }
                }
                SliderRow(selected.zoom, enabled = !saving) { selected.setZoom(it) }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    GlassButton("取消", { crop = null }, Modifier.weight(1f), GlassButtonTone.Tonal, enabled = !saving)
                    GlassButton("应用", modifier = Modifier.weight(1f), enabled = !saving, onClick = {
                        saving = true
                        scope.launch {
                            try {
                                onSave(selected.encodeAvatar())
                                crop = null
                            } catch (error: kotlinx.coroutines.CancellationException) {
                                throw error
                            } catch (_: Exception) {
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
    return pick
}

@Composable
internal fun HomeEditor(
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    onDismiss: () -> Unit,
    source: File,
    onSave: suspend (BrowserSettings, WallpaperEdit?, Boolean) -> Unit,
) {
    val window = LocalWindowInfo.current.containerSize
    if (window.width == 0 || window.height == 0) return
    val aspect = window.width.toFloat() / window.height
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    var draft by remember { mutableStateOf(state.settings) }
    val path = remember { state.homeWallpaperPath }
    var loading by remember { mutableStateOf(path != null) }
    var saving by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var tool by remember { mutableStateOf<HomeTool?>(null) }
    var expanded by remember { mutableStateOf(false) }
    var restoredFrame by remember { mutableStateOf<WallpaperFrame?>(null) }
    var original by remember { mutableStateOf<Bitmap?>(null) }
    var image by remember { mutableStateOf<Bitmap?>(null) }
    var removing by remember { mutableStateOf(false) }
    var removed by remember { mutableStateOf(false) }
    LaunchedEffect(path) {
        if (path != null) {
            val frame = draft.homeWallpaperFrame
            val full = frame?.let { decodeHomeImage { ImageDecoder.createSource(source) } }
            if (full != null) restoredFrame = frame
            original = full ?: decodeHomeImage { ImageDecoder.createSource(File(path)) }
            image = original
            loading = false
        }
    }
    val pick = rememberImagePicker {
        if (image == null) draft = draft.copy(homeWallpaperOpacity = 100)
        tool = HomeTool.Wallpaper
        image = it
        removed = false
    }
    val crop = remember(image, aspect) {
        image?.let { CropSelection(it, aspect, restoredFrame.takeIf { image === original }) }
    }
    val enabled = !loading && !saving
    val close = { if (expanded) expanded = false else if (!saving) onDismiss() }
    val insets = WindowInsets.safeDrawing.asPaddingValues()
    Dialog(
        onDismissRequest = { if (!expanded && tool != null) tool = null else close() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = LocalView.current
        val darkIcons = if (expanded && crop != null) {
            crop.bitmap.homeTextColor(HomeTextColor.Auto, colors.canvas, draft.homeWallpaperOpacity,
                crop.left, crop.top, crop.width, crop.height) == Color.Black
        } else !colors.isDark
        LaunchedEffect(view, darkIcons) {
            val dialog = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            WindowCompat.getInsetsController(dialog, view).isAppearanceLightStatusBars = darkIcons
        }
        if (expanded) {
            Box(Modifier.fillMaxSize()) {
                HomePreview(state, actions, draft, crop, aspect, window.width, enabled, insets, expanded = true)
                GlassCircleButton(YuukaIcons.Shrink, "返回调整", { expanded = false },
                    modifier = Modifier.align(Alignment.TopStart).safeDrawingPadding().padding(12.dp))
            }
            return@Dialog
        }
        Column(Modifier.fillMaxSize().yuukaCanvasBackdrop().safeDrawingPadding()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text("取消", color = colors.textSecondary, style = YuukaType.bodyMedium,
                    modifier = Modifier.clip(YuukaShapes.pill).clickable(enabled = !saving, onClick = close)
                        .padding(horizontal = 16.dp, vertical = 14.dp))
                Text(if (failed) "保存失败，请重试" else "主页编辑", color = colors.textPrimary, style = YuukaType.title,
                    textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                GlassCircleButton(YuukaIcons.Expand, "全屏预览", { expanded = true },
                    enabled = enabled, size = 36.dp, shadowElevation = 3.dp)
                Spacer(Modifier.width(4.dp))
                GlassButton("应用", enabled = enabled, onClick = {
                    saving = true
                    scope.launch {
                        try {
                            val edit = crop?.takeUnless { it.bitmap === original && it.unchanged }
                                ?.encodeWallpaper(includeSource = image !== original || restoredFrame == null, background = colors.canvas)
                            onSave(draft, edit, removed)
                            onDismiss()
                            actions.onShowToast("主页已更新")
                        } catch (error: kotlinx.coroutines.CancellationException) {
                            throw error
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            saving = false
                        }
                    }
                })
            }
            BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 8.dp)) {
                val sideBySide = maxWidth >= 600.dp || maxWidth > maxHeight
                val preview: @Composable (Modifier) -> Unit = { modifier ->
                    Box(modifier, contentAlignment = Alignment.Center) {
                        if (loading) CircularProgressIndicator(color = colors.accent)
                        else HomePreview(state, actions, draft, crop, aspect, window.width, enabled, insets)
                    }
                }
                val controls: @Composable (Modifier) -> Unit = { modifier ->
                    Column(modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tool?.let { selected ->
                            HomeParameters(selected, crop, draft, enabled) { if (enabled) draft = it }
                        }
                        HomeTools(tool, enabled) {
                            if (it == HomeTool.Wallpaper && crop == null) pick()
                            else tool = if (it == tool) null else it
                        }
                        if (crop == null) {
                            GlassButton(if (path != null && !removed && !loading) "壁纸无法读取，重新选择" else "选择壁纸",
                                pick, Modifier.fillMaxWidth(), enabled = enabled, leadingIcon = YuukaIcons.Image)
                        }
                        if (crop != null || (path != null && !removed && !loading)) {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                if (crop != null) GlassButton("更换图片", pick, Modifier.weight(1f), GlassButtonTone.Tonal, enabled)
                                GlassButton("移除图片", { removing = true }, Modifier.weight(1f), GlassButtonTone.Danger, enabled)
                            }
                        }
                    }
                }
                if (sideBySide) {
                    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(18.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        preview(Modifier.weight(1f))
                        controls(Modifier.widthIn(max = minOf(this@BoxWithConstraints.maxWidth * 0.48f, 420.dp)).fillMaxWidth())
                    }
                } else {
                    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        preview(Modifier.fillMaxWidth().weight(1f))
                        controls(Modifier.fillMaxWidth().heightIn(max = this@BoxWithConstraints.maxHeight * 0.56f))
                    }
                }
            }
        }
        if (removing) {
            DeleteConfirmDialog(
                title = "移除主页壁纸？",
                name = "应用后恢复默认背景",
                onDismiss = { removing = false },
                onConfirm = {
                    removing = false
                    removed = true
                    tool = null
                    draft = draft.copy(homeTextColor = HomeTextColor.Auto, homeWallpaperOpacity = 100)
                    image = null
                },
                confirmLabel = "移除",
            )
        }
    }
}

private enum class HomeTool(val label: String, val icon: ImageVector) {
    Wallpaper("壁纸", YuukaIcons.Image),
    Search("搜索框", YuukaIcons.Search),
    Icons("图标", YuukaIcons.Bookmark),
    Text("文字", YuukaIcons.TextSize),
    Logo("Logo", YuukaIcons.MotionWave),
}

private enum class HomeItem(val label: String, val tool: HomeTool) {
    Zoom("缩放", HomeTool.Wallpaper),
    Opacity("不透明度", HomeTool.Wallpaper),
    Horizontal("水平", HomeTool.Wallpaper),
    Vertical("垂直", HomeTool.Wallpaper),
    Radius("圆角", HomeTool.Search),
    Fill("不透明度", HomeTool.Search),
    Height("高度", HomeTool.Search),
    Width("宽度", HomeTool.Search),
    Rim("描边", HomeTool.Search),
    Columns("每行图标", HomeTool.Icons),
    Rows("每页行数", HomeTool.Icons),
    Size("大小", HomeTool.Icons),
    Corners("圆角", HomeTool.Icons),
    Color("颜色", HomeTool.Text),
    SearchFont("搜索字号", HomeTool.Text),
    LabelFont("图标字号", HomeTool.Text),
    ShowLogo("显示", HomeTool.Logo),
    LogoSize("大小", HomeTool.Logo),
    LogoOpacity("不透明度", HomeTool.Logo),
}

@Composable
private fun HomeTools(selected: HomeTool?, enabled: Boolean, onSelect: (HomeTool) -> Unit) {
    val colors = LocalYuukaColors.current
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        HomeTool.entries.forEach { tool ->
            val active = selected == tool
            val tint = if (active) colors.accent else colors.textSecondary
            Column(
                Modifier.weight(1f).clip(YuukaShapes.control)
                    .background(if (active) colors.accentSoft else Color.Transparent)
                    .selectable(selected = active, enabled = enabled, role = Role.Tab) { onSelect(tool) }
                    .padding(vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(tool.icon, null, Modifier.size(20.dp), tint)
                Text(tool.label, style = YuukaType.label, color = tint)
            }
        }
    }
}

@Composable
private fun HomeParameters(
    tool: HomeTool,
    crop: CropSelection?,
    draft: BrowserSettings,
    enabled: Boolean,
    onChange: (BrowserSettings) -> Unit,
) {
    val colors = LocalYuukaColors.current
    val options = remember(tool) { HomeItem.entries.filter { it.tool == tool } }
    var item by remember(tool) { mutableStateOf(options.first()) }
    val style = draft.homeStyle
    fun update(next: HomeStyle) = onChange(draft.copy(homeStyle = next))
    GlassCard(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val width = maxWidth / options.size
            Row(Modifier.horizontalScroll(rememberScrollState())) {
                options.forEach { option ->
                    val active = item == option
                    Box(
                        Modifier.widthIn(min = maxOf(width, 48.dp)).heightIn(min = 48.dp)
                            .clip(YuukaShapes.control)
                            .selectable(selected = active, enabled = enabled, role = Role.Tab) { item = option }
                            .padding(horizontal = 6.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(option.label, style = YuukaType.label, color = if (active) colors.accent else colors.textSecondary)
                    }
                }
            }
        }
        Box(Modifier.fillMaxWidth().heightIn(min = 48.dp), contentAlignment = Alignment.Center) {
            when (item) {
                HomeItem.Zoom -> if (crop != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            SliderRow(crop.zoom, enabled = enabled) { crop.setZoom(it) }
                        }
                        GlassCircleButton(YuukaIcons.Refresh, "重置选区", { crop.reset() }, enabled = enabled, shadowElevation = 2.dp)
                    }
                }
                HomeItem.Opacity -> SliderRow(draft.homeWallpaperOpacity.toFloat(), opacity = true, enabled = enabled) {
                    onChange(draft.copy(homeWallpaperOpacity = it.roundToInt()))
                }
                HomeItem.Horizontal, HomeItem.Vertical -> if (crop != null) {
                    val horizontal = item == HomeItem.Horizontal
                    val travel = if (horizontal) crop.bitmap.width - crop.width else crop.bitmap.height - crop.height
                    val position = if (horizontal) crop.left else crop.top
                    if (travel == 0) {
                        Text("放大后可移动", color = colors.textSecondary, style = YuukaType.bodyMedium)
                    } else {
                        HomeSlider(item, position, 0..travel, "${(position * 100f / travel).roundToInt()}%", enabled) {
                            crop.moveTo(horizontal, it)
                        }
                    }
                }
                HomeItem.Radius -> HomeSlider(item, style.searchRadius, 0..100, "${style.searchRadius}%", enabled) {
                    update(style.copy(searchRadius = it))
                }
                HomeItem.Fill -> HomeSlider(item, style.searchOpacity, 0..100, "${style.searchOpacity}%", enabled) {
                    update(style.copy(searchOpacity = it))
                }
                HomeItem.Height -> HomeSlider(item, style.searchHeight, 48..76, "${style.searchHeight} dp", enabled) {
                    update(style.copy(searchHeight = it))
                }
                HomeItem.Width -> HomeSlider(item, style.searchWidth, 60..100, "${style.searchWidth}%", enabled) {
                    update(style.copy(searchWidth = it))
                }
                HomeItem.Rim -> HomeSlider(item, style.searchRim, 0..30, "${style.searchRim / 10f} dp", enabled) {
                    update(style.copy(searchRim = it))
                }
                HomeItem.Columns -> GlassSegmentedPill(listOf(4, 5, 6), draft.homeGridColumns, { "$it 列" },
                    { onChange(draft.copy(homeGridColumns = it)) }, Modifier.fillMaxWidth())
                HomeItem.Rows -> GlassSegmentedPill(listOf(3, 4), draft.homeGridRows, { "$it 行" },
                    { onChange(draft.copy(homeGridRows = it)) }, Modifier.fillMaxWidth())
                HomeItem.Size -> HomeSlider(item, style.iconSize, 32..56, "${style.iconSize} dp", enabled) {
                    update(style.copy(iconSize = it))
                }
                HomeItem.Corners -> HomeSlider(item, style.iconRadius, 0..100, "${style.iconRadius}%", enabled) {
                    update(style.copy(iconRadius = it))
                }
                HomeItem.Color -> GlassSegmentedPill(HomeTextColor.entries, draft.homeTextColor, { it.label },
                    { onChange(draft.copy(homeTextColor = it)) }, Modifier.fillMaxWidth())
                HomeItem.SearchFont -> HomeSlider(item, style.searchFontSize, 12..22, "${style.searchFontSize} sp", enabled) {
                    update(style.copy(searchFontSize = it))
                }
                HomeItem.LabelFont -> HomeSlider(item, style.labelSize, 10..16, "${style.labelSize} sp", enabled) {
                    update(style.copy(labelSize = it))
                }
                HomeItem.ShowLogo -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("显示主页 Logo", style = YuukaType.bodyMedium, color = colors.textPrimary, modifier = Modifier.weight(1f))
                    GlassSwitch(draft.homeShowLogo, { onChange(draft.copy(homeShowLogo = it)) }, enabled = enabled)
                }
                HomeItem.LogoSize -> HomeSlider(item, style.logoSize, 32..96, "${style.logoSize} dp", enabled) {
                    update(style.copy(logoSize = it))
                }
                HomeItem.LogoOpacity -> HomeSlider(item, style.logoOpacity, 0..100, "${style.logoOpacity}%", enabled) {
                    update(style.copy(logoOpacity = it))
                }
            }
        }
    }
}

@Composable
private fun HomeSlider(
    item: HomeItem,
    value: Int,
    range: IntRange,
    display: String,
    enabled: Boolean,
    onChange: (Int) -> Unit,
) {
    val opacity = item == HomeItem.Fill || item == HomeItem.LogoOpacity
    Row(verticalAlignment = Alignment.CenterVertically) {
        GlassSlider(
            value.toFloat(), { onChange(it.roundToInt()) }, range.first.toFloat()..range.last.toFloat(),
            lowIcon = if (opacity) YuukaIcons.SunDim else YuukaIcons.Shrink,
            highIcon = if (opacity) YuukaIcons.Sun else YuukaIcons.Expand,
            enabled = enabled,
            modifier = Modifier.weight(1f).semantics { contentDescription = item.label },
        )
        Text(display, color = LocalYuukaColors.current.textSecondary, style = YuukaType.label,
            textAlign = TextAlign.End, modifier = Modifier.widthIn(min = 64.dp))
    }
}

@Composable
private fun HomePreview(
    state: BrowserWorkspaceState,
    actions: BrowserWorkspaceActions,
    draft: BrowserSettings,
    crop: CropSelection?,
    aspect: Float,
    screenWidth: Int,
    enabled: Boolean,
    insets: PaddingValues,
    expanded: Boolean = false,
) {
    val colors = LocalYuukaColors.current
    val opacity = draft.homeWallpaperOpacity
    val tint = crop?.run {
        bitmap.homeTextColor(draft.homeTextColor, colors.canvas, opacity, left, top, width, height)
    } ?: draft.homeTextColor.onCanvas(colors.textPrimary)
    val preview = state.copy(settings = draft, activeTab = state.activeTab?.copy(isHome = true),
        homeWallpaperPath = state.homeWallpaperPath.takeIf { crop != null })
    BoxWithConstraints(
        Modifier.aspectRatio(aspect)
            .then(if (expanded) Modifier else Modifier.clip(YuukaShapes.card).border(1.dp, colors.outline, YuukaShapes.card))
            .clearAndSetSemantics { contentDescription = "主页预览" },
    ) {
        val density = LocalDensity.current
        val scale = constraints.maxWidth.toFloat() / screenWidth
        val top = insets.calculateTopPadding()
        val bottom = insets.calculateBottomPadding()
        CompositionLocalProvider(LocalDensity provides Density(density.density * scale, density.fontScale)) {
            HomePage(
                wallpaper = crop?.bitmap,
                contentColor = tint,
                state = preview,
                onOpenOmnibox = {},
                onOpenHomeCustomize = {},
                actions = actions,
                previewImage = { if (crop != null) CropImage(crop, opacity) },
                previewInsets = PaddingValues(top = top, bottom = bottom),
            )
            if (state.isCompactWidth) {
                Box(Modifier.align(Alignment.BottomCenter).padding(bottom = if (expanded) 0.dp else bottom)) {
                    PhoneBottomDock(tint, preview, actions, {}, {})
                }
            }
        }
        Box(Modifier.matchParentSize().pointerInput(crop, enabled) {
            detectTransformGestures { focus, pan, factor, _ ->
                if (enabled) crop?.transform(focus, pan, factor, size)
            }
        })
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
