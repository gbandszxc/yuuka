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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.YuukaApp
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.SettingActionRow
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import kotlinx.coroutines.launch

internal fun Context.isExternalContentUri(uri: Uri): Boolean =
    uri.scheme == "content" && !uri.authority.isNullOrBlank() &&
        uri.authority?.substringAfterLast('@') != "$packageName.fileprovider"

@Composable
internal fun ImageSourceDialog(
    onDismiss: () -> Unit,
    onLaunch: (Intent) -> Unit,
    types: List<String> = listOf("image/*"),
    multiple: Boolean = false,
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
                Text("选择应用", style = YuukaType.title, color = colors.textPrimary)
                Spacer(Modifier.height(YuukaSpacing.sm))
                if (handlers.isEmpty()) Text("没有可用的应用", style = YuukaType.body, color = colors.textSecondary)
                handlers.forEach { (handler, label) ->
                    SettingActionRow(YuukaIcons.Folder, label, {
                        onLaunch(fileIntent(Intent.ACTION_GET_CONTENT).setClassName(handler.packageName, handler.name))
                    })
                }
                return@Column
            }
            Text("选择图片", style = YuukaType.title, color = colors.textPrimary)
            Spacer(Modifier.height(YuukaSpacing.sm))
            SettingActionRow(YuukaIcons.Image, "系统相册", {
                onLaunch(Intent(MediaStore.ACTION_PICK_IMAGES).apply {
                    type = types.singleOrNull() ?: "image/*"
                    if (types.size > 1) putExtra(Intent.EXTRA_MIME_TYPES, types.toTypedArray())
                    if (multiple) putExtra(MediaStore.EXTRA_PICK_IMAGES_MAX, MediaStore.getPickImagesMaxLimit())
                })
            })
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingActionRow(YuukaIcons.Folder, "文件管理器", {
                onLaunch(fileIntent(Intent.ACTION_OPEN_DOCUMENT))
            })
            HorizontalDivider(color = colors.divider, thickness = 0.5.dp)
            SettingActionRow(YuukaIcons.TabGrid, "其他应用", { otherApps = true })
        }
    }
}

@Composable
internal fun rememberImagePicker(onPicked: (Bitmap) -> Unit): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var choosing by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val uri = result.data?.data ?: result.data?.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        scope.launch {
            val image = uri?.takeIf(context::isExternalContentUri)?.let {
                decodeHomeImage { ImageDecoder.createSource(context.contentResolver, it) }
            }
            if (image != null) onPicked(image)
            else (context.applicationContext as YuukaApp).showToast("无法读取图片，请更换图片重试")
        }
    }
    if (choosing) {
        ImageSourceDialog(
            onDismiss = { choosing = false },
            onLaunch = { intent ->
                runCatching { launcher.launch(intent) }.onSuccess {
                    choosing = false
                }.onFailure {
                    (context.applicationContext as YuukaApp).showToast("无法打开，请选择其他来源")
                }
            },
        )
    }
    return { choosing = true }
}
