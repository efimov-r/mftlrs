/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.fileproperties.permission

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.activity.compose.LocalActivity
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.dimensionResource
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.imageLoader
import java8.nio.file.Path
import kotlinx.coroutines.runInterruptible
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.file.FileItem
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.ui.page.MftlrsChildPageContent
import me.zhanghai.android.files.ui.page.mftlrsChildPageHeight
import me.zhanghai.android.files.provider.common.ByteString
import me.zhanghai.android.files.provider.common.PosixFileAttributes
import me.zhanghai.android.files.provider.common.PosixFileModeBit
import me.zhanghai.android.files.provider.common.PosixGroup
import me.zhanghai.android.files.provider.common.PosixPrincipal
import me.zhanghai.android.files.provider.common.PosixUser
import me.zhanghai.android.files.provider.common.toByteString
import me.zhanghai.android.files.ui.compose.MftlrsBareTextField
import me.zhanghai.android.files.ui.compose.MftlrsCheckboxRow
import me.zhanghai.android.files.ui.compose.MftlrsChoice
import me.zhanghai.android.files.ui.compose.MftlrsChoiceButton
import me.zhanghai.android.files.ui.compose.MftlrsChoiceRole
import me.zhanghai.android.files.ui.compose.MftlrsOutlinedButton
import me.zhanghai.android.files.ui.compose.MftlrsSectionHeader
import me.zhanghai.android.files.ui.compose.MftlrsStatefulContent
import me.zhanghai.android.files.ui.compose.rememberMftlrsLoad
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.MftlrsPageHeight
import me.zhanghai.android.files.ui.page.MftlrsPageInput
import me.zhanghai.android.files.ui.page.MftlrsPageScope
import me.zhanghai.android.files.ui.page.rememberIsMftlrsPageTransitionFinished
import me.zhanghai.android.files.ui.page.rememberMftlrsPageObject
import me.zhanghai.android.files.ui.page.rememberMftlrsPageState
import me.zhanghai.android.files.ui.page.rememberMftlrsPageTextFieldState
import me.zhanghai.android.files.ui.theme.MFTLRS_ICON_TEXT_GAP
import me.zhanghai.android.files.ui.theme.MFTLRS_ROW_MIN_HEIGHT
import me.zhanghai.android.files.util.Success

// Страницы раздела «Права» поверх «Свойств» (были SetOwnerDialogFragment, SetGroupDialogFragment,
// SetModeDialogFragment, SetSeLinuxContextDialogFragment, потом диалоги). ОК запускает задачу FileJobService, если
// что-то изменилось или отмечено «Рекурсивно», и возвращает к «Свойствам»; «Отмена» и «←» — назад без изменений

internal enum class PrincipalType(
    @StringRes val titleRes: Int,
    @StringRes val idLabelRes: Int,
    @DrawableRes val iconRes: Int,
) {
    OWNER(
        R.string.file_properties_permission_set_owner_title,
        R.string.file_properties_permission_uid,
        R.drawable.person_icon_control_normal_24dp,
    ),
    GROUP(
        R.string.file_properties_permission_set_group_title,
        R.string.file_properties_permission_gid,
        R.drawable.people_icon_control_normal_24dp,
    );

    fun of(file: FileItem): PosixPrincipal {
        val attributes = file.attributes as PosixFileAttributes
        return when (this) {
            OWNER -> attributes.owner()!!
            GROUP -> attributes.group()!!
        }
    }

    fun startJob(path: Path, id: Int, name: ByteString?, isRecursive: Boolean, context: Context, taskId: Int?) {
        when (this) {
            OWNER -> FileJobService.setOwner(path, PosixUser(id, name), isRecursive, context, taskId)
            GROUP -> FileJobService.setGroup(path, PosixGroup(id, name), isRecursive, context, taskId)
        }
    }
}

// Для файла на этом телефоне, только через root; на сервере — SetPrincipalIdPage.
// Владелец или группа: выбор одного из пользователей (групп) и приложений. Список — три свёрнутых раздела (установленные
// приложения, системные приложения, системные пользователи или группы); при первом показе раскрыт раздел с текущим и
// список прокручен к нему. Текущего нет в списке (uid удалённого приложения) — строка с ним над разделами. С текстом в
// поиске — плоский список совпадений. Список читается при каждом открытии (все приложения с названиями — долго),
// показывается после сдвига страницы; читается дольше — крутилка
@Parcelize
internal data class SetPrincipalPage(val file: FileItem, val type: PrincipalType) : MftlrsPage {
    override fun height(isWide: Boolean): MftlrsPageHeight =
        mftlrsChildPageHeight(isWide, MftlrsPageHeight.BOUNDED)

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(type.titleRes)

    @Composable
    override fun MftlrsPageScope.Content() {
        val viewModel = viewModel { SetPrincipalViewModel() }
        val filePrincipal = type.of(file)
        val filePrincipalId = filePrincipal.id
        val isFirstShow = remember(viewModel) {
            val isFirst = viewModel.selectedId.value == null
            if (isFirst) viewModel.select(filePrincipalId)
            isFirst
        }
        var isScrollPending by rememberMftlrsPageState("isScrollPending") { isFirstShow }
        val selectedId by viewModel.selectedId.collectAsState()
        val loaded = rememberMftlrsLoad("principals", type) { runInterruptible { readPrincipals(type) } }
        val filter by viewModel.filter.collectAsState()
        val stateful = remember(loaded, filter) { loaded?.filtered(filter) }
        val filterState = rememberMftlrsPageTextFieldState("filter", viewModel.filter.value)
        var isRecursive by rememberMftlrsPageState("isRecursive") { false }
        // null — ещё не раскрывали: при первом показе раскроется раздел с текущим
        var expandedSections by rememberMftlrsPageState<Set<PrincipalSection>?>("expandedSections") { null }
        val listState = rememberMftlrsPageObject("list") { LazyListState() }
        val isListShown = rememberIsMftlrsPageTransitionFinished()
        val context = LocalContext.current
        val taskId = LocalActivity.current?.taskId
        val isFiltering = filterState.text.isNotEmpty()
        val principals = (stateful as? Success)?.value
        val entries = remember(principals, isFiltering, expandedSections) {
            principals?.let { principalEntries(it, filePrincipalId, isFiltering, expandedSections.orEmpty()) }
        }

        LaunchedEffect(filterState) {
            snapshotFlow { filterState.text.toString() }.collect { viewModel.setFilter(it) }
        }
        LaunchedEffect(principals) {
            if (principals == null || expandedSections != null || isFiltering) return@LaunchedEffect
            expandedSections = setOfNotNull(principals.find { it.id == filePrincipalId }?.section)
        }
        LaunchedEffect(entries, isListShown) {
            if (!isListShown || !isScrollPending || entries == null || expandedSections == null) return@LaunchedEffect
            // Строк раздела может ещё не быть: раздел раскрывается тем же кадром — ждём следующих entries
            val index = entries.indexOfFirst { it is PrincipalEntry.Item && it.principal.id == selectedId }
            if (index == -1) return@LaunchedEffect
            listState.scrollToItem((index - 1).coerceAtLeast(0)) // строка выше — тоже видна
            isScrollPending = false
        }

        val confirm = confirm@{
            back()
            val id = viewModel.selectedId.value ?: return@confirm
            if (!isRecursive && id == filePrincipalId) return@confirm
            val name = if (id == filePrincipalId) {
                filePrincipal.name?.toByteString()
            } else {
                val principals = (loaded as? Success)?.value ?: return@confirm
                (principals.find { it.id == id } ?: return@confirm).name?.toByteString()
            }
            type.startJob(file.path, id, name, isRecursive, context, taskId)
        }
        MftlrsChildPageContent(isScrollable = false) {
            MftlrsChoice(
                buttons = listOf(
                    MftlrsChoiceButton(stringResource(android.R.string.ok), MftlrsChoiceRole.PRIMARY, confirm),
                    MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, { back() }),
                ),
                buttonsInRow = true,
            ) {
                MftlrsBareTextField(
                    state = filterState,
                    hint = stringResource(R.string.file_properties_permission_set_principal_filter_hint),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp),
                    leadingIconRes = R.drawable.filter_icon_control_normal_24dp,
                )
                MftlrsStatefulContent(
                    stateful = stateful,
                    modifier = Modifier.weight(1f, fill = false),
                    isEmpty = { it.isEmpty() },
                    isDeferred = !isListShown,
                    horizontalPadding = 0.dp,
                ) {
                    LazyColumn(state = listState) {
                        items(entries.orEmpty()) { entry ->
                            when (entry) {
                                is PrincipalEntry.Header -> {
                                    val section = entry.section
                                    MftlrsSectionHeader(
                                        title = "${stringResource(section.titleRes(type))} (${entry.count})",
                                        isExpanded = section in expandedSections.orEmpty(),
                                        onExpandedChange = { isExpanded ->
                                            val expanded = expandedSections.orEmpty()
                                            expandedSections = if (isExpanded) expanded + section else expanded - section
                                        },
                                        horizontalPadding = 0.dp,
                                    )
                                }
                                is PrincipalEntry.Item -> {
                                    val principal = entry.principal
                                    PrincipalItemRow(
                                        principal = principal,
                                        type = type,
                                        isSelected = principal.id == selectedId,
                                        subtitle = if (entry.isMissingCurrent) {
                                            stringResource(R.string.file_properties_permission_set_principal_current)
                                        } else {
                                            null
                                        },
                                    ) {
                                        viewModel.select(principal.id)
                                    }
                                }
                            }
                        }
                    }
                }
                if (file.attributes.isDirectory) {
                    RecursiveCheckbox(isRecursive) { isRecursive = it }
                }
            }
        }
    }
}

// Разделы списка владельцев и групп, в порядке на экране
internal enum class PrincipalSection {
    INSTALLED_APPS,
    SYSTEM_APPS,
    SYSTEM_PRINCIPALS;

    @StringRes
    fun titleRes(type: PrincipalType): Int =
        when (this) {
            INSTALLED_APPS -> R.string.file_properties_permission_set_principal_installed_apps
            SYSTEM_APPS -> R.string.file_properties_permission_set_principal_system_apps
            SYSTEM_PRINCIPALS -> when (type) {
                PrincipalType.OWNER -> R.string.file_properties_permission_set_principal_system_users
                PrincipalType.GROUP -> R.string.file_properties_permission_set_principal_system_groups
            }
        }
}

// Без приложений — пользователь (группа) Android; хотя бы одно приложение не из прошивки — установленное
private val PrincipalItem.section: PrincipalSection
    get() = when {
        applicationInfos.isEmpty() -> PrincipalSection.SYSTEM_PRINCIPALS
        applicationInfos.any { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 } -> PrincipalSection.INSTALLED_APPS
        else -> PrincipalSection.SYSTEM_APPS
    }

private sealed interface PrincipalEntry {
    data class Header(val section: PrincipalSection, val count: Int) : PrincipalEntry

    // isMissingCurrent — текущего нет в списке, строка с одним uid
    data class Item(val principal: PrincipalItem, val isMissingCurrent: Boolean = false) : PrincipalEntry
}

// Строки ленивого списка: с поиском — совпадения подряд; без — текущий, если его нет в списке, затем непустые
// разделы, у раскрытых — их строки
private fun principalEntries(
    principals: List<PrincipalItem>,
    currentId: Int,
    isFiltering: Boolean,
    expandedSections: Set<PrincipalSection>,
): List<PrincipalEntry> {
    if (isFiltering) return principals.map { PrincipalEntry.Item(it) }
    val bySection = principals.groupBy { it.section }
    return buildList {
        if (principals.none { it.id == currentId }) {
            add(PrincipalEntry.Item(PrincipalItem(currentId, null, emptyList(), emptyList()), isMissingCurrent = true))
        }
        PrincipalSection.entries.forEach { section ->
            val sectionPrincipals = bySection[section] ?: return@forEach
            add(PrincipalEntry.Header(section, sectionPrincipals.size))
            if (section in expandedSections) sectionPrincipals.forEach { add(PrincipalEntry.Item(it)) }
        }
    }
}

// subtitle — вместо названия приложения во второй строке («Текущий» у uid, которого нет в списке)
@Composable
private fun PrincipalItemRow(
    principal: PrincipalItem,
    type: PrincipalType,
    isSelected: Boolean,
    subtitle: String? = null,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .clip(MaterialTheme.shapes.small)
            .selectable(selected = isSelected, role = Role.RadioButton, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val iconPainter = painterResource(type.iconRes)
        val iconModifier = Modifier.size(dimensionResource(R.dimen.icon_size))
        val applicationInfo = principal.applicationInfos.firstOrNull()
        if (applicationInfo != null) {
            AsyncImage(
                model = applicationInfo,
                contentDescription = null,
                imageLoader = LocalContext.current.imageLoader,
                modifier = iconModifier,
                placeholder = iconPainter,
                error = iconPainter,
            )
        } else {
            Icon(iconPainter, null, iconModifier, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(
            Modifier
                .weight(1f)
                .padding(horizontal = MFTLRS_ICON_TEXT_GAP),
        ) {
            val name = principal.name
            Text(
                text = if (name != null) {
                    stringResource(R.string.file_properties_permission_principal_format, name, principal.id)
                } else {
                    principal.id.toString()
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                text = subtitle
                    ?: principal.applicationLabels.firstOrNull()
                    ?: stringResource(R.string.file_properties_permission_set_principal_system),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium,
            )
        }
        RadioButton(selected = isSelected, onClick = null)
    }
}

// Владелец или группа файла на сервере SFTP — номером: список пользователей сервер не отдаёт, а пользователи и
// приложения телефона там ни при чём. Прежний номер выделен — новый пишется сразу поверх
@Parcelize
internal data class SetPrincipalIdPage(val file: FileItem, val type: PrincipalType) : MftlrsPage {
    override fun height(isWide: Boolean): MftlrsPageHeight = mftlrsChildPageHeight(isWide)

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(type.titleRes)

    @Composable
    override fun MftlrsPageScope.Content() {
        val fileId = type.of(file).id
        val initialText = fileId.toString()
        val state = rememberMftlrsPageTextFieldState("id", initialText, TextRange(0, initialText.length))
        var isRecursive by rememberMftlrsPageState("isRecursive") { false }
        val context = LocalContext.current
        val taskId = LocalActivity.current?.taskId

        MftlrsChildPageContent {
            MftlrsPageInput(
                state = state,
                confirmText = stringResource(android.R.string.ok),
                onConfirm = onConfirm@{
                    val id = parsePrincipalId(state.text.toString())
                        ?: return@onConfirm R.string.file_properties_permission_principal_id_error
                    if (isRecursive || id != fileId) {
                        type.startJob(file.path, id, null, isRecursive, context, taskId)
                    }
                    null
                },
                finish = { back() },
                label = stringResource(type.idLabelRes),
                keyboardType = KeyboardType.Number,
            ) {
                if (file.attributes.isDirectory) {
                    RecursiveCheckbox(isRecursive) { isRecursive = it }
                }
            }
        }
    }
}

// Права rwx таблицей флажков: строки — владелец, группа, остальные, столбцы — чтение, запись, выполнение (у папки —
// поиск); под ней особые биты строками-флажками. У папки — «Рекурсивно» и «X только для папок»
@Parcelize
internal data class SetModePage(val file: FileItem) : MftlrsPage {
    override fun height(isWide: Boolean): MftlrsPageHeight = mftlrsChildPageHeight(isWide)

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_properties_permission_set_mode_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val fileMode = (file.attributes as PosixFileAttributes).mode()!!
        val viewModel = viewModel { SetModeViewModel(fileMode) }
        val mode by viewModel.mode.collectAsState()
        val isDirectory = file.attributes.isDirectory
        val normalNames = stringArrayResource(
            if (isDirectory) {
                R.array.file_properties_permission_set_mode_normal_mode_bits_directory
            } else {
                R.array.file_properties_permission_set_mode_normal_mode_bits_file
            }
        )
        val specialNames = stringArrayResource(R.array.file_properties_permission_set_mode_special_mode_bits)
        var isRecursive by rememberMftlrsPageState("isRecursive") { false }
        var isUppercaseX by rememberMftlrsPageState("isUppercaseX") { true }
        val context = LocalContext.current
        val taskId = LocalActivity.current?.taskId

        MftlrsChildPageContent {
            MftlrsChoice(
                buttons = listOf(
                    MftlrsChoiceButton(stringResource(android.R.string.ok), MftlrsChoiceRole.PRIMARY, {
                        back()
                        val newMode = viewModel.mode.value
                        if (isRecursive || newMode != fileMode) {
                            FileJobService.setMode(file.path, newMode, isRecursive, isUppercaseX, context, taskId)
                        }
                    }),
                    MftlrsChoiceButton(stringResource(android.R.string.cancel), MftlrsChoiceRole.CANCEL, { back() }),
                ),
                buttonsInRow = true,
            ) {
                ModeTable(mode, normalNames) { viewModel.toggleModeBit(it) }
                Text(
                    text = stringResource(R.string.file_properties_permission_set_mode_special),
                    modifier = Modifier.padding(top = 8.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    style = MaterialTheme.typography.bodySmall,
                )
                Column {
                    SPECIAL_MODE_BITS.forEachIndexed { index, bit ->
                        MftlrsCheckboxRow(text = specialNames[index], isChecked = bit in mode, horizontalPadding = 0.dp) {
                            viewModel.toggleModeBit(bit)
                        }
                    }
                    if (isDirectory) {
                        RecursiveCheckbox(isRecursive) { isRecursive = it }
                        MftlrsCheckboxRow(
                            text = stringResource(R.string.file_properties_permission_set_mode_uppercase_x),
                            isChecked = isUppercaseX,
                            isEnabled = isRecursive,
                            horizontalPadding = 0.dp,
                        ) { isUppercaseX = it }
                    }
                }
            }
        }
    }
}

// Шапка — названия битов мелко над столбцами; ячейка 48 dp нажимается целиком, TalkBack читает «Группа, Запись»
@Composable
private fun ModeTable(mode: Set<PosixFileModeBit>, names: Array<String>, onToggle: (PosixFileModeBit) -> Unit) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.Bottom) {
            Spacer(Modifier.weight(MODE_LABEL_WEIGHT))
            names.forEach {
                Text(
                    text = it,
                    modifier = Modifier.weight(1f),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
        MODE_ROWS.forEach { (labelRes, bits) ->
            val label = stringResource(labelRes)
            Row(
                modifier = Modifier.heightIn(min = MFTLRS_ROW_MIN_HEIGHT),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = label,
                    modifier = Modifier.weight(MODE_LABEL_WEIGHT),
                    style = MaterialTheme.typography.bodyLarge,
                )
                bits.forEachIndexed { index, bit ->
                    val isChecked = bit in mode
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(MFTLRS_ROW_MIN_HEIGHT)
                            .clip(MaterialTheme.shapes.small)
                            .toggleable(value = isChecked, role = Role.Checkbox, onValueChange = { onToggle(bit) })
                            .semantics { contentDescription = "$label, ${names[index]}" },
                        contentAlignment = Alignment.Center,
                    ) {
                        Checkbox(checked = isChecked, onCheckedChange = null)
                    }
                }
            }
        }
    }
}

// Контекст SELinux: поле в фокусе с клавиатурой; под ним «Рекурсивно» (у папки) и «Восстановить» — restorecon
@Parcelize
internal data class SetSeLinuxContextPage(val file: FileItem) : MftlrsPage {
    override fun height(isWide: Boolean): MftlrsPageHeight = mftlrsChildPageHeight(isWide)

    override val hasCancel: Boolean
        get() = true

    @Composable
    override fun title(): String = stringResource(R.string.file_properties_permission_set_selinux_context_title)

    @Composable
    override fun MftlrsPageScope.Content() {
        val fileContext = (file.attributes as PosixFileAttributes).seLinuxContext()?.toString().orEmpty()
        val state = rememberMftlrsPageTextFieldState("context", fileContext)
        var isRecursive by rememberMftlrsPageState("isRecursive") { false }
        val context = LocalContext.current
        val taskId = LocalActivity.current?.taskId

        MftlrsChildPageContent {
            MftlrsPageInput(
                state = state,
                confirmText = stringResource(android.R.string.ok),
                onConfirm = {
                    val seLinuxContext = state.text.toString()
                    if (isRecursive || seLinuxContext != fileContext) {
                        FileJobService.setSeLinuxContext(file.path, seLinuxContext, isRecursive, context, taskId)
                    }
                    null
                },
                finish = { back() },
            ) {
                if (file.attributes.isDirectory) {
                    RecursiveCheckbox(isRecursive) { isRecursive = it }
                }
                MftlrsOutlinedButton(
                    onClick = {
                        back()
                        FileJobService.restoreSeLinuxContext(file.path, isRecursive, context, taskId)
                    },
                ) {
                    Text(stringResource(R.string.file_properties_permission_set_selinux_context_restore))
                }
            }
        }
    }
}

@Composable
private fun RecursiveCheckbox(isChecked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    MftlrsCheckboxRow(
        text = stringResource(R.string.file_properties_permission_recursive),
        isChecked = isChecked,
        horizontalPadding = 0.dp,
        onCheckedChange = onCheckedChange,
    )
}

// Подписи строк таблицы — чуть шире столбца флажков: «Владелец» на длинных языках
private const val MODE_LABEL_WEIGHT = 1.4f

private val MODE_ROWS = listOf(
    R.string.file_properties_permission_owner to listOf(
        PosixFileModeBit.OWNER_READ,
        PosixFileModeBit.OWNER_WRITE,
        PosixFileModeBit.OWNER_EXECUTE,
    ),
    R.string.file_properties_permission_group to listOf(
        PosixFileModeBit.GROUP_READ,
        PosixFileModeBit.GROUP_WRITE,
        PosixFileModeBit.GROUP_EXECUTE,
    ),
    R.string.file_properties_permission_set_mode_others to listOf(
        PosixFileModeBit.OTHERS_READ,
        PosixFileModeBit.OTHERS_WRITE,
        PosixFileModeBit.OTHERS_EXECUTE,
    ),
)

private val SPECIAL_MODE_BITS = listOf(
    PosixFileModeBit.SET_USER_ID,
    PosixFileModeBit.SET_GROUP_ID,
    PosixFileModeBit.STICKY,
)
