/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.ui.theme

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.res.colorResource
import androidx.compose.ui.unit.dp
import me.zhanghai.android.files.R
import me.zhanghai.android.files.ui.compose.mftlrsPressHighlight

// Отступ содержимого окна (страница, диалог, панель) от левого и правого края — один на всё приложение. У края стоит
// первое, что видно всегда: текст, значок, рамка поля или карточки. Фон нажатия и выбора может доходить ближе к краю
// (строка подсвечивается во всю ширину, «таблетка» места — на 12 dp). Правило — docs/ai/compose.md
val MFTLRS_SIDE_PADDING = 24.dp

// Прозрачность недоступного элемента (текст, значок, строка целиком) — android:disabledAlpha темы Material 3
const val MFTLRS_DISABLED_ALPHA = 0.38f

// Затемнение под окном и под поднятым элементом контекстного меню — BottomSheetDefaults.ScrimColor. Своё у страницы —
// MftlrsPage.scrimAlpha («Вид и сортировка» слабее)
const val MFTLRS_SCRIM_ALPHA = 0.32f

// Наименьшая высота строки в одну строку текста: флажок, переключатель, строка списка в окне, место, пункт «О программе».
// 56 dp, как у списков Material 3 (владелец, 2026-12-06: было 48 — в настройках и на странице хранилища всё сливалось)
val MFTLRS_ROW_MIN_HEIGHT = 56.dp

// Отступ сверху и снизу у строки в две строки текста (название и пояснение, подпись и значение): 12 dp, высота — около
// 68–72 dp, как у двухстрочных списков Material 3 (было 8)
val MFTLRS_ROW_VERTICAL_PADDING = 12.dp

// Заголовок группы в настройках — ниже строки: над ним уже есть разделитель с промежутком
val MFTLRS_GROUP_HEADER_MIN_HEIGHT = 48.dp

// Зазор между кнопками в ряду и в столбце — ButtonsMainAxisSpacing у AlertDialog
val MFTLRS_BUTTON_GAP = 8.dp

// Зазор в строке от значка, флажка или переключателя до текста (и от текста до значка справа) — M3 list item
val MFTLRS_ICON_TEXT_GAP = 16.dp

// Разделитель секций в окне (места, «Вид и сортировка»): над и под линией; по бокам — MFTLRS_SIDE_PADDING. В меню
// файла свой, плотнее (MenuGroupDivider)
val MFTLRS_SECTION_DIVIDER_GAP = 8.dp

// Отступ всплывающего (контекстное меню, окно у кнопки) от краёв окна, системных панелей и клавиатуры
val MFTLRS_POPUP_MARGIN = 8.dp

// Тонкая рамка (превью плитки, карточки, список в окне) — цвет colorScheme.outlineVariant, своей константы нет

// Высоты (тени) — три уровня (владелец, 2026-12-01). Окна-страницы без тени: их отделяет затемнение
val MFTLRS_ELEVATION_BAR = 4.dp // панель у края экрана: нижняя панель «Вставить», «Ссылка на …»
val MFTLRS_ELEVATION_FLOATING = 6.dp // над списком: островок выделения, FAB, меню файла, окно у кнопки
val MFTLRS_ELEVATION_LIFTED = 8.dp // поднятый пальцем элемент под контекстным меню

// Скругления — шкала M3, задана явно: менять здесь (владелец, 2026-12-01). Места берут MaterialTheme.shapes.*;
// полностью круглое (кнопки M3, «таблетка» места, ручка прокрутки) — CircleShape, вне шкалы
private val SHAPES = Shapes(
    extraSmall = RoundedCornerShape(4.dp), // подложка флажка на плитке
    small = RoundedCornerShape(8.dp), // превью плитки сетки, наведение и фокус крошки
    // поднятый элемент, карточки «О программе», рамка списка в «Удалить», наведение и фокус кнопки-значка
    medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp), // меню (MFTLRS_MENU_SHAPE), окно у кнопки, плитки «+», островок, FAB
    extraLarge = RoundedCornerShape(28.dp), // панель снизу (верх), окно по центру, диалоги M3
)

// Тема Compose с палитрой из colors_mftlrs.xml — те же цвета, что у тем на Views (themes_mftlrs.xml).
// isSystemInDarkTheme() видит ночной режим приложения: NightModeHelper задаёт localNightMode активити.
// Волны (ripple) нет: clickable берёт подсветку из LocalIndication, у компонентов M3 волна выключена — их отклик дают
// обёртки Mftlrs* (ui/compose/MftlrsPress.kt, MftlrsButtons.kt)
@Composable
fun MftlrsTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = if (darkTheme) darkScheme() else lightScheme(), shapes = SHAPES) {
        CompositionLocalProvider(
            LocalIndication provides mftlrsPressHighlight(),
            LocalRippleConfiguration provides null,
            content = content,
        )
    }
}

@Composable
private fun lightScheme(): ColorScheme = lightColorScheme(
    primary = colorResource(R.color.mftlrs_light_primary),
    onPrimary = colorResource(R.color.mftlrs_light_on_primary),
    primaryContainer = colorResource(R.color.mftlrs_light_primary_container),
    onPrimaryContainer = colorResource(R.color.mftlrs_light_on_primary_container),
    inversePrimary = colorResource(R.color.mftlrs_light_primary_inverse),
    secondary = colorResource(R.color.mftlrs_light_secondary),
    onSecondary = colorResource(R.color.mftlrs_light_on_secondary),
    secondaryContainer = colorResource(R.color.mftlrs_light_secondary_container),
    onSecondaryContainer = colorResource(R.color.mftlrs_light_on_secondary_container),
    tertiary = colorResource(R.color.mftlrs_light_tertiary),
    onTertiary = colorResource(R.color.mftlrs_light_on_tertiary),
    tertiaryContainer = colorResource(R.color.mftlrs_light_tertiary_container),
    onTertiaryContainer = colorResource(R.color.mftlrs_light_on_tertiary_container),
    background = colorResource(R.color.mftlrs_light_background),
    onBackground = colorResource(R.color.mftlrs_light_on_background),
    surface = colorResource(R.color.mftlrs_light_surface),
    onSurface = colorResource(R.color.mftlrs_light_on_surface),
    surfaceVariant = colorResource(R.color.mftlrs_light_surface_variant),
    onSurfaceVariant = colorResource(R.color.mftlrs_light_on_surface_variant),
    surfaceTint = colorResource(R.color.mftlrs_light_primary),
    inverseSurface = colorResource(R.color.mftlrs_light_surface_inverse),
    inverseOnSurface = colorResource(R.color.mftlrs_light_on_surface_inverse),
    error = colorResource(R.color.mftlrs_light_error),
    onError = colorResource(R.color.mftlrs_light_on_error),
    errorContainer = colorResource(R.color.mftlrs_light_error_container),
    onErrorContainer = colorResource(R.color.mftlrs_light_on_error_container),
    outline = colorResource(R.color.mftlrs_light_outline),
    outlineVariant = colorResource(R.color.mftlrs_light_outline_variant),
    surfaceBright = colorResource(R.color.mftlrs_light_surface_bright),
    surfaceDim = colorResource(R.color.mftlrs_light_surface_dim),
    surfaceContainerLowest = colorResource(R.color.mftlrs_light_surface_container_lowest),
    surfaceContainerLow = colorResource(R.color.mftlrs_light_surface_container_low),
    surfaceContainer = colorResource(R.color.mftlrs_light_surface_container),
    surfaceContainerHigh = colorResource(R.color.mftlrs_light_surface_container_high),
    surfaceContainerHighest = colorResource(R.color.mftlrs_light_surface_container_highest),
)

@Composable
private fun darkScheme(): ColorScheme = darkColorScheme(
    primary = colorResource(R.color.mftlrs_dark_primary),
    onPrimary = colorResource(R.color.mftlrs_dark_on_primary),
    primaryContainer = colorResource(R.color.mftlrs_dark_primary_container),
    onPrimaryContainer = colorResource(R.color.mftlrs_dark_on_primary_container),
    inversePrimary = colorResource(R.color.mftlrs_dark_primary_inverse),
    secondary = colorResource(R.color.mftlrs_dark_secondary),
    onSecondary = colorResource(R.color.mftlrs_dark_on_secondary),
    secondaryContainer = colorResource(R.color.mftlrs_dark_secondary_container),
    onSecondaryContainer = colorResource(R.color.mftlrs_dark_on_secondary_container),
    tertiary = colorResource(R.color.mftlrs_dark_tertiary),
    onTertiary = colorResource(R.color.mftlrs_dark_on_tertiary),
    tertiaryContainer = colorResource(R.color.mftlrs_dark_tertiary_container),
    onTertiaryContainer = colorResource(R.color.mftlrs_dark_on_tertiary_container),
    background = colorResource(R.color.mftlrs_dark_background),
    onBackground = colorResource(R.color.mftlrs_dark_on_background),
    surface = colorResource(R.color.mftlrs_dark_surface),
    onSurface = colorResource(R.color.mftlrs_dark_on_surface),
    surfaceVariant = colorResource(R.color.mftlrs_dark_surface_variant),
    onSurfaceVariant = colorResource(R.color.mftlrs_dark_on_surface_variant),
    surfaceTint = colorResource(R.color.mftlrs_dark_primary),
    inverseSurface = colorResource(R.color.mftlrs_dark_surface_inverse),
    inverseOnSurface = colorResource(R.color.mftlrs_dark_on_surface_inverse),
    error = colorResource(R.color.mftlrs_dark_error),
    onError = colorResource(R.color.mftlrs_dark_on_error),
    errorContainer = colorResource(R.color.mftlrs_dark_error_container),
    onErrorContainer = colorResource(R.color.mftlrs_dark_on_error_container),
    outline = colorResource(R.color.mftlrs_dark_outline),
    outlineVariant = colorResource(R.color.mftlrs_dark_outline_variant),
    surfaceBright = colorResource(R.color.mftlrs_dark_surface_bright),
    surfaceDim = colorResource(R.color.mftlrs_dark_surface_dim),
    surfaceContainerLowest = colorResource(R.color.mftlrs_dark_surface_container_lowest),
    surfaceContainerLow = colorResource(R.color.mftlrs_dark_surface_container_low),
    surfaceContainer = colorResource(R.color.mftlrs_dark_surface_container),
    surfaceContainerHigh = colorResource(R.color.mftlrs_dark_surface_container_high),
    surfaceContainerHighest = colorResource(R.color.mftlrs_dark_surface_container_highest),
)
