/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page.about

import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_PREVIEW_FULL_HEIGHT
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.startActivitySafe

private val GITHUB_URI = Uri.parse("https://github.com/efimov-r/mftlrs")
private val UPSTREAM_URI = Uri.parse("https://github.com/zhanghai/MaterialFiles")

private val BOTTOM_PADDING = 16.dp // screen_edge_margin
private val ITEM_PADDING = 16.dp // внутри карточки: listPreferredItemPaddingStart и End
private val HEADER_HEIGHT = 64.dp // listPreferredItemHeight
private val ICON_SIZE = 24.dp
private val TEXT_START = 32.dp // от иконки до текста: content_start_from_screen_edge_margin_minus_24dp

// «О программе» — страница стека мест: две карточки (значок и название, версия, GitHub, «Лицензии»; «Основано на»
// Material Files). FULL, прокрутка своя
@Parcelize
internal data object AboutPage : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.about_title)

    override val height: MftlrsPageHeight
        get() = MftlrsPageHeight.FULL

    @Composable
    override fun MftlrsPageScope.Content() {
        val context = LocalContext.current
        val scrollState = rememberMftlrsPageObject("scroll") { ScrollState(0) } // переживает переезд панель ↔ диалог

        AboutPageContent(
            scrollState = scrollState,
            bottomInset = contentPadding.calculateBottomPadding(),
            onLicensesClick = { open(LicensesPage) },
            onOpenUri = { context.startActivitySafe(it.createViewIntent()) },
        )
    }
}

@Composable
private fun AboutPageContent(
    scrollState: ScrollState,
    bottomInset: Dp, // под панель навигации: прокрутка уходит под неё
    onLicensesClick: () -> Unit,
    onOpenUri: (Uri) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            // У края окна — рамка карточки
            .padding(start = MFTLRS_SIDE_PADDING, end = MFTLRS_SIDE_PADDING, bottom = BOTTOM_PADDING + bottomInset),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        AboutCard {
            AppHeader()
            AboutItem(
                iconRes = R.drawable.information_icon_white_24dp,
                title = stringResource(R.string.about_version_title),
                subtitle = stringResource(R.string.app_version),
            )
            AboutItem(
                iconRes = R.drawable.github_icon_white_24dp,
                title = stringResource(R.string.about_github_title),
                onClick = { onOpenUri(GITHUB_URI) },
            )
            AboutItem(
                iconRes = R.drawable.text_file_icon_white_24dp,
                title = stringResource(R.string.about_licenses_title),
                onClick = onLicensesClick,
            )
            // TODO(mftlrs): «Политика конфиденциальности» (lock_icon_white_24dp, PRIVACY.md репозитория) — вместе с ACRA
        }
        AboutCard {
            Text(
                text = stringResource(R.string.about_based_on_title),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(MFTLRS_ROW_MIN_HEIGHT)
                    .padding(horizontal = ITEM_PADDING)
                    .wrapContentHeight(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleSmall,
            )
            AboutItem(
                iconRes = R.drawable.github_icon_white_24dp,
                title = stringResource(R.string.about_based_on_project_name),
                subtitle = stringResource(R.string.about_author_name_title),
                onClick = { onOpenUri(UPSTREAM_URI) },
            )
        }
    }
}

// Карточка с рамкой без тени, как Widget.MaterialFiles.CardView; фон surface — светлее (в тёмной теме — темнее) окна
// surfaceContainer
@Composable
private fun AboutCard(content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp), // list_vertical_padding
            content = content,
        )
    }
}

// Значок приложения и название; значок адаптивный — painterResource его не читает
@Composable
private fun AppHeader() {
    val context = LocalContext.current
    val iconSize = 40.dp // large_icon_size
    val iconSizePx = with(LocalDensity.current) { iconSize.roundToPx() }
    val icon = remember(context, iconSizePx) {
        ContextCompat.getDrawable(context, R.mipmap.launcher_icon)!!
            .toBitmap(iconSizePx, iconSizePx)
            .asImageBitmap()
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(HEADER_HEIGHT)
            .padding(horizontal = ITEM_PADDING),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Image(
            bitmap = icon,
            contentDescription = null,
            modifier = Modifier.size(iconSize),
        )
        Text(
            text = stringResource(R.string.app_name),
            modifier = Modifier.padding(start = 16.dp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.headlineSmall,
        )
    }
}

// Строка: иконка, заголовок и подзаголовок; без подзаголовка — 48 dp, с ним — по содержимому
@Composable
private fun AboutItem(
    @DrawableRes iconRes: Int,
    title: String,
    subtitle: String? = null,
    onClick: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = MFTLRS_ROW_MIN_HEIGHT)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
            .padding(horizontal = ITEM_PADDING, vertical = if (subtitle != null) 8.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painter = painterResource(iconRes),
            contentDescription = null,
            modifier = Modifier.size(ICON_SIZE),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(modifier = Modifier.padding(start = TEXT_START)) {
            Text(
                text = title,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyLarge,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }
}

// Панель снизу: под «Местами», с «←»
@PreviewLightDark
@Composable
private fun AboutPageSheetPreview() {
    PagePreview(title = stringResource(R.string.about_title), isDialog = false, hasBack = true) {
        Box(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            AboutPageContent(
                scrollState = rememberScrollState(),
                bottomInset = 0.dp,
                onLicensesClick = {},
                onOpenUri = {},
            )
        }
    }
}

// Диалог поверх панели мест слева: первая страница окна, «✕»
@PreviewLightDark
@Composable
private fun AboutPageDialogPreview() {
    PagePreview(title = stringResource(R.string.about_title), isDialog = true) {
        Box(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            AboutPageContent(
                scrollState = rememberScrollState(),
                bottomInset = 0.dp,
                onLicensesClick = {},
                onOpenUri = {},
            )
        }
    }
}
