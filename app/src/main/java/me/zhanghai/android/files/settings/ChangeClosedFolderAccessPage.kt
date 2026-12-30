/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.provider.root.ClosedFolderAccess
import me.zhanghai.android.files.provider.root.ClosedFolders
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.page.MFTLRS_QUESTION_DIALOG_WIDTH
import me.zhanghai.android.files.ui.page.MftlrsChildPageContent
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.mftlrsChildPageHeight

// Смена доступа к закрытым папкам, пока идут файловые операции, — вопрос: «Да» — сменить, «Возможно позже» — назад без
// смены. Из настроек — поверх них: в узком окне на всю высоту, кнопки вверху под текстом — панель настроек не сжимается
// до вопроса (владелец, 2026-12-05: окно редкое, пустое место не мешает). isFromLabel — из окна метки на главном экране
// («Обычный доступ»): по центру, как и оно; «Да» закрывает оба
@Parcelize
internal data class ChangeClosedFolderAccessPage(
    private val access: ClosedFolderAccess,
    private val isFromLabel: Boolean = false,
) : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.settings_closed_folder_access_title)

    override fun height(isWide: Boolean): MftlrsPageHeight =
        if (isFromLabel) MftlrsPageHeight.CONTENT else mftlrsChildPageHeight(isWide)

    override val isCentered: Boolean
        get() = isFromLabel

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    override val isBackOnOutsideTap: Boolean
        get() = true // тап мимо — к настройкам, а не закрыть их

    @Composable
    override fun MftlrsPageScope.Content() {
        if (isFromLabel) {
            val viewModel = LocalFileListViewModel.current
            ChangeClosedFolderAccessPageContent(
                onChange = {
                    viewModel.switchToOrdinaryAccess()
                    close()
                },
                onLater = { back() },
            )
            return
        }
        MftlrsChildPageContent {
            ChangeClosedFolderAccessPageContent(
                onChange = {
                    ClosedFolders.changeAccess(access)
                    back()
                },
                onLater = { back() },
            )
        }
    }
}

@Composable
private fun ChangeClosedFolderAccessPageContent(onChange: () -> Unit, onLater: () -> Unit) {
    MftlrsChoice(
        buttons = listOf(
            // Не android.R.string.yes: там «ОК»
            MftlrsChoiceButton(stringResource(R.string.file_properties_info_yes), MftlrsChoiceRole.PRIMARY, onChange),
            MftlrsChoiceButton(stringResource(R.string.maybe_later), MftlrsChoiceRole.CANCEL, onLater),
        ),
    ) {
        Text(
            text = stringResource(R.string.settings_closed_folder_access_message),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@PreviewLightDark
@Composable
private fun ChangeClosedFolderAccessPagePreview() {
    PagePreview(
        title = stringResource(R.string.settings_closed_folder_access_title),
        isDialog = false,
        hasBack = true,
        hasCancel = true,
    ) {
        ChangeClosedFolderAccessPageContent(onChange = {}, onLater = {})
    }
}
