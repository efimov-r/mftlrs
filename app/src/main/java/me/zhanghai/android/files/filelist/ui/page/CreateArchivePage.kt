/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui.page

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.tooling.preview.PreviewLightDark
import androidx.compose.ui.unit.dp
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.filelist.data.CreateArchiveType
import me.zhanghai.android.files.filelist.defaultArchiveName
import me.zhanghai.android.files.filelist.ui.LocalFileListViewModel
import me.zhanghai.android.files.ui.compose.MftlrsIconButton
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageInput
import me.zhanghai.android.files.ui.page.MftlrsPageInputContent
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.PagePreview
import me.zhanghai.android.files.ui.page.mftlrsPageFocus
import me.zhanghai.android.files.ui.page.rememberMftlrsPageInputFocus
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState

// «Архивировать» в меню файла и в панели выделения: имя без расширения (выделено), тип, пароль — только у ZIP. Файлы —
// из FileListViewModel.archiveFiles (FileItemSet в Parcel не кладём), снимок при открытии. Тип запоминается сразу при
// выборе, как было у RadioGroup
@Parcelize
internal data object CreateArchivePage : MftlrsPage {
    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_create_archive_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val screen = LocalFileListViewModel.current
        val files = rememberMftlrsPageObject("files") { screen.archiveFiles }
        val initialName = remember(files) { defaultArchiveName(files).orEmpty() }
        val name = rememberMftlrsPageTextFieldState("name", initialName, TextRange(0, initialName.length))
        val password = rememberMftlrsPageTextFieldState("password")
        var type by rememberMftlrsPageState("type") { screen.createArchiveType }
        var isPasswordVisible by rememberMftlrsPageState("isPasswordVisible") { false }
        val focus = rememberMftlrsPageInputFocus()

        MftlrsPageInput(
            state = name,
            confirmText = stringResource(R.string.file_list_action_create),
            onConfirm = { screen.onCreateArchiveOk(files, name.text.toString(), type, password.text.toString()) },
            focus = focus,
        ) {
            CreateArchiveOptions(
                type = type,
                onTypeChange = {
                    type = it
                    screen.createArchiveType = it
                },
                password = password,
                isPasswordVisible = isPasswordVisible,
                onPasswordVisibleChange = { isPasswordVisible = it },
                passwordModifier = Modifier.mftlrsPageFocus(focus, "password"),
            )
        }
    }
}

@Composable
private fun CreateArchiveOptions(
    type: CreateArchiveType,
    onTypeChange: (CreateArchiveType) -> Unit,
    password: TextFieldState,
    isPasswordVisible: Boolean,
    onPasswordVisibleChange: (Boolean) -> Unit,
    passwordModifier: Modifier = Modifier,
) {
    Row(modifier = Modifier.fillMaxWidth().selectableGroup()) {
        for (option in CreateArchiveType.entries) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .selectable(selected = option == type, role = Role.RadioButton, onClick = { onTypeChange(option) }),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = option == type, onClick = null)
                Text(
                    text = stringResource(option.titleRes),
                    modifier = Modifier.padding(start = 8.dp),
                    style = MaterialTheme.typography.bodyLarge,
                )
            }
        }
    }
    if (type.isPasswordSupported) {
        PasswordField(password, isPasswordVisible, onPasswordVisibleChange, passwordModifier)
    }
}

@Composable
private fun PasswordField(
    state: TextFieldState,
    isVisible: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    modifier: Modifier,
) {
    OutlinedSecureTextField(
        state = state,
        modifier = modifier.fillMaxWidth(),
        label = { Text(stringResource(R.string.file_create_archive_password)) },
        textObfuscationMode = if (isVisible) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
        trailingIcon = {
            MftlrsIconButton(onClick = { onVisibleChange(!isVisible) }) {
                Icon(
                    painter = painterResource(
                        if (isVisible) {
                            com.google.android.material.R.drawable.design_ic_visibility_off
                        } else {
                            com.google.android.material.R.drawable.design_ic_visibility
                        }
                    ),
                    contentDescription = stringResource(
                        com.google.android.material.R.string.password_toggle_content_description
                    ),
                )
            }
        },
    )
}

@PreviewLightDark
@Composable
private fun CreateArchivePagePreview() {
    PagePreview(title = stringResource(R.string.file_create_archive_title), isDialog = true, hasCancel = true) {
        MftlrsPageInputContent(
            state = rememberTextFieldState("Documents"),
            errorRes = null,
            confirmText = stringResource(R.string.file_list_action_create),
            onConfirm = {},
            onCancel = {},
        ) {
            CreateArchiveOptions(
                type = CreateArchiveType.entries.first { it.isPasswordSupported }, // с полем пароля
                onTypeChange = {},
                password = rememberTextFieldState(),
                isPasswordVisible = false,
                onPasswordVisibleChange = {},
            )
        }
    }
}
