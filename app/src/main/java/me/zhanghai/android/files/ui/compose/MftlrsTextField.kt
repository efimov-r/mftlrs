/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.compose

import androidx.annotation.DrawableRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActionScope
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP

private const val PICK_FIELD_MAX_LINES = 3
private val PICK_FIELD_TOP_PADDING = 8.dp // подпись на рамке: OutlinedTextField держит над рамкой столько

// Текстовые поля приложения — только эти обёртки, не OutlinedTextField / BasicTextField / TextField M3 напрямую: вид
// и поведение меняются в одном месте. Однострочные, кроме поля формы с maxLines > 1; состояние — TextFieldState
// вызывающего, рисуются старым полем на TextFieldValue (TextFieldStateValue внизу): выделенный при открытии текст не
// даёт ручек и рывков (gotchas.md). Enter: imeAction — кнопка клавиатуры, onImeAction — что она делает (null — по
// умолчанию: Next — к следующему полю, остальные — спрятать клавиатуру)

// Поле формы с рамкой. placeholder — в пустом поле, когда подпись (label) ушла на рамку: при фокусе (у старого поля нет
// labelPosition — подпись над рамкой всегда). supportingText — строка под полем (ошибка, подсказка): null — строки нет,
// "" — пустая строка держит место, чтобы окно не прыгало при появлении ошибки; isError — красная. keyboardType и
// autoCorrectEnabled — адреса, порты, имена пользователей: клавиатура не правит их. minLines и maxLines больше 1 —
// многострочное (ключ SFTP), isMonospace — моноширинный шрифт
@Composable
fun MftlrsTextField(
    state: TextFieldState,
    modifier: Modifier = Modifier,
    label: String? = null,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    isEnabled: Boolean = true,
    trailingIcon: (@Composable () -> Unit)? = null,
    keyboardType: KeyboardType = KeyboardType.Unspecified,
    autoCorrectEnabled: Boolean? = null,
    minLines: Int = 1,
    maxLines: Int = 1,
    isMonospace: Boolean = false,
    imeAction: ImeAction = ImeAction.Default,
    onImeAction: (() -> Unit)? = null,
) {
    val field = rememberTextFieldStateValue(state)
    val textStyle = LocalTextStyle.current
    OutlinedTextField(
        value = field.value,
        onValueChange = field::onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = isEnabled,
        textStyle = if (isMonospace) textStyle.copy(fontFamily = FontFamily.Monospace) else textStyle,
        label = label?.let { { Text(it) } },
        placeholder = placeholder?.let { { Text(it) } },
        trailingIcon = trailingIcon,
        supportingText = supportingText?.let { { Text(it) } },
        isError = isError,
        keyboardOptions = KeyboardOptions(
            keyboardType = keyboardType,
            autoCorrectEnabled = autoCorrectEnabled,
            imeAction = imeAction,
        ),
        keyboardActions = keyboardActions(onImeAction),
        singleLine = maxLines == 1,
        maxLines = maxLines,
        minLines = minLines,
    )
}

// Пароль: поле формы с точками вместо символов и глазом справа; копировать и вырезать нельзя. Видимость — у
// вызывающего (переживает смену ширины окна). placeholder, supportingText, isError — как у MftlrsTextField
@Composable
fun MftlrsPasswordField(
    state: TextFieldState,
    label: String,
    isVisible: Boolean,
    onVisibleChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    supportingText: String? = null,
    isError: Boolean = false,
    isEnabled: Boolean = true,
    imeAction: ImeAction = ImeAction.Default,
    onImeAction: (() -> Unit)? = null,
) {
    val field = rememberTextFieldStateValue(state)
    OutlinedTextField(
        value = field.value,
        onValueChange = field::onValueChange,
        modifier = modifier.fillMaxWidth(),
        enabled = isEnabled,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        supportingText = supportingText?.let { { Text(it) } },
        isError = isError,
        trailingIcon = {
            MftlrsIconButton(
                onClick = { onVisibleChange(!isVisible) },
                label = stringResource(com.google.android.material.R.string.password_toggle_content_description),
            ) {
                Icon(
                    painter = painterResource(
                        if (isVisible) {
                            com.google.android.material.R.drawable.design_ic_visibility_off
                        } else {
                            com.google.android.material.R.drawable.design_ic_visibility
                        }
                    ),
                    contentDescription = null,
                )
            }
        },
        visualTransformation = if (isVisible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(
            keyboardType = KeyboardType.Password,
            autoCorrectEnabled = false,
            imeAction = imeAction,
        ),
        keyboardActions = keyboardActions(onImeAction),
        singleLine = true,
    )
}

// Значение, которое не печатают, а выбирают в другом окне (папка закладки): вид поля формы, тап по любому месту —
// onClick. Длинное — до трёх строк. Для TalkBack — одна кнопка «подпись, значение»
@Composable
fun MftlrsPickField(
    text: String,
    label: String,
    @DrawableRes iconRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier = modifier) {
        OutlinedTextField(
            value = text,
            onValueChange = {},
            modifier = Modifier
                .fillMaxWidth()
                .focusProperties { canFocus = false }
                .clearAndSetSemantics {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { Icon(painter = painterResource(iconRes), contentDescription = null) },
            maxLines = PICK_FIELD_MAX_LINES,
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(top = PICK_FIELD_TOP_PADDING)
                .clip(OutlinedTextFieldDefaults.shape)
                .clickable(role = Role.Button, onClick = onClick)
                .semantics { contentDescription = "$label, $text" },
        )
    }
}

// Поле без рамки и подписи — в панели или над списком, как EditText с background="@null": текст bodyLarge, подсказка
// (hint) на месте пустого текста, значок слева (leadingIconRes, 24 dp, через MFTLRS_ICON_TEXT_GAP). Высоту и отступы задаёт modifier
@Composable
fun MftlrsBareTextField(
    state: TextFieldState,
    hint: String,
    modifier: Modifier = Modifier,
    @DrawableRes leadingIconRes: Int? = null,
    imeAction: ImeAction = ImeAction.Default,
    onImeAction: (() -> Unit)? = null,
) {
    val field = rememberTextFieldStateValue(state)
    val textStyle = MaterialTheme.typography.bodyLarge
    BasicTextField(
        value = field.value,
        onValueChange = field::onValueChange,
        modifier = modifier,
        textStyle = textStyle.copy(color = MaterialTheme.colorScheme.onSurface),
        singleLine = true,
        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        keyboardActions = keyboardActions(onImeAction),
        decorationBox = { innerTextField ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (leadingIconRes != null) {
                    Icon(
                        painter = painterResource(leadingIconRes),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.width(MFTLRS_ICON_TEXT_GAP))
                }
                Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (state.text.isEmpty()) {
                        Text(
                            text = hint,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            style = textStyle,
                        )
                    }
                    innerTextField()
                }
            }
        },
    )
}

private fun keyboardActions(onImeAction: (() -> Unit)?): KeyboardActions =
    if (onImeAction == null) {
        KeyboardActions.Default
    } else {
        val action: KeyboardActionScope.() -> Unit = { onImeAction() }
        KeyboardActions(
            onDone = action,
            onGo = action,
            onNext = action,
            onPrevious = action,
            onSearch = action,
            onSend = action,
        )
    }

// TextFieldState для старого поля (value / onValueChange). Старое — потому что у поля на TextFieldState выделение кодом
// сразу показывает две ручки, каждая — отдельное окно, и окно с полем открывается рывками; у старого ручки — только после
// касания. Источник правды — state: текст и выделение читаются из него, правки пишутся в него, поэтому вызывающий
// хранит и читает state как обычно. Своё — только область составления (composition) клавиатуры
@Stable
private class TextFieldStateValue(private val state: TextFieldState) {
    private var composition by mutableStateOf<TextRange?>(null)

    val value: TextFieldValue
        get() = TextFieldValue(state.text.toString(), state.selection, composition)

    fun onValueChange(newValue: TextFieldValue) {
        composition = newValue.composition
        val isTextChanged = state.text.toString() != newValue.text
        if (!isTextChanged && state.selection == newValue.selection) return

        state.edit {
            if (isTextChanged) {
                replace(0, length, newValue.text)
            }
            selection = newValue.selection
        }
    }
}

@Composable
private fun rememberTextFieldStateValue(state: TextFieldState): TextFieldStateValue =
    remember(state) { TextFieldStateValue(state) }
