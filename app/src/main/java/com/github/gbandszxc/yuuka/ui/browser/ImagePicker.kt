package com.github.gbandszxc.yuuka.ui.browser

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.YuukaApp
import com.github.gbandszxc.yuuka.data.repository.QuickDialSite
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import android.content.ComponentCallbacks2
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal object BitmapCaches {
    private val smallImages = object : LruCache<String, ImageBitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
    }

    @Volatile
    private var wallpaperKey: String? = null
    @Volatile
    private var wallpaperBitmap: Bitmap? = null

    fun cachedSmall(key: String): ImageBitmap? = smallImages.get(key)

    fun putSmall(key: String, bitmap: ImageBitmap) {
        smallImages.put(key, bitmap)
    }

    suspend fun decodeAvatarFile(path: String, updatedAt: Long, maxPx: Int = 256): ImageBitmap? {
        val cacheKey = "av:$path:$updatedAt:$maxPx"
        smallImages.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.IO) {
            smallImages.get(cacheKey)?.let { return@withContext it }
            runCatching {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (bounds.outWidth / sample > maxPx * 2 || bounds.outHeight / sample > maxPx * 2) {
                    sample *= 2
                }
                val opts = BitmapFactory.Options().apply { inSampleSize = sample }
                BitmapFactory.decodeFile(path, opts)?.asImageBitmap()?.also { smallImages.put(cacheKey, it) }
            }.getOrNull()
        }
    }

    suspend fun decodeQuickDialIcon(encoded: String): ImageBitmap? {
        val cacheKey = "qd:${encoded.hashCode()}:${encoded.length}"
        smallImages.get(cacheKey)?.let { return it }
        return withContext(Dispatchers.IO) {
            smallImages.get(cacheKey)?.let { return@withContext it }
            QuickDialSite.decodeIcon(encoded)?.asImageBitmap()?.also { smallImages.put(cacheKey, it) }
        }
    }

    suspend fun loadWallpaper(path: String, updatedAt: Long, maxEdge: Int): Bitmap? {
        val key = "$path:$updatedAt:$maxEdge"
        if (wallpaperKey == key) wallpaperBitmap?.takeUnless { it.isRecycled }?.let { return it }
        val decoded = decodeHomeImage(maxEdge = maxEdge) {
            ImageDecoder.createSource(java.io.File(path))
        }
        if (decoded != null) {
            wallpaperKey = key
            wallpaperBitmap = decoded
        }
        return decoded
    }

    fun trimMemory(level: Int) {
        if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            smallImages.trimToSize(smallImages.maxSize() / 2)
        }
        if (level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND) {
            smallImages.evictAll()
            wallpaperKey = null
            wallpaperBitmap = null
        }
    }
}

internal fun Context.isExternalContentUri(uri: Uri): Boolean =
    uri.scheme == "content" && !uri.authority.isNullOrBlank() &&
        uri.authority?.substringAfterLast('@') != "$packageName.fileprovider"

@Composable
internal fun ImageSourceDialog(
    onDismiss: () -> Unit,
    onLaunch: (Intent) -> Unit,
    types: List<String> = listOf("image/*"),
    multiple: Boolean = false,
    onImageUrl: (() -> Unit)? = null,
) {
    val colors = LocalYuukaColors.current
    val context = LocalContext.current
    var otherApps by remember { mutableStateOf(false) }
    fun fileIntent(action: String) = Intent(action).apply {
        if (action == Intent.ACTION_OPEN_DOCUMENT) addCategory(Intent.CATEGORY_OPENABLE)
        type = types.singleOrNull() ?: "image/*"
        if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
        if (multiple) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
    }

    GlassDialog(true, { if (otherApps) otherApps = false else onDismiss() }) {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            if (otherApps) {
                val manager = context.packageManager
                val handlers = remember(types) {
                    manager.queryIntentActivities(fileIntent(Intent.ACTION_GET_CONTENT), PackageManager.ResolveInfoFlags.of(0))
                        .map { it.activityInfo }
                        .filter { it.exported && it.packageName != context.packageName }
                        .distinctBy { it.packageName }
                        .map { it to it.loadLabel(manager).toString() }
                        .sortedBy { it.second }
                }
                Text(stringResource(R.string.picker_choose_app), style = YuukaType.title, color = colors.textPrimary)
                Spacer(Modifier.height(YuukaSpacing.sm))
                if (handlers.isEmpty()) Text(stringResource(R.string.picker_no_apps), style = YuukaType.body, color = colors.textSecondary)
                handlers.forEach { (handler, label) ->
                    SettingActionRow(YuukaIcons.Folder, label, {
                        onLaunch(fileIntent(Intent.ACTION_GET_CONTENT).setClassName(handler.packageName, handler.name))
                    })
                }
                return@Column
            }
            Text(stringResource(R.string.picker_choose_image), style = YuukaType.title, color = colors.textPrimary)
            Spacer(Modifier.height(YuukaSpacing.sm))
            SettingActionRow(YuukaIcons.Image, stringResource(R.string.picker_photo_library), {
                onLaunch(Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                    type = types.singleOrNull() ?: "image/*"
                    if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
                    if (multiple) putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MediaStore.getPickImagesMaxLimit())
                })
            })
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingActionRow(YuukaIcons.Folder, stringResource(R.string.picker_files), {
                onLaunch(fileIntent(Intent.ACTION_OPEN_DOCUMENT))
            })
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingActionRow(YuukaIcons.TabGrid, stringResource(R.string.picker_other_apps), { otherApps = true })
            if (onImageUrl != null) {
                HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
                SettingActionRow(YuukaIcons.Globe, stringResource(R.string.picker_image_url), onImageUrl)
            }
        }
    }
}

@Composable
internal fun rememberImagePicker(allowUrl: Boolean = false, maxEdge: Int = 1440, onPicked: (Bitmap) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    var enteringUrl by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.data ?: result.data?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        scope.launch {
            val image = uri?.takeIf(context::isExternalContentUri)?.let {
                decodeHomeImage(maxEdge = maxEdge) { ImageDecoder.createSource(context.contentResolver, it) }
            }
            if (image != null) onPicked(image)
            else (context.applicationContext as YuukaApp).showToast(context.getString(R.string.picker_image_read_failed))
        }
    }
    if (enteringUrl) {
        ImageUrlDialog(maxEdge = maxEdge, onDismiss = { enteringUrl = false }) { image ->
            enteringUrl = false
            choosing = false
            onPicked(image)
        }
    } else if (choosing) {
        ImageSourceDialog(
            onDismiss = { choosing = false },
            onImageUrl = if (allowUrl) ({ enteringUrl = true }) else null,
            onLaunch = { intent ->
                runCatching { launcher.launch(intent) }.onSuccess {
                    choosing = false
                }.onFailure {
                    (context.applicationContext as YuukaApp).showToast(context.getString(R.string.picker_open_failed))
                }
            },
        )
    }
    return { choosing = true }
}

@Composable
private fun ImageUrlDialog(maxEdge: Int, onDismiss: () -> Unit, onPicked: (Bitmap) -> Unit) {
    val context = LocalContext.current
    val colors = LocalYuukaColors.current
    val scope = rememberCoroutineScope()
    var address by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    fun load() {
        if (loading || address.isBlank()) return
        val url = QuickDialSite.address(address)
        if (url == null) {
            error = context.getString(R.string.picker_invalid_url)
            return
        }
        loading = true
        error = null
        scope.launch {
            val image = decodeHomeImage(maxEdge = maxEdge) { ImageDecoder.createSource(QuickDialSite.downloadIcon(url)) }
            loading = false
            if (image != null) onPicked(image)
            else error = context.getString(R.string.picker_invalid_image_limit)
        }
    }
    GlassDialog(true, onDismiss) {
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            Text(stringResource(R.string.picker_image_url), style = YuukaType.title, color = colors.textPrimary)
            GlassTextField(
                value = address,
                onValueChange = { if (!loading) { address = it; error = null } },
                placeholder = "https://",
                leadingIcon = YuukaIcons.Globe,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { load() }),
                modifier = Modifier.fillMaxWidth(),
            )
            error?.let { Text(it, color = colors.danger, style = YuukaType.label) }
            Row(horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm)) {
                GlassButton(stringResource(R.string.common_cancel), onDismiss, Modifier.weight(1f), tone = GlassButtonTone.Tonal)
                GlassButton(
                    stringResource(if (loading) R.string.common_loading_ellipsis else R.string.picker_load_image),
                    ::load,
                    Modifier.weight(1f),
                    enabled = !loading && address.isNotBlank(),
                )
            }
        }
    }
}
