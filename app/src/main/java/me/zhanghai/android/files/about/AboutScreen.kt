/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.about

import android.content.Context
import android.net.Uri
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import de.psdev.licensesdialog.LicensesDialog
import de.psdev.licensesdialog.NoticesXmlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.zhanghai.android.files.R
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.startActivitySafe

// Содержимое «О программе»: главная страница — перенос about_fragment.xml, лицензии — на весь экран вместо диалога.
// Шапку (заголовок и «назад») рисует контейнер по AboutScreenState; системные отступы — тоже его забота

private val GITHUB_URI = Uri.parse("https://github.com/efimov-r/mftlrs")
private val UPSTREAM_URI = Uri.parse("https://github.com/zhanghai/MaterialFiles")

private val SCREEN_EDGE = 16.dp // screen_edge_margin
private val ITEM_PADDING = 16.dp // listPreferredItemPaddingStart и End
private val ITEM_HEIGHT = 48.dp // listPreferredItemHeightSmall
private val HEADER_HEIGHT = 64.dp // listPreferredItemHeight
private val ICON_SIZE = 24.dp
private val TEXT_START = 32.dp // от иконки до текста: content_start_from_screen_edge_margin_minus_24dp
private val LICENSE_PADDING = 12.dp // отступы из CSS прежнего диалога

// Какая страница открыта. Контейнер берёт отсюда заголовок и отдаёт «назад»; страницы он не знает
@Stable
internal class AboutScreenState(isLicenses: Boolean = false) {
    var isLicenses by mutableStateOf(isLicenses)
        private set

    @get:StringRes
    val titleRes: Int
        get() = if (isLicenses) R.string.about_licenses_title else R.string.about_title

    val canGoBack: Boolean
        get() = isLicenses

    // «Назад» внутри экрана; false — возвращаться некуда, контейнер закрывается
    fun back(): Boolean {
        if (!isLicenses) return false
        isLicenses = false
        return true
    }

    fun openLicenses() {
        isLicenses = true
    }

    companion object {
        val Saver = Saver<AboutScreenState, Boolean>(
            save = { it.isLicenses },
            restore = { AboutScreenState(it) },
        )
    }
}

// Создавать выше контейнера, который может смениться (панель ↔ диалог), — иначе страница сбросится
@Composable
internal fun rememberAboutScreenState(): AboutScreenState =
    rememberSaveable(saver = AboutScreenState.Saver) { AboutScreenState() }

private data class LicenseNotice(
    val name: String,
    val url: String?,
    val text: String, // копирайт и текст лицензии
)

@Composable
internal fun AboutScreen(
    state: AboutScreenState,
    modifier: Modifier = Modifier,
) {
    if (state.isLicenses) {
        AboutLicenses(modifier)
    } else {
        AboutMain(
            onLicensesClick = state::openLicenses,
            modifier = modifier,
        )
    }
}

@Composable
private fun AboutMain(
    onLicensesClick: () -> Unit,
    modifier: Modifier,
) {
    val context = LocalContext.current
    val openUri = { uri: Uri -> context.startActivitySafe(uri.createViewIntent()) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(SCREEN_EDGE),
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
                onClick = { openUri(GITHUB_URI) },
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
                    .height(ITEM_HEIGHT)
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
                onClick = { openUri(UPSTREAM_URI) },
            )
        }
    }
}

// Карточка с рамкой без тени, как Widget.MaterialFiles.CardView
@Composable
private fun AboutCard(content: @Composable ColumnScope.() -> Unit) {
    OutlinedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f)),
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
            .heightIn(min = ITEM_HEIGHT)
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

// Лицензии из raw/licenses.xml: название со ссылкой, ниже копирайт и текст лицензии моноширинным шрифтом
@Composable
private fun AboutLicenses(modifier: Modifier) {
    val context = LocalContext.current
    val notices by produceState<List<LicenseNotice>?>(null) {
        value = withContext(Dispatchers.IO) { loadLicenseNotices(context) }
    }

    SelectionContainer {
        LazyColumn(modifier = modifier.fillMaxSize()) {
            items(notices.orEmpty()) { notice ->
                LicenseItem(notice)
            }
        }
    }
}

@Composable
private fun LicenseItem(notice: LicenseNotice) {
    val context = LocalContext.current
    val colorScheme = MaterialTheme.colorScheme
    val name = buildAnnotatedString {
        append(notice.name)
        val url = notice.url ?: return@buildAnnotatedString
        append(" (")
        withLink(
            LinkAnnotation.Url(
                url = url,
                styles = TextLinkStyles(style = SpanStyle(color = colorScheme.primary)),
                linkInteractionListener = { context.startActivitySafe(Uri.parse(url).createViewIntent()) },
            )
        ) {
            append(url)
        }
        append(")")
    }

    Column(modifier = Modifier.padding(LICENSE_PADDING)) {
        Text(
            text = name,
            modifier = Modifier.padding(horizontal = LICENSE_PADDING),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(modifier = Modifier.height(LICENSE_PADDING))
        Text(
            text = notice.text,
            modifier = Modifier
                .fillMaxWidth()
                .background(colorScheme.onSurface.copy(alpha = 0.08f))
                .padding(LICENSE_PADDING),
            style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
        )
    }
}

private fun loadLicenseNotices(context: Context): List<LicenseNotice> {
    val notices = context.resources.openRawResource(R.raw.licenses).use { NoticesXmlParser.parse(it) }
        .apply { addNotice(LicensesDialog.LICENSES_DIALOG_NOTICE) }

    return notices.notices.map { notice ->
        val copyright = notice.copyright?.takeIf { it.isNotEmpty() }?.let { "$it\n\n" }.orEmpty()
        LicenseNotice(
            name = notice.name,
            url = notice.url?.takeIf { it.isNotEmpty() },
            text = copyright + notice.license?.getSummaryText(context).orEmpty(),
        )
    }
}
