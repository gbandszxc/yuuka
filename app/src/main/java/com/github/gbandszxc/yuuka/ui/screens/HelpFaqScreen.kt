package com.github.gbandszxc.yuuka.ui.screens

import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.github.gbandszxc.yuuka.R
import com.github.gbandszxc.yuuka.ui.components.GroupedListRow
import com.github.gbandszxc.yuuka.ui.components.GlassTextField
import com.github.gbandszxc.yuuka.ui.components.GlassTopBar
import com.github.gbandszxc.yuuka.ui.components.ValueChip
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaColors
import com.github.gbandszxc.yuuka.ui.theme.LocalYuukaMotion
import com.github.gbandszxc.yuuka.ui.theme.YuukaIcons
import com.github.gbandszxc.yuuka.ui.theme.YuukaShapes
import com.github.gbandszxc.yuuka.ui.theme.YuukaSpacing
import com.github.gbandszxc.yuuka.ui.theme.YuukaType
import com.github.gbandszxc.yuuka.ui.theme.yuukaCanvasBackdrop

private enum class FaqCategory(@StringRes val titleRes: Int) {
    All(R.string.help_category_all),
    WebView(R.string.help_category_webview),
    Userscripts(R.string.help_category_userscripts),
    WebDav(R.string.help_category_webdav),
    BookmarksPrivacy(R.string.help_category_bookmarks_privacy),
    ExtensionsMotion(R.string.help_category_extensions_motion),
    Updates(R.string.help_category_updates),
}

private data class FaqEntry(
    val id: String,
    val category: FaqCategory,
    @StringRes val questionRes: Int,
    @StringRes val answerRes: Int,
)

private val FAQ_ENTRIES = listOf(
    FaqEntry(
        id = "notifications",
        category = FaqCategory.BookmarksPrivacy,
        questionRes = R.string.help_faq_notify_question,
        answerRes = R.string.help_faq_notify_answer,
    ),
    FaqEntry(
        id = "tab_groups",
        category = FaqCategory.BookmarksPrivacy,
        questionRes = R.string.help_faq_tab_groups_question,
        answerRes = R.string.help_faq_tab_groups_answer,
    ),
    FaqEntry(
        id = "exit_app",
        category = FaqCategory.BookmarksPrivacy,
        questionRes = R.string.help_faq_exit_app_question,
        answerRes = R.string.help_faq_exit_app_answer,
    ),
    FaqEntry(
        id = "webview_no_play",
        category = FaqCategory.WebView,
        questionRes = R.string.help_faq_webview_no_play_question,
        answerRes = R.string.help_faq_webview_no_play_answer,
    ),
    FaqEntry(
        id = "webview_bundles",
        category = FaqCategory.WebView,
        questionRes = R.string.help_faq_webview_bundles_question,
        answerRes = R.string.help_faq_webview_bundles_answer,
    ),
    FaqEntry(
        id = "userscript_install",
        category = FaqCategory.Userscripts,
        questionRes = R.string.help_faq_userscript_install_question,
        answerRes = R.string.help_faq_userscript_install_answer,
    ),
    FaqEntry(
        id = "userscript_gm_api",
        category = FaqCategory.Userscripts,
        questionRes = R.string.help_faq_userscript_gm_api_question,
        answerRes = R.string.help_faq_userscript_gm_api_answer,
    ),
    FaqEntry(
        id = "backup_restore",
        category = FaqCategory.WebDav,
        questionRes = R.string.backup_faq_restore_question,
        answerRes = R.string.backup_faq_restore_answer,
    ),
    FaqEntry(
        id = "backup_local",
        category = FaqCategory.WebDav,
        questionRes = R.string.backup_faq_local_question,
        answerRes = R.string.backup_faq_local_answer,
    ),
    FaqEntry(
        id = "webdav_passwords",
        category = FaqCategory.WebDav,
        questionRes = R.string.help_faq_webdav_passwords_question,
        answerRes = R.string.help_faq_webdav_passwords_answer,
    ),
    FaqEntry(
        id = "webdav_jianguoyun",
        category = FaqCategory.WebDav,
        questionRes = R.string.help_faq_webdav_jianguoyun_question,
        answerRes = R.string.help_faq_webdav_jianguoyun_answer,
    ),
    FaqEntry(
        id = "webdav_custom",
        category = FaqCategory.WebDav,
        questionRes = R.string.help_faq_webdav_custom_question,
        answerRes = R.string.help_faq_webdav_custom_answer,
    ),
    FaqEntry(
        id = "home_editor",
        category = FaqCategory.BookmarksPrivacy,
        questionRes = R.string.help_faq_home_editor_question,
        answerRes = R.string.help_faq_home_editor_answer,
    ),
    FaqEntry(
        id = "image_picker",
        category = FaqCategory.BookmarksPrivacy,
        questionRes = R.string.help_faq_image_picker_question,
        answerRes = R.string.help_faq_image_picker_answer,
    ),
    FaqEntry(
        id = "bookmarks_import",
        category = FaqCategory.BookmarksPrivacy,
        questionRes = R.string.help_faq_bookmarks_import_question,
        answerRes = R.string.help_faq_bookmarks_import_answer,
    ),
    FaqEntry(
        id = "site_controls",
        category = FaqCategory.BookmarksPrivacy,
        questionRes = R.string.help_faq_site_controls_question,
        answerRes = R.string.help_faq_site_controls_answer,
    ),
    FaqEntry(
        id = "image_actions",
        category = FaqCategory.ExtensionsMotion,
        questionRes = R.string.help_faq_image_actions_question,
        answerRes = R.string.help_faq_image_actions_answer,
    ),
    FaqEntry(
        id = "history_retention",
        category = FaqCategory.BookmarksPrivacy,
        questionRes = R.string.help_faq_history_question,
        answerRes = R.string.help_faq_history_answer,
    ),
    FaqEntry(
        id = "incognito_privacy",
        category = FaqCategory.BookmarksPrivacy,
        questionRes = R.string.help_faq_incognito_privacy_question,
        answerRes = R.string.help_faq_incognito_privacy_answer,
    ),
    FaqEntry(
        id = "plugins_mechanism",
        category = FaqCategory.ExtensionsMotion,
        questionRes = R.string.help_faq_extensions_question,
        answerRes = R.string.help_faq_extensions_answer,
    ),
    FaqEntry(
        id = "motion_and_dark",
        category = FaqCategory.ExtensionsMotion,
        questionRes = R.string.help_faq_motion_dark_question,
        answerRes = R.string.help_faq_motion_dark_answer,
    ),
    FaqEntry(
        id = "github_web_auto_update",
        category = FaqCategory.Updates,
        questionRes = R.string.help_faq_github_updates_question,
        answerRes = R.string.help_faq_github_updates_answer,
    ),
)

@Composable
fun HelpFaqScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .yuukaCanvasBackdrop(),
    ) {
        GlassTopBar(
            title = stringResource(R.string.settings_help_faq),
            onBack = onBack,
        )
        HelpFaqContent(
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun HelpFaqContent(
    modifier: Modifier = Modifier,
) {
    val colors = LocalYuukaColors.current
    val motion = LocalYuukaMotion.current
    val context = LocalContext.current
    var query by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf(FaqCategory.All.name) }
    var expandedIds by remember { mutableStateOf(setOf(FAQ_ENTRIES.first().id)) }

    val filtered = remember(query, selectedCategory) {
        val q = query.trim()
        FAQ_ENTRIES.filter { entry ->
            val matchCategory = selectedCategory == FaqCategory.All.name || entry.category.name == selectedCategory
            val matchQuery = q.isEmpty() ||
                context.getString(entry.questionRes).contains(q, ignoreCase = true) ||
                context.getString(entry.answerRes).contains(q, ignoreCase = true) ||
                context.getString(entry.category.titleRes).contains(q, ignoreCase = true)
            matchCategory && matchQuery
        }
    }

    Column(
        modifier = modifier.fillMaxSize(),
    ) {
        GlassTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = stringResource(R.string.help_search_placeholder),
            leadingIcon = YuukaIcons.Search,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = YuukaSpacing.lg),
            trailing = if (query.isNotEmpty()) {
                {
                    Icon(
                        imageVector = YuukaIcons.Close,
                        contentDescription = stringResource(R.string.common_clear),
                        tint = colors.textMuted,
                        modifier = Modifier
                            .size(18.dp)
                            .clip(YuukaShapes.pill)
                            .clickable { query = "" },
                    )
                }
            } else {
                null
            },
        )

        Spacer(Modifier.height(YuukaSpacing.md))

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = YuukaSpacing.lg),
            horizontalArrangement = Arrangement.spacedBy(YuukaSpacing.sm),
        ) {
            FaqCategory.entries.forEach { category ->
                val selected = category.name == selectedCategory
                Box(
                    modifier = Modifier
                        .clip(YuukaShapes.pill)
                        .background(if (selected) colors.accent else colors.surface)
                        .clickable { selectedCategory = category.name }
                        .padding(horizontal = YuukaSpacing.md, vertical = YuukaSpacing.xs + 2.dp),
                ) {
                    Text(
                        text = stringResource(category.titleRes),
                        color = if (selected) colors.onAccent else colors.textSecondary,
                        style = YuukaType.label,
                    )
                }
            }
        }

        Spacer(Modifier.height(YuukaSpacing.md))

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = YuukaSpacing.lg,
                end = YuukaSpacing.lg,
                bottom = YuukaSpacing.xxl,
            ),
        ) {
            itemsIndexed(filtered, key = { _, item -> item.id }) { index, entry ->
                val isExpanded = entry.id in expandedIds
                GroupedListRow(index, filtered.size,
                    onClick = {
                        expandedIds = if (isExpanded) expandedIds - entry.id else expandedIds + entry.id
                    },
                    contentPadding = PaddingValues(YuukaSpacing.lg),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(YuukaSpacing.xs),
                        ) {
                            ValueChip(
                                text = stringResource(entry.category.titleRes),
                                tint = colors.accentSoft,
                                textColor = colors.accent,
                            )
                            Text(
                                text = stringResource(entry.questionRes),
                                color = colors.textPrimary,
                                style = YuukaType.title,
                            )
                        }
                        Spacer(Modifier.width(YuukaSpacing.sm))
                        Icon(
                            imageVector = YuukaIcons.ChevronRight,
                            contentDescription = null,
                            tint = colors.textMuted,
                            modifier = Modifier
                                .size(18.dp)
                                .rotate(if (isExpanded) 90f else 0f),
                        )
                    }

                    AnimatedVisibility(
                        visible = isExpanded,
                        enter = fadeIn(motion.effectsTween(180)) + expandVertically(motion.spatialSpring()),
                        exit = fadeOut(motion.effectsTween(140)) + shrinkVertically(motion.spatialSpring()),
                    ) {
                        Column {
                            Spacer(Modifier.height(YuukaSpacing.md))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(1.dp)
                                    .background(colors.divider),
                            )
                            Spacer(Modifier.height(YuukaSpacing.md))
                            Text(
                                text = stringResource(entry.answerRes),
                                color = colors.textSecondary,
                                style = YuukaType.body,
                            )
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.navigationBarsPadding())
            }
        }
    }
}
