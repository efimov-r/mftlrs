/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page.about

import android.content.Context
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.withLink
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import de.psdev.licensesdialog.LicensesDialog
import de.psdev.licensesdialog.NoticesXmlParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PAGE_PREVIEW_FULL_HEIGHT
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.theme.MFTLRS_SIDE_PADDING
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.startActivitySafe

private val LICENSE_PADDING = 12.dp // отступы из CSS прежнего диалога

private data class LicenseNotice(
    val name: String,
    val url: String?,
    val text: String, // копирайт и текст лицензии
)

// «Лицензии» — страница после «О программе»: из raw/licenses.xml, название со ссылкой, ниже копирайт и текст лицензии
// моноширинным шрифтом. Список и прокрутка — в хранилище записи: переезд панель ↔ диалог их не сбрасывает
@Parcelize
internal data object LicensesPage : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.about_licenses_title)

    override fun height(isWide: Boolean): MftlrsPageHeight = MftlrsPageHeight.FULL

    @Composable
    override fun MftlrsPageScope.Content() {
        val context = LocalContext.current
        val notices = rememberMftlrsPageObject("notices") { mutableStateOf<List<LicenseNotice>?>(null) }
        val listState = rememberMftlrsPageObject("list") { LazyListState() }

        LaunchedEffect(Unit) {
            if (notices.value == null) notices.value = withContext(Dispatchers.IO) { loadLicenseNotices(context) }
        }

        LicensesPageContent(
            notices = notices.value.orEmpty(),
            listState = listState,
            contentPadding = contentPadding,
            onOpenUrl = { context.startActivitySafe(Uri.parse(it).createViewIntent()) },
        )
    }
}

@Composable
private fun LicensesPageContent(
    notices: List<LicenseNotice>,
    listState: LazyListState,
    contentPadding: PaddingValues, // под панель навигации: список уходит под неё
    onOpenUrl: (String) -> Unit,
) {
    SelectionContainer {
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            state = listState,
            contentPadding = contentPadding,
        ) {
            items(notices) { notice ->
                LicenseItem(notice, onOpenUrl)
            }
        }
    }
}

@Composable
private fun LicenseItem(notice: LicenseNotice, onOpenUrl: (String) -> Unit) {
    val colorScheme = MaterialTheme.colorScheme
    val name = buildAnnotatedString {
        append(notice.name)
        val url = notice.url ?: return@buildAnnotatedString
        append(" (")
        withLink(
            LinkAnnotation.Url(
                url = url,
                styles = TextLinkStyles(style = SpanStyle(color = colorScheme.primary)),
                linkInteractionListener = { onOpenUrl(url) },
            )
        ) {
            append(url)
        }
        append(")")
    }

    // У края окна — название и край серого фона текста лицензии
    Column(modifier = Modifier.padding(horizontal = MFTLRS_SIDE_PADDING, vertical = LICENSE_PADDING)) {
        Text(
            text = name,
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

// Панель снизу: третья страница стека мест, «←»
@PreviewLightDark
@Composable
private fun LicensesPageSheetPreview() {
    PagePreview(title = stringResource(R.string.about_licenses_title), isDialog = false, hasBack = true) {
        Box(modifier = Modifier.height(PAGE_PREVIEW_FULL_HEIGHT)) {
            LicensesPageContent(
                notices = listOf(
                    LicenseNotice(
                        name = "Material Files",
                        url = "https://github.com/zhanghai/MaterialFiles",
                        text = "Copyright (C) 2018 Hai Zhang\n\nGNU General Public License v3.0",
                    ),
                    LicenseNotice(name = "xz", url = null, text = "BSD Zero Clause License"),
                ),
                listState = rememberLazyListState(),
                contentPadding = PaddingValues(),
                onOpenUrl = {},
            )
        }
    }
}
