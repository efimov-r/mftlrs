/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.runtime.SideEffect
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import java8.nio.file.Path
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.drop
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.parseSymbolicLinkTargetInput
import me.zhanghai.android.files.file.relativizeSymbolicLinkTarget
import me.zhanghai.android.files.filelist.FileListActivity
import me.zhanghai.android.files.filelist.FileListUiState
import me.zhanghai.android.files.filelist.NameInput
import me.zhanghai.android.files.filelist.canCreateSymbolicLinksIn
import me.zhanghai.android.files.filelist.followSymbolicLinkName
import me.zhanghai.android.files.filelist.symbolicLinkTargetName
import me.zhanghai.android.files.ui.compose.MftlrsModal

// Шаг панели создания. DIRECTORY_ONLY — имя папки без выбора (выбор папки и сохранение для другого приложения):
// «Назад» закрывает панель
internal enum class FileListCreateStep(val isName: Boolean) {
    CHOOSE(false),
    FILE(true),
    DIRECTORY(true),
    DIRECTORY_ONLY(true),
    LINK(true),
}

// Поля шага «Ссылка»: у FileListRoot, переживают поворот и переезд между контейнерами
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
internal fun rememberFileListCreateLinkInput(): FileListCreateLinkInput {
    val target = rememberTextFieldState()
    val name = rememberTextFieldState()
    val isRelative = rememberSaveable { mutableStateOf(false) }
    return remember { FileListCreateLinkInput(target, name, isRelative) }
}

private const val SLIDE_DURATION_MILLIS = 300
private val DIALOG_WIDTH = 560.dp // окно по центру в широком окне — наибольшая ширина BasicAlertDialog

// Создание файла, папки или ссылки в MftlrsModal (узкое окно — панель снизу, широкое — окно по центру). Шаг 1 —
// «Файл», «Папка» или «Ссылка» (если в этой папке ссылки можно создавать), шаг 2 приезжает справа на то же место;
// высота — большая из шага 1 и последнего шага 2 (CreatePages). «Назад» и «←» на шаге 2 — к шагу 1; при открытой
// клавиатуре первое «Назад» прячет её. Поля (name, link) — от вызывающего: переживают переезд между контейнерами
@Composable
internal fun FileListCreatePanel(
    step: FileListCreateStep?, // null — закрыта
    name: TextFieldState,
    link: FileListCreateLinkInput,
    linkState: FileListUiState.CreateLink,
    directory: Path?, // текущая папка: где создаём ссылку и от чего считать цель
    windowInsets: Insets, // px
    onStepChange: (FileListCreateStep?) -> Unit,
    onCreate: (name: String, isDirectory: Boolean) -> Int?, // ошибка для поля или null — создано
    checkLinkName: (String) -> NameInput,
    onCreateLink: (target: Path, name: String, isRelative: Boolean) -> Unit,
    onClearLinkState: () -> Unit, // ссылка создана и панель закрыта или поля изменились — убрать прежнюю ошибку
) {
    // Уходящая панель показывает последний шаг
    var lastStep by remember { mutableStateOf(FileListCreateStep.CHOOSE) }
    LaunchedEffect(step) { if (step != null) lastStep = step }
    val shownStep = step ?: lastStep
    val screenFocusManager = LocalFocusManager.current
    val canCreateLink = directory != null && canCreateSymbolicLinksIn(directory)

    LinkInputEffects(link, directory, linkState, step, onStepChange, onClearLinkState) { screenFocusManager.clearFocus() }
    val pickTarget = rememberLauncherForActivityResult(FileListActivity.PickLinkTargetContract()) { target ->
        target?.let { link.target.setTextAndPlaceCursorAtEnd(it.toString()) } // путь в своём хранилище
    }

    val isWide = LocalConfiguration.current.isPersistentNavigation
    MftlrsModal(
        visible = step != null,
        isWide = isWide,
        onDismissRequest = {
            screenFocusManager.clearFocus() // панель уходит с анимацией: клавиатура ушла бы только в конце
            onStepChange(null)
        },
        windowInsets = windowInsets,
        dialogMinWidth = DIALOG_WIDTH, // иначе диалог по минимуму, 280 dp, и шаг ссылки не влезает по высоте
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
        val back = {
            hideKeyboard()
            onStepChange(FileListCreateStep.CHOOSE)
        }

        // Позже BackHandler панели и диалога — срабатывает первым
        BackHandler(
            enabled = step == FileListCreateStep.FILE || step == FileListCreateStep.DIRECTORY ||
                step == FileListCreateStep.LINK,
            onBack = back,
        )

        // Шаг 2 в раскладке и на шаге выбора — с последним выбранным типом
        var lastNameStep by remember { mutableStateOf(FileListCreateStep.FILE) }
        val nameStep = if (shownStep.isName) shownStep else lastNameStep
        SideEffect { lastNameStep = nameStep }
        val isNameShown = shownStep.isName

        CreatePages(
            isNameShown = isNameShown,
            hasChoice = nameStep != FileListCreateStep.DIRECTORY_ONLY,
            modifier = Modifier.testTag("createPanel"),
            choice = { CreateChoice(canCreateLink = canCreateLink, onChoose = onStepChange) },
        ) {
            if (nameStep == FileListCreateStep.LINK) {
                CreateLink(
                    isWide = isWide,
                    link = link,
                    directory = directory,
                    state = linkState,
                    checkName = checkLinkName,
                    onPickTarget = {
                        hideKeyboard()
                        directory?.let { pickTarget.launch(it) }
                    },
                    onBack = back,
                    onCancel = close,
                    onCreate = onCreateLink,
                )
            } else {
                CreateName(
                    step = nameStep,
                    isActive = isNameShown,
                    name = name,
                    onBack = back,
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
}

// Имя ссылки следует за целью, пока его не правили руками; любая правка убирает прежнюю ошибку; создана — панель
// закрывается. Вне MftlrsModal: работает и при закрытой панели (создание могло закончиться после «Отмены»)
@Composable
private fun LinkInputEffects(
    link: FileListCreateLinkInput,
    directory: Path?,
    linkState: FileListUiState.CreateLink,
    step: FileListCreateStep?,
    onStepChange: (FileListCreateStep?) -> Unit,
    onClearLinkState: () -> Unit,
    clearScreenFocus: () -> Unit,
) {
    val currentOnClearLinkState by rememberUpdatedState(onClearLinkState)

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
            .collect { currentOnClearLinkState() }
    }
    LaunchedEffect(linkState.isCreated) {
        if (!linkState.isCreated) return@LaunchedEffect
        if (step == FileListCreateStep.LINK) {
            clearScreenFocus()
            onStepChange(null)
        }
        currentOnClearLinkState()
    }
}

// Оба шага всегда в раскладке: высота — большая из двух, окно при сдвиге не меняет размер; другой тип на шаге 2
// (ссылка выше файла) — высота плавно меняется. Неактивный шаг не размещается: его не видно, в него не попадают
// касания, фокус, Tab и TalkBack. К имени — сдвиг влево, к выбору — вправо, с затуханием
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

// Шаг 1: заголовок сверху в строке 48 dp, как у шага 2 (заголовки при сдвиге на одном уровне); большие кнопки —
// внизу, на линии кнопок шага 2. Свободное место (шаг 2 выше) — между ними
@Composable
private fun CreateChoice(canCreateLink: Boolean, onChoose: (FileListCreateStep) -> Unit) {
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
private fun CreateStepHeader(title: String, onBack: (() -> Unit)?, bottomPadding: Dp = 16.dp) {
    Row(
        modifier = Modifier
            .padding(bottom = bottomPadding)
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
        CreateStepHeader(
            title = stringResource(
                if (step == FileListCreateStep.FILE) R.string.file_create_file_title else R.string.file_create_directory_title
            ),
            onBack = onBack.takeIf { step != FileListCreateStep.DIRECTORY_ONLY },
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
    isWide: Boolean,
    link: FileListCreateLinkInput,
    directory: Path?,
    state: FileListUiState.CreateLink,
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
    val create: (() -> Unit)? = if (target != null && nameInput is NameInput.Valid && !state.isCreating) {
        ({ onCreate(target, nameInput.name, link.isRelative) })
    } else {
        null
    }

    val isTargetInvalid = targetText.isNotBlank() && target == null
    val targetField = @Composable { modifier: Modifier ->
        OutlinedTextField(
            state = link.target,
            modifier = modifier,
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
    }
    // Пустое — без текста, кнопка неактивна; недопустимое или занятое — текст под полем
    val nameErrorRes = (nameInput as? NameInput.Invalid)?.errorRes?.takeIf { nameText.isNotEmpty() }
    val nameField = @Composable { modifier: Modifier ->
        OutlinedTextField(
            state = link.name,
            modifier = modifier,
            label = { Text(stringResource(R.string.file_list_create_link_name)) },
            isError = nameErrorRes != null,
            supportingText = nameErrorRes?.let { { Text(stringResource(it)) } },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
            onKeyboardAction = { create?.invoke() },
            lineLimits = TextFieldLineLimits.SingleLine,
        )
    }
    // Пустая строка держит высоту: панель не прыгает, когда цель появится
    val targetString = when {
        target == null || directory == null -> ""
        link.isRelative -> directory.relativizeSymbolicLinkTarget(target)
        else -> target.toString()
    }
    val buttons = @Composable { modifier: Modifier ->
        CreateButtons(
            onCancel = onCancel,
            onCreate = create,
            createText = stringResource(if (state.error != null) R.string.retry else R.string.file_list_action_create),
            modifier = modifier,
        )
    }

    // Не влезло по высоте (ошибка в окне по центру в альбомной ориентации) — прокрутка, а не обрезанные кнопки
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp)
            .padding(bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (isWide) {
            // Широкое окно (альбомная ориентация телефона — по высоте ~300 dp, планшет) — широко и низко: «Абсолютная |
            // Относительная» в строке заголовка, поля в ряд, внизу слева от кнопок — строка цели, а при ошибке — ошибка
            // (цель и так видна в поле, а ошибка уходит при любой правке)
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CreateStepHeader(
                    title = stringResource(R.string.file_create_link_title),
                    onBack = onBack,
                    bottomPadding = 0.dp,
                )
                Box(modifier = Modifier.weight(1f)) {
                    SymbolicLinkKindRow(isRelative = link.isRelative, onIsRelativeChange = { link.isRelative = it })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                targetField(Modifier.weight(1f))
                nameField(Modifier.weight(1f))
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val error = state.error
                if (error != null) {
                    Column(modifier = Modifier.weight(1f)) { CreateLinksErrorText(error) }
                } else {
                    SymbolicLinkTargetLine(targetString, Modifier.weight(1f))
                }
                buttons(Modifier)
            }
        } else {
            CreateStepHeader(title = stringResource(R.string.file_create_link_title), onBack = onBack)
            targetField(Modifier.fillMaxWidth())
            nameField(Modifier.fillMaxWidth())
            SymbolicLinkKindRow(isRelative = link.isRelative, onIsRelativeChange = { link.isRelative = it })
            SymbolicLinkTargetLine(targetString)
            state.error?.let { CreateLinksErrorText(it) }
            buttons(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            )
        }
    }
}
