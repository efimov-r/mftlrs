/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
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
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import java8.nio.file.Path
import kotlinx.coroutines.flow.drop
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.parseSymbolicLinkTargetInput
import me.zhanghai.android.files.file.relativizeSymbolicLinkTarget
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.filelist.NameInput
import me.zhanghai.android.files.filelist.SymbolicLinkCreation
import me.zhanghai.android.files.filelist.canCreateSymbolicLinksIn
import me.zhanghai.android.files.filelist.followSymbolicLinkName
import me.zhanghai.android.files.filelist.symbolicLinkTargetName
import me.zhanghai.android.files.ui.compose.MFTLRS_DIALOG_WIDTH
import me.zhanghai.android.files.ui.compose.MftlrsModal

// Шаг панели создания. isName — шаг 2 (приезжает справа); hasBack — есть «←» и «Назад» к выбору. DIRECTORY_ONLY — имя
// папки без выбора (выбор папки и сохранение для другого приложения): «Назад» закрывает панель
internal enum class FileListCreateStep(val isName: Boolean, val hasBack: Boolean) {
    CHOOSE(false, false),
    FILE(true, true),
    DIRECTORY(true, true),
    DIRECTORY_ONLY(true, false),
    LINK(true, true),
}

// Поля панели: у FileListRoot, переживают поворот и переезд между контейнерами. Новое открытие — clear()
@Stable
internal class FileListCreateInput(val name: TextFieldState, val link: FileListCreateLinkInput) {
    fun clear() {
        name.clearText()
        link.clear()
    }
}

@Composable
internal fun rememberFileListCreateInput(): FileListCreateInput {
    val name = rememberTextFieldState()
    val link = rememberFileListCreateLinkInput()
    return remember { FileListCreateInput(name, link) }
}

// Поля шага «Ссылка»
@Stable
internal class FileListCreateLinkInput(
    val target: TextFieldState,
    val name: TextFieldState,
    isRelativeState: MutableState<Boolean>,
) {
    var isRelative by isRelativeState

    fun clear() {
        target.clearText()
        name.clearText()
        isRelative = false
    }
}

@Composable
private fun rememberFileListCreateLinkInput(): FileListCreateLinkInput {
    val target = rememberTextFieldState()
    val name = rememberTextFieldState()
    val isRelative = rememberSaveable { mutableStateOf(false) }
    return remember { FileListCreateLinkInput(target, name, isRelative) }
}

private const val SLIDE_DURATION_MILLIS = 300

// Создание файла, папки или ссылки в MftlrsModal (узкое окно — панель снизу, широкое — окно по центру). Шаг 1 —
// «Файл», «Папка» или «Ссылка» (если в этой папке ссылки можно создавать), шаг 2 приезжает справа на то же место;
// у каждого шага своя высота, при смене она меняется плавно (createStepTransform). «Назад» и «←» на шаге 2 — к шагу 1;
// при открытой клавиатуре первое «Назад» прячет её. Открытие, шаг и закрытие — во FileListViewModel (panel); поля
// (input) — от вызывающего: переживают переезд между контейнерами
@Composable
internal fun FileListCreatePanel(
    panel: FileListUiState.CreatePanel?, // null — закрыта
    input: FileListCreateInput,
    directory: Path?, // текущая папка: где создаём ссылку и от чего считать цель
    windowInsets: Insets, // px
    onStepChange: (FileListCreateStep?) -> Unit, // null — закрыть
    onCreate: (name: String, isDirectory: Boolean) -> Int?, // ошибка для поля или null — создано, панель закрыта
    checkLinkName: (String) -> NameInput,
    onCreateLink: (target: Path, name: String, isRelative: Boolean) -> Unit,
    onClearLinkError: () -> Unit,
) {
    // Уходящая панель показывает последний шаг
    var lastPanel by remember { mutableStateOf(panel) }
    LaunchedEffect(panel) { if (panel != null) lastPanel = panel }
    val shownPanel = panel ?: lastPanel
    val shownStep = shownPanel?.step ?: FileListCreateStep.CHOOSE
    val link = input.link
    val canCreateLink = directory != null && canCreateSymbolicLinksIn(directory)

    CloseEffect(isOpen = panel != null)
    LinkInputEffects(link, directory, onClearLinkError)
    val pickTarget = rememberLauncherForActivityResult(FileListActivity.PickLinkTargetContract()) { target ->
        target?.let { link.target.setTextAndPlaceCursorAtEnd(it.toString()) } // путь в своём хранилище
    }

    val isWide = LocalConfiguration.current.isPersistentNavigation
    MftlrsModal(
        visible = panel != null,
        isWide = isWide,
        onDismissRequest = { onStepChange(null) },
        windowInsets = windowInsets,
        // Иначе диалог по ширине содержимого, от 280 dp; и окно во весь экран — плавная высота без дрожания (gotchas.md)
        dialogMinWidth = MFTLRS_DIALOG_WIDTH,
    ) {
        // Фокус — в окне содержимого: у окна по центру он свой
        val focusManager = LocalFocusManager.current
        val keyboardController = LocalSoftwareKeyboardController.current
        val hideKeyboard = {
            focusManager.clearFocus()
            keyboardController?.hide()
        }
        val close = { onStepChange(null) }
        val back = {
            hideKeyboard()
            onStepChange(FileListCreateStep.CHOOSE)
        }

        // Позже BackHandler панели и диалога — срабатывает первым
        BackHandler(enabled = panel?.step?.hasBack == true, onBack = back)

        AnimatedContent(
            targetState = shownStep,
            // Высота шага — только по содержимому, не по месту над клавиатурой: иначе анимация высоты гонится за
            // выезжающей клавиатурой и окно прыгает. Не влезло (альбомная ориентация с клавиатурой) — прокрутка
            modifier = Modifier
                .testTag("createPanel")
                .verticalScroll(rememberScrollState()),
            transitionSpec = { createStepTransform() },
            // Панель снизу растёт вверх (низ на месте), окно по центру — в обе стороны
            contentAlignment = if (isWide) Alignment.Center else Alignment.BottomCenter,
            label = "createStep",
        ) { contentStep ->
            when (contentStep) {
                FileListCreateStep.CHOOSE -> CreateChoice(canCreateLink = canCreateLink, onChoose = onStepChange)
                FileListCreateStep.LINK -> CreateLink(
                    link = link,
                    directory = directory,
                    creation = shownPanel?.linkCreation ?: SymbolicLinkCreation(),
                    checkName = checkLinkName,
                    onPickTarget = {
                        hideKeyboard()
                        directory?.let { pickTarget.launch(it) }
                    },
                    onBack = back,
                    onCancel = close,
                    onCreate = onCreateLink,
                )
                else -> CreateName(
                    step = contentStep,
                    name = input.name,
                    onBack = back,
                    onCancel = close,
                    onConfirm = { onCreate(input.name.text.toString(), contentStep != FileListCreateStep.FILE) },
                )
            }
        }
    }
}

// К шагу 2 — содержимое уезжает влево, к выбору — вправо, с затуханием. Высота меняется плавно за то же время: размер
// окна по центру от содержимого не зависит (окно во весь экран, MftlrsModal), петли с клавиатурой нет (gotchas.md)
private fun AnimatedContentTransitionScope<FileListCreateStep>.createStepTransform(): ContentTransform {
    val sign = if (targetState.isName) 1 else -1
    val enter = slideInHorizontally(tween(SLIDE_DURATION_MILLIS)) { sign * it } + fadeIn(tween(SLIDE_DURATION_MILLIS))
    val exit = slideOutHorizontally(tween(SLIDE_DURATION_MILLIS)) { -sign * it } + fadeOut(tween(SLIDE_DURATION_MILLIS))
    return enter togetherWith exit using SizeTransform { _, _ -> tween(SLIDE_DURATION_MILLIS) }
}

// Панель закрыта любым путём (тап мимо, «Отменить», создано): фокус снимается сразу — клавиатура не ждёт конца
// анимации ухода. Окно по центру уходит сразу, вместе со своим фокусом
@Composable
private fun CloseEffect(isOpen: Boolean) {
    val focusManager = LocalFocusManager.current
    val currentIsOpen by rememberUpdatedState(isOpen)

    LaunchedEffect(Unit) {
        snapshotFlow { currentIsOpen }
            .drop(1) // начальное значение — не закрытие
            .collect { if (!it) focusManager.clearFocus() }
    }
}

// Имя ссылки следует за целью, пока его не правили руками; любая правка убирает прежнюю ошибку
@Composable
private fun LinkInputEffects(link: FileListCreateLinkInput, directory: Path?, onClearLinkError: () -> Unit) {
    val currentOnClearLinkError by rememberUpdatedState(onClearLinkError)

    if (directory != null) {
        LaunchedEffect(link, directory) {
            var oldTargetName = symbolicLinkTargetName(directory, link.target.text.toString())
            snapshotFlow { link.target.text.toString() }.collect { text ->
                val targetName = symbolicLinkTargetName(directory, text)
                val name = link.name.text.toString()
                val newName = followSymbolicLinkName(name, oldTargetName, targetName)
                if (newName != name) link.name.setTextAndPlaceCursorAtEnd(newName)
                oldTargetName = targetName
            }
        }
    }
    LaunchedEffect(link) {
        snapshotFlow { Triple(link.target.text.toString(), link.name.text.toString(), link.isRelative) }
            .drop(1)
            .collect { currentOnClearLinkError() }
    }
}

// Шаг 1: заголовок в строке 48 dp, как у шага 2, под ним большие кнопки; высота — по содержимому
@Composable
private fun CreateChoice(canCreateLink: Boolean, onChoose: (FileListCreateStep) -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 16.dp),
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
            if (canCreateLink) {
                ChoiceTile(
                    titleRes = R.string.file_list_action_create_link,
                    iconRes = R.drawable.link_icon_control_normal_24dp,
                    modifier = Modifier.weight(1f),
                    onClick = { onChoose(FileListCreateStep.LINK) },
                )
            }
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
                textAlign = TextAlign.Center,
                overflow = TextOverflow.Ellipsis,
                maxLines = 1,
                style = MaterialTheme.typography.titleMedium,
            )
        }
    }
}

// Строка 48 dp: «←» (если есть куда) и заголовок шага 2. Высота одна при любом шаге
@Composable
private fun CreateStepHeader(title: String, onBack: (() -> Unit)?) {
    Row(
        modifier = Modifier
            .padding(bottom = 16.dp)
            .height(48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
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
            text = title,
            style = MaterialTheme.typography.titleLarge,
        )
    }
}

// «Отмена» и «Создать» справа внизу шага 2
@Composable
private fun CreateButtons(
    onCancel: () -> Unit,
    onCreate: (() -> Unit)?,
    createText: String,
    modifier: Modifier = Modifier
        .fillMaxWidth()
        .padding(top = 8.dp),
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
    ) {
        OutlinedButton(onClick = onCancel) { Text(stringResource(android.R.string.cancel)) }
        Button(onClick = { onCreate?.invoke() }, enabled = onCreate != null) { Text(createText) }
    }
}

// Шаг 2: «←» (если пришли с шага 1) и заголовок, поле имени в фокусе с клавиатурой, «Отмена» и «Создать»; Enter —
// «Создать». Под полем всегда строка под ошибку — высота не прыгает; ошибка пропадает при изменении текста
@Composable
private fun CreateName(
    step: FileListCreateStep,
    name: TextFieldState,
    onBack: () -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Int?,
) {
    var errorRes by rememberSaveable { mutableStateOf<Int?>(null) } // @StringRes
    val focusRequester = remember { FocusRequester() }
    val confirm = { errorRes = onConfirm() }

    LaunchedEffect(name) {
        snapshotFlow { name.text.toString() }
            .drop(1)
            .collect { errorRes = null }
    }
    LaunchedEffect(Unit) {
        withFrameNanos {} // шаг размещается в этом кадре
        focusRequester.requestFocus() // клавиатура выезжает вместе со сдвигом
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 16.dp),
    ) {
        CreateStepHeader(
            title = stringResource(
                if (step == FileListCreateStep.FILE) R.string.file_create_file_title else R.string.file_create_directory_title
            ),
            onBack = onBack.takeIf { step.hasBack },
        )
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
        CreateButtons(onCancel = onCancel, onCreate = confirm, createText = stringResource(R.string.file_list_action_create))
    }
}

// Шаг «Ссылка»: поле «Цель» с кнопкой выбора (файл или папка в этом хранилище) и «Имя ссылки» — без фокуса и
// клавиатуры: обычно цель выбирают кнопкой. Цель руками — абсолютный путь или от текущей папки, может не
// существовать (будет битая ссылка). «Абсолютная | Относительная» и строка того, что запишется, — как в окне
// «Создать ссылку»; ошибка — крупно внизу, панель остаётся. «Создать» неактивна без цели, с плохим именем и пока
// идёт создание
@Composable
private fun CreateLink(
    link: FileListCreateLinkInput,
    directory: Path?,
    creation: SymbolicLinkCreation,
    checkName: (String) -> NameInput,
    onPickTarget: () -> Unit,
    onBack: () -> Unit,
    onCancel: () -> Unit,
    onCreate: (target: Path, name: String, isRelative: Boolean) -> Unit,
) {
    val targetText = link.target.text.toString()
    val target = directory?.parseSymbolicLinkTargetInput(targetText)
    val nameText = link.name.text.toString().trim()
    val nameInput = checkName(nameText)
    val create: (() -> Unit)? = if (target != null && nameInput is NameInput.Valid && !creation.isCreating) {
        ({ onCreate(target, nameInput.name, link.isRelative) })
    } else {
        null
    }

    val isTargetInvalid = targetText.isNotBlank() && target == null
    // Пустое — без текста, кнопка неактивна; недопустимое или занятое — текст под полем
    val nameErrorRes = (nameInput as? NameInput.Invalid)?.errorRes?.takeIf { nameText.isNotEmpty() }
    // Пустая строка держит высоту: панель не прыгает, когда цель появится
    val targetString = when {
        target == null || directory == null -> ""
        link.isRelative -> directory.relativizeSymbolicLinkTarget(target)
        else -> target.toString()
    }

    // Не влезло по высоте — прокрутка всей панели (FileListCreatePanel). Раскладка одна на любую ширину окна
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        CreateStepHeader(title = stringResource(R.string.file_create_link_title), onBack = onBack)
        OutlinedTextField(
            state = link.target,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.file_create_link_target)) },
            trailingIcon = {
                IconButton(onClick = onPickTarget) {
                    Icon(
                        painter = painterResource(R.drawable.directory_icon_white_24dp),
                        contentDescription = stringResource(R.string.file_create_link_pick_target),
                    )
                }
            },
            isError = isTargetInvalid,
            supportingText = if (isTargetInvalid) {
                { Text(stringResource(R.string.file_list_path_error_invalid)) }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
            lineLimits = TextFieldLineLimits.SingleLine,
        )
        OutlinedTextField(
            state = link.name,
            modifier = Modifier.fillMaxWidth(),
            label = { Text(stringResource(R.string.file_list_create_link_name)) },
            isError = nameErrorRes != null,
            supportingText = nameErrorRes?.let { { Text(stringResource(it)) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = { create?.invoke() },
            lineLimits = TextFieldLineLimits.SingleLine,
        )
        SymbolicLinkKindRow(isRelative = link.isRelative, onIsRelativeChange = { link.isRelative = it })
        SymbolicLinkTargetLine(targetString)
        creation.error?.let { CreateLinksErrorText(it) }
        CreateButtons(
            onCancel = onCancel,
            onCreate = create,
            createText = stringResource(if (creation.error != null) R.string.retry else R.string.file_list_action_create),
        )
    }
}
