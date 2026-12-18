package com.github.gbandszxc.yuuka.ui.browser

import android.graphics.BitmapFactory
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.github.gbandszxc.yuuka.data.db.AccountIds
import com.github.gbandszxc.yuuka.data.repository.UserAccount
import com.github.gbandszxc.yuuka.ui.components.GlassButton
import com.github.gbandszxc.yuuka.ui.components.GlassButtonTone
import com.github.gbandszxc.yuuka.ui.components.GlassCard
import com.github.gbandszxc.yuuka.ui.components.GlassDialog
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.YuukaLogo
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import kotlin.math.absoluteValue

private val AccountPalette = listOf(
    Color(0xFF3B82F6),
    Color(0xFF10B981),
    Color(0xFF8B5CF6),
    Color(0xFFF59E0B),
    Color(0xFFEC4899),
    Color(0xFF0EA5E9),
    Color(0xFFEF4444),
    Color(0xFF06B6D4),
)

@Composable
fun AccountAvatarBadge(
    account: UserAccount,
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val avatarBitmap = remember(account.avatarPath, account.updatedAt) {
        account.avatarPath?.let { path ->
            runCatching { BitmapFactory.decodeFile(path)?.asImageBitmap() }.getOrNull()
        }
    }
    val tintColor = remember(account.id, account.nickname) {
        val seed = account.id.hashCode().absoluteValue
        AccountPalette[seed % AccountPalette.size]
    }
    val isDefaultLogo = avatarBitmap == null &&
        account.id == AccountIds.DEFAULT &&
        account.nickname.trim().equals("Yuuka", ignoreCase = true)

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(
                when {
                    avatarBitmap != null -> colors.surfaceElevated
                    isDefaultLogo -> colors.surfaceElevated
                    else -> tintColor
                },
            )
            .border(0.85.dp, colors.outline, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        when {
            avatarBitmap != null -> Image(
                bitmap = avatarBitmap,
                contentDescription = account.nickname,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            isDefaultLogo -> YuukaLogo(modifier = Modifier.fillMaxSize())
            else -> Text(
                text = account.nickname.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "Y",
                color = Color.White,
                fontSize = (size.value * 0.44f).sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
fun AccountSwitcherDialog(
    accounts: List<UserAccount>,
    activeAccount: UserAccount,
    onSelectAccount: (String) -> Unit,
    onCreateAccount: () -> Unit,
    onDismiss: () -> Unit,
) {
    val colors = LocalYuukaColors.current
    GlassDialog(visible = true, onDismissRequest = onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(YuukaSpacing.md)) {
            Text("切换账号", color = colors.textPrimary, style = YuukaType.title)
            GlassCard(
                backgroundColor = colors.surfaceElevated,
                contentPadding = PaddingValues(0.dp),
                modifier = Modifier.weight(1f, fill = false).heightIn(max = 320.dp),
            ) {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    val items = accounts.ifEmpty { listOf(activeAccount) }
                    items.forEachIndexed { index, account ->
                        val isCurrent = account.id == activeAccount.id
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(role = Role.Button) {
                                    onDismiss()
                                    if (!isCurrent) {
                                        onSelectAccount(account.id)
                                    }
                                }
                                .padding(horizontal = YuukaSpacing.md, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
                        ) {
                            AccountAvatarBadge(account = account, size = 40.dp)
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = account.nickname,
                                    color = if (isCurrent) colors.accent else colors.textPrimary,
                                    style = YuukaType.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (account.bio.isNotBlank()) {
                                    Text(
                                        text = account.bio,
                                        color = colors.textSecondary,
                                        style = YuukaType.caption,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                            if (isCurrent) {
                                Box(
                                    modifier = Modifier
                                        .size(26.dp)
                                        .clip(CircleShape)
                                        .background(colors.accentSoft),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = YuukaIcons.Check,
                                        contentDescription = "当前账号",
                                        tint = colors.accent,
                                        modifier = Modifier.size(15.dp),
                                    )
                                }
                            }
                        }
                        if (index < items.lastIndex) {
                            HorizontalDivider(
                                color = colors.divider,
                                thickness = 0.5.dp,
                                modifier = Modifier.padding(start = 68.dp, end = YuukaSpacing.md),
                            )
                        }
                    }
                }
            }

            GlassButton(
                text = "新建账号",
                leadingIcon = YuukaIcons.UserPlus,
                tone = GlassButtonTone.Primary,
                onClick = {
                    onDismiss()
                    onCreateAccount()
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun CreateAccountDialog(
    visible: Boolean,
    onDismiss: () -> Unit,
    onCreate: (nickname: String, bio: String, avatarBytes: ByteArray?) -> Unit,
) {
    if (!visible) return
    val colors = LocalYuukaColors.current

    var nickname by remember(visible) { mutableStateOf("") }
    var bio by remember(visible) { mutableStateOf("") }
    var avatarBytes by remember(visible) { mutableStateOf<ByteArray?>(null) }

    val previewBitmap = remember(avatarBytes) {
        avatarBytes?.let { bytes ->
            runCatching { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }.getOrNull()
        }
    }

    val avatarPicker = rememberAvatarPicker { avatarBytes = it }

    val submit = {
        val cleanName = nickname.trim()
        if (cleanName.isNotEmpty()) {
            onCreate(cleanName, bio.trim(), avatarBytes)
        }
    }

    GlassDialog(
        visible = true,
        onDismissRequest = onDismiss,
    ) {
        Text(
            text = "新建账号",
            color = colors.textPrimary,
            style = YuukaType.headline,
        )
        Spacer(Modifier.height(YuukaSpacing.md))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            Box(
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .background(colors.surfaceElevated)
                    .border(1.dp, colors.outline, CircleShape)
                    .clickable(onClick = avatarPicker),
                contentAlignment = Alignment.Center,
            ) {
                if (previewBitmap != null) {
                    Image(
                        bitmap = previewBitmap,
                        contentDescription = "选择头像",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = YuukaIcons.Image,
                        contentDescription = "选择头像",
                        tint = colors.textSecondary,
                        modifier = Modifier.size(24.dp),
                    )
                }
            }
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        GlassTextField(
            value = nickname,
            onValueChange = { nickname = it },
            placeholder = "账号名称",
            leadingIcon = YuukaIcons.Profile,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(YuukaSpacing.sm))
        GlassTextField(
            value = bio,
            onValueChange = { bio = it },
            placeholder = "签名",
            leadingIcon = YuukaIcons.Edit,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { submit() }),
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(YuukaSpacing.xl))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.md),
        ) {
            GlassButton(
                text = "取消",
                tone = GlassButtonTone.Tonal,
                onClick = onDismiss,
                modifier = Modifier.weight(1f),
            )
            GlassButton(
                text = "创建",
                tone = GlassButtonTone.Primary,
                enabled = nickname.isNotBlank(),
                onClick = submit,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
