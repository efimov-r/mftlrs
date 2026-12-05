/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.settings

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.Dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.provider.root.RootStrategy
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

// Смена root-доступа, пока идут файловые операции, — вопрос поверх настроек: «Да» — сменить и назад, «Возможно позже» —
// назад без смены. В узком окне — на всю высоту, кнопки вверху под текстом: панель настроек не сжимается до вопроса
// (владелец, 2026-12-05: окно редкое, пустое место не мешает)
@Parcelize
internal data class ChangeRootStrategyPage(private val rootStrategy: RootStrategy) : MftlrsPage {
    @Composable
    override fun title(): String = stringResource(R.string.settings_root_strategy_title)

    override fun height(isWide: Boolean): MftlrsPageHeight = mftlrsChildPageHeight(isWide)

    override val dialogWidth: Dp
        get() = MFTLRS_QUESTION_DIALOG_WIDTH

    override val hasCancel: Boolean
        get() = true

    override val isBackOnOutsideTap: Boolean
        get() = true // тап мимо — к настройкам, а не закрыть их

    @Composable
    override fun MftlrsPageScope.Content() {
        val jobCount = remember { FileJobService.runningJobCount }

        MftlrsChildPageContent {
            ChangeRootStrategyPageContent(
                jobCount = jobCount,
                onChange = {
                    Settings.ROOT_STRATEGY.putValue(rootStrategy)
                    back()
                },
                onLater = { back() },
            )
        }
    }
}

@Composable
private fun ChangeRootStrategyPageContent(jobCount: Int, onChange: () -> Unit, onLater: () -> Unit) {
    MftlrsChoice(
        buttons = listOf(
            MftlrsChoiceButton(stringResource(android.R.string.yes), MftlrsChoiceRole.PRIMARY, onChange),
            MftlrsChoiceButton(stringResource(R.string.maybe_later), MftlrsChoiceRole.CANCEL, onLater),
        ),
    ) {
        Text(
            text = pluralStringResource(R.plurals.settings_root_strategy_message_format, jobCount, jobCount),
            style = MaterialTheme.typography.bodyLarge,
        )
    }
}

@PreviewLightDark
@Composable
private fun ChangeRootStrategyPagePreview() {
    PagePreview(
        title = stringResource(R.string.settings_root_strategy_title),
        isDialog = false,
        hasBack = true,
        hasCancel = true,
    ) {
        ChangeRootStrategyPageContent(jobCount = 2, onChange = {}, onLater = {})
    }
}
