/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.drop
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.compose.MftlrsModal

// Шаг панели создания. DIRECTORY_ONLY — имя папки без выбора (выбор папки и сохранение для другого приложения):
// «Назад» закрывает панель
internal enum class FileListCreateStep(val isName: Boolean) {
    CHOOSE(false),
    FILE(true),
    DIRECTORY(true),
    DIRECTORY_ONLY(true),
}

private const val SLIDE_DURATION_MILLIS = 300

// Создание файла или папки в MftlrsModal (узкое окно — панель снизу, широкое — окно по центру). Шаг 1 — «Файл» или
// «Папка», шаг 2 приезжает справа на то же место — поле имени; высота у шагов одна (CreatePages). «Назад» и «←» на шаге 2 — к шагу 1; при открытой
// клавиатуре первое «Назад» прячет её. Поле имени (name) — от вызывающего: переживает переезд между контейнерами
@Composable
internal fun FileListCreatePanel(
    step: FileListCreateStep?, // null — закрыта
    name: TextFieldState,
    windowInsets: Insets, // px
    onStepChange: (FileListCreateStep?) -> Unit,
    onCreate: (name: String, isDirectory: Boolean) -> Int?, // ошибка для поля или null — создано
) {
    // Уходящая панель показывает последний шаг
    var lastStep by remember { mutableStateOf(FileListCreateStep.CHOOSE) }
    LaunchedEffect(step) { if (step != null) lastStep = step }
    val shownStep = step ?: lastStep
    val screenFocusManager = LocalFocusManager.current

    MftlrsModal(
        visible = step != null,
        isWide = LocalConfiguration.current.isPersistentNavigation,
        onDismissRequest = {
            screenFocusManager.clearFocus() // панель уходит с анимацией: клавиатура ушла бы только в конце
            onStepChange(null)
        },
        windowInsets = windowInsets,
    ) {
        // Фокус — в окне содержимого: у окна по центру он свой
        val focusManager = LocalFocusManager.current
        val keyboardController = LocalSoftwareKeyboardController.current
        val hideKeyboard = {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
        val close = {
            hideKeyboard()
            onStepChange(null)
        }

        // Позже BackHandler панели и диалога — срабатывает первым
        BackHandler(enabled = step == FileListCreateStep.FILE || step == FileListCreateStep.DIRECTORY) {
            hideKeyboard()
            onStepChange(FileListCreateStep.CHOOSE)
        }

        // Шаг имени в раскладке и на шаге выбора — с последним выбранным типом
        var lastNameStep by remember { mutableStateOf(FileListCreateStep.FILE) }
        val nameStep = if (shownStep.isName) shownStep else lastNameStep
        SideEffect { lastNameStep = nameStep }
        val isNameShown = shownStep.isName

        CreatePages(
            isNameShown = isNameShown,
            hasChoice = nameStep != FileListCreateStep.DIRECTORY_ONLY,
            modifier = Modifier.testTag("createPanel"),
            choice = { CreateChoice(onChoose = onStepChange) },
        ) {
            CreateName(
                step = nameStep,
                isActive = isNameShown,
                name = name,
                onBack = {
                    hideKeyboard()
                    onStepChange(FileListCreateStep.CHOOSE)
                },
                onCancel = close,
                onConfirm = {
                    val errorRes = onCreate(name.text.toString(), nameStep != FileListCreateStep.FILE)
                    if (errorRes == null) close()
                    errorRes
                },
            )
        }
    }
}

// Оба шага всегда в раскладке: высота — большая из двух, окно при сдвиге не меняет размер. Неактивный шаг не
// размещается: его не видно, в него не попадают касания, фокус, Tab и TalkBack. К имени — сдвиг влево, к выбору —
// вправо, с затуханием
@Composable
private fun CreatePages(
    isNameShown: Boolean,
    hasChoice: Boolean, // нет — только имя (DIRECTORY_ONLY)
    modifier: Modifier = Modifier,
    choice: @Composable () -> Unit,
    name: @Composable () -> Unit,
) {
    val progress = remember { Animatable(if (isNameShown) 1f else 0f) } // 0 — выбор, 1 — имя
    val choiceContent: @Composable () -> Unit = if (hasChoice) choice else ({})

    LaunchedEffect(isNameShown) {
        progress.animateTo(if (isNameShown) 1f else 0f, tween(SLIDE_DURATION_MILLIS))
    }

    Layout(
        contents = listOf(choiceContent, name),
        modifier = modifier.clipToBounds(),
    ) { (choiceMeasurables, nameMeasurables), constraints ->
        val pageConstraints = constraints.copy(minHeight = 0)
        val namePlaceable = nameMeasurables.first().measure(pageConstraints)
        // Выбор растягивается до высоты имени: его кнопки — внизу, на линии кнопок имени
        val choicePlaceable = choiceMeasurables.firstOrNull()
            ?.measure(pageConstraints.copy(minHeight = namePlaceable.height.coerceAtMost(pageConstraints.maxHeight)))
        val width = maxOf(choicePlaceable?.width ?: 0, namePlaceable.width)
        val height = maxOf(choicePlaceable?.height ?: 0, namePlaceable.height)

        layout(width, height) {
            val value = progress.value // читается при размещении: кадр анимации — без новой композиции
            if (choicePlaceable != null && (value < 1f || !isNameShown)) {
                choicePlaceable.placeWithLayer(-(value * width).roundToInt(), 0) { alpha = 1f - value }
            }
            if (value > 0f || isNameShown) {
                namePlaceable.placeWithLayer(((1f - value) * width).roundToInt(), 0) { alpha = value }
            }
        }
    }
}

// Шаг 1: заголовок сверху в строке 48 dp, как у шага имени (заголовки при сдвиге на одном уровне); две большие
// кнопки — внизу, на линии кнопок шага имени. Свободное место (шаг имени выше) — между ними
@Composable
private fun CreateChoice(onChoose: (FileListCreateStep) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Box(
            modifier = Modifier
                .padding(bottom = 16.dp)
                .height(48.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text = stringResource(R.string.file_list_action_create),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ChoiceTile(
                titleRes = R.string.file_list_action_create_file,
                iconRes = R.drawable.file_icon_white_24dp,
                modifier = Modifier.weight(1f),
                onClick = { onChoose(FileListCreateStep.FILE) },
            )
            ChoiceTile(
                titleRes = R.string.file_list_action_create_directory,
                iconRes = R.drawable.directory_icon_white_24dp,
                modifier = Modifier.weight(1f),
                onClick = { onChoose(FileListCreateStep.DIRECTORY) },
            )
        }
    }
}

@Composable
private fun ChoiceTile(
    @StringRes titleRes: Int,
    @DrawableRes iconRes: Int,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier.height(96.dp),
        shape = MaterialTheme.shapes.large,
        contentPadding = PaddingValues(8.dp),
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(
                painter = painterResource(iconRes),
                contentDescription = null,
                modifier = Modifier.size(32.dp),
            )
            Text(
                text = stringResource(titleRes),
                modifier = Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

// Шаг 2: «←» (если пришли с шага 1) и заголовок, поле имени в фокусе с клавиатурой, «Отмена» и «Создать»; Enter —
// «Создать». Под полем всегда строка под ошибку — высота не прыгает; ошибка пропадает при изменении текста.
// В раскладке и на шаге выбора (isActive = false): фокус — только когда шаг показан
@Composable
private fun CreateName(
    step: FileListCreateStep,
    isActive: Boolean,
    name: TextFieldState,
    onBack: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Int?,
) {
    var errorRes by rememberSaveable { mutableStateOf<Int?>(null) } // @StringRes
    val focusRequester = remember { FocusRequester() }
    val confirm = { errorRes = onConfirm() }
    val canGoBack = step != FileListCreateStep.DIRECTORY_ONLY

    LaunchedEffect(name) {
        snapshotFlow { name.text.toString() }
            .drop(1)
            .collect { errorRes = null }
    }
    LaunchedEffect(isActive) {
        if (isActive) {
            withFrameNanos {} // шаг размещается в этом кадре
            focusRequester.requestFocus() // клавиатура выезжает вместе со сдвигом
        } else {
            errorRes = null
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 16.dp),
    ) {
        Row(
            modifier = Modifier
                .padding(bottom = 16.dp)
                .height(48.dp), // как с «←»: высота одна при любом шаге
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (canGoBack) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.padding(end = 4.dp),
                ) {
                    Icon(
                        painter = painterResource(androidx.appcompat.R.drawable.abc_ic_ab_back_material),
                        contentDescription = stringResource(androidx.appcompat.R.string.abc_action_bar_up_description),
                    )
                }
            }
            Text(
                text = stringResource(
                    if (step == FileListCreateStep.FILE) {
                        R.string.file_create_file_title
                    } else {
                        R.string.file_create_directory_title
                    },
                ),
                style = MaterialTheme.typography.titleLarge,
            )
        }
        OutlinedTextField(
            state = name,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(focusRequester),
            isError = errorRes != null,
            supportingText = { Text(errorRes?.let { stringResource(it) }.orEmpty()) }, // пустая строка держит место
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = { confirm() },
            lineLimits = TextFieldLineLimits.SingleLine,
        )
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
        ) {
            OutlinedButton(onClick = onCancel) { Text(stringResource(android.R.string.cancel)) }
            Button(onClick = confirm) { Text(stringResource(R.string.file_list_action_create)) }
        }
    }
}
