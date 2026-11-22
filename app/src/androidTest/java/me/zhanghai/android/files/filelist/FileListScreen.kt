/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.filelist

import android.Manifest
import android.app.Instrumentation
import android.content.Context
import android.content.res.Resources
import android.graphics.Rect
import android.os.Build
import android.os.SystemClock
import androidx.annotation.PluralsRes
import androidx.annotation.StringRes
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.Direction
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import java.io.File
import java.util.regex.Pattern
import java8.nio.file.Paths
import me.zhanghai.android.files.R
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.rules.ExternalResource

/**
 * Главный экран для тестов: запуск, поиск элементов, ожидания. Элементы с текстом ищутся по тексту,
 * иконки — по `contentDescription`; элементы без того и другого — по имени id View (в Compose — такой же
 * `testTag` при `testTagsAsResourceId`). Перед каждым тестом сбрасывает настройки и песочницу.
 * Как тесты находят элементы — docs/ai/testing.md, «Контракт для UI-тестов».
 */
class FileListScreen : ExternalResource() {
    val instrumentation: Instrumentation = InstrumentationRegistry.getInstrumentation()
    val context: Context = instrumentation.targetContext
    val device: UiDevice = UiDevice.getInstance(instrumentation)
    val sandbox = TestSandbox()

    override fun before() {
        resetSettings()
        sandbox.reset()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) { // иначе экран спросит про уведомления
            instrumentation.uiAutomation.grantRuntimePermission(
                context.packageName,
                Manifest.permission.POST_NOTIFICATIONS,
            )
        }
    }

    override fun after() {
        sandbox.delete()
    }

    // Ключи удаляются по одному: clear() не уведомляет SettingLiveData, и в процессе остались бы старые значения
    private fun resetSettings() {
        val names = listOf("${context.packageName}_preferences", "${context.packageName}_preferences_path")
        instrumentation.runOnMainSync {
            names.forEach { name ->
                val preferences = context.getSharedPreferences(name, Context.MODE_PRIVATE)
                preferences.edit()
                    .apply { preferences.all.keys.forEach { remove(it) } }
                    .apply()
            }
        }
    }

    // ---- Запуск ----

    fun launch(directory: File = sandbox.root): ActivityScenario<FileListActivity> =
        ActivityScenario.launch<FileListActivity>(FileListActivity.createViewIntent(Paths.get(directory.path)))
            .also { dismissAllFilesAccessRationale() }

    /**
     * Пересоздать экран, как при повороте. После отказа в доступе ко всем файлам экран при пересоздании
     * спрашивает снова — это поведение приложения, диалог закрываем.
     */
    fun recreate(scenario: ActivityScenario<FileListActivity>) {
        scenario.recreate()
        dismissAllFilesAccessRationale()
    }

    // Доступ ко всем файлам тестовому приложению не даём — экран при каждом запуске спрашивает, отказываемся
    private fun dismissAllFilesAccessRationale() {
        val message = By.text(string(R.string.all_files_access_rationale_message))
        if (device.wait(Until.hasObject(message), TIMEOUT) != true) return

        device.pressBack()
        device.wait(Until.gone(message), TIMEOUT)
    }

    // ---- Строки ----

    fun string(@StringRes id: Int, vararg args: Any): String = context.getString(id, *args)

    fun quantityString(@PluralsRes id: Int, quantity: Int): String =
        context.resources.getQuantityString(id, quantity, quantity)

    // Был заголовок старой панели выделения (строка file_list_select_title_format удалена). Островок показывает
    // «Выбрано: …» — тесты выделения переписать (docs/ai/todo.md)
    fun selectedTitle(count: Int): String = String.format(context.resources.configuration.locales[0], "%,d", count)

    // ---- Поиск и проверки ----

    fun waitFor(selector: BySelector, description: String): UiObject2 {
        var found: UiObject2? = null
        pollUntil { device.findObject(selector).also { found = it } != null }
        assertNotNull("Нет на экране: $description. Кликабельное на экране: ${describeClickable()}", found)
        return found!!
    }

    // Compose не шлёт accessibility-события, когда подключена только UiAutomation, и кэш узлов UiAutomator не
    // сбрасывается: экран на Compose выглядит для теста застывшим. Поэтому кэш сбрасывается перед каждой проверкой
    private fun pollUntil(timeout: Long = TIMEOUT, condition: () -> Boolean): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeout
        while (true) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) instrumentation.uiAutomation.clearCache()
            if (runCatching(condition).getOrDefault(false)) return true
            if (SystemClock.uptimeMillis() >= deadline) return false
            SystemClock.sleep(POLL_INTERVAL)
        }
    }

    // Для сообщений об ошибках: класс, описание, id и текст всего кликабельного
    private fun describeClickable(): String =
        runCatching {
            device.findObjects(By.clickable(true).pkg(context.packageName)).joinToString("; ") {
                "${it.className.substringAfterLast('.')} desc=${it.contentDescription} id=${it.resourceName} text=${it.text}"
            }
        }.getOrDefault("?")

    fun waitForText(text: String): UiObject2 = waitFor(By.text(text), text)

    fun assertShown(text: String) {
        assertShown(By.text(text), text)
    }

    fun assertShown(selector: BySelector, description: String) {
        assertTrue(
            "Нет на экране: $description. Кликабельное на экране: ${describeClickable()}",
            pollUntil { device.hasObject(selector) },
        )
    }

    fun assertGone(text: String) {
        assertGone(By.text(text), text)
    }

    fun assertGone(selector: BySelector, description: String) {
        assertTrue("Не пропало с экрана: $description", pollUntil { !device.hasObject(selector) })
    }

    /** На экране ровно [count] объектов с текстом [text] (например, заголовок панели и такой же пункт меню). */
    fun assertTextCount(text: String, count: Int) {
        assertTrue(
            "«$text» на экране не $count раз",
            pollUntil { device.findObjects(By.text(text)).size == count },
        )
    }

    /** Без ожидания: вызывать, когда экран уже показан (например, после [assertShown] соседнего элемента). */
    fun assertAbsent(text: String) {
        assertAbsent(By.text(text), text)
    }

    fun assertAbsent(selector: BySelector, description: String) {
        assertFalse("Лишнее на экране: $description", device.hasObject(selector))
    }

    // ---- Действия ----

    fun clickText(text: String) {
        waitForText(text).click()
    }

    fun clickDescription(description: String) {
        waitFor(By.desc(description), description).click()
    }

    fun pressBack() {
        device.pressBack()
    }

    /** «Назад» с другого экрана (настройки, «О программе») на главный: при возврате он снова спрашивает доступ. */
    fun pressBackToFileList() {
        device.pressBack()
        dismissAllFilesAccessRationale()
    }

    /**
     * «Назад», которое должно убрать поле ввода: поиск, шаг имени в панели «+». Поле в фокусе с клавиатурой, и первое
     * нажатие может только спрятать её, как у SearchView; тогда нужно второе.
     */
    fun pressBackToCloseSearch() {
        device.pressBack()
        if (pollUntil(KEYBOARD_TIMEOUT) { !device.hasObject(editText()) }) return

        device.pressBack()
    }

    /**
     * Меню ⋮ на панели. Описание кнопки — системная строка Android, а если её нет — строка AppCompat
     * (на устройстве 2026-11-18 оказалась системная). [near] — текст на той же панели: нужен, когда
     * панелей с ⋮ две (панель выделения поверх основной).
     */
    fun openOverflowMenu(near: String? = null) {
        val descriptions = listOfNotNull(
            Resources.getSystem()
                .getIdentifier("action_menu_overflow_description", "string", "android")
                .takeIf { it != 0 }
                ?.let { Resources.getSystem().getString(it) },
            context.getString(androidx.appcompat.R.string.abc_action_menu_overflow_description),
        )
        val overflow = By.desc(Pattern.compile(descriptions.joinToString("|") { Pattern.quote(it) }))
        if (near == null) {
            waitFor(overflow, "⋮ $descriptions").click()
            return
        }

        waitForText(near)
        val bar = smallestContaining(near, overflow)
        assertNotNull("Нет ⋮ рядом с «$near»", bar)
        bar!!.findObject(overflow).click()
    }

    /** Панель «Вид и сортировка»: нажатия в ней её не закрывают — закрыть [closeViewSortPanel]. */
    fun openViewSortMenu() {
        clickDescription(string(R.string.file_list_action_view_sort))
        waitFor(VIEW_SORT_PANEL, "панель «Вид и сортировка»")
    }

    fun closeViewSortPanel() {
        device.pressBack()
        assertGone(VIEW_SORT_PANEL, "панель «Вид и сортировка»")
    }

    /** Элемент списка или сетки целиком (`testTag("fileItem")`), где есть имя. */
    fun fileRow(name: String): UiObject2 {
        var row: UiObject2? = null
        pollUntil { findFileRow(name).also { row = it } != null }
        assertNotNull("Нет элемента списка $name. Кликабельное на экране: ${describeClickable()}", row)
        return row!!
    }

    private fun findFileRow(name: String): UiObject2? =
        device.findObjects(FILE_ITEM)
            .filter { it.text == name || it.hasObject(By.text(name)) }
            .minByOrNull { it.visibleBounds.width() * it.visibleBounds.height() }

    /** Тап по элементу списка, а не по другому тексту с тем же именем (например, по полю поиска). */
    fun clickFile(name: String) {
        fileRow(name).click()
    }

    /** Контекстное меню элемента — долгое нажатие. */
    fun openFileMenu(name: String) {
        fileRow(name).longClick()
    }

    /** Кнопка ✓ на верхней панели — режим выбора без выделенных. */
    fun startSelectionMode() {
        clickDescription(string(R.string.select))
        assertShown(selectedTitle(0))
    }

    /** Режим выбора и тап по каждому из [names]. */
    fun selectFiles(vararg names: String) {
        startSelectionMode()
        names.forEach { clickFile(it) }
        assertShown(selectedTitle(names.size))
    }

    /** В режиме выбора у элемента флажок, отмеченный или нет ([checked]). */
    fun assertChecked(name: String, checked: Boolean) {
        val isExpected = pollUntil {
            val row = findFileRow(name)
            row != null && row.isCheckable && row.isChecked == checked
        }
        assertTrue("$name: флажок не ${if (checked) "отмечен" else "снят"}", isExpected)
    }

    /** Вне режима выбора флажков нет: элемент не отмечаемый. */
    fun assertNotCheckable(name: String) {
        val isExpected = pollUntil { findFileRow(name)?.isCheckable == false }
        assertTrue("$name: есть флажок вне режима выбора", isExpected)
    }

    /** Меню «+» на верхней панели: «Файл», «Папка». */
    fun openCreateMenu() {
        clickDescription(string(R.string.file_list_action_create))
    }

    /** Поле ввода: поиск, имя в диалоге. */
    fun waitForEditText(): UiObject2 = waitFor(editText(), "поле ввода")

    // Самый маленький объект, в котором есть и текст [text] (сам или в потомках), и потомок [inner]
    private fun smallestContaining(text: String, inner: BySelector): UiObject2? =
        device.findObjects(By.hasDescendant(inner))
            .filter { it.text == text || it.hasObject(By.text(text)) }
            .minByOrNull { it.visibleBounds.width() * it.visibleBounds.height() }

    // ---- Навигация ----

    /**
     * Открыть навигацию (сейчас — боковую панель по ☰) и дождаться, пока она встанет на место. Как открывается
     * навигация и где её пункты, знают только эта функция и [navigationItem]: при новой навигации меняются они.
     */
    fun openNavigation() {
        clickDescription(string(R.string.open_navigation_drawer))
        waitForNavigationSettled()
    }

    /** Открыть навигацию свайпом вправо из середины экрана (на списке файлов). */
    fun swipeOpenNavigation() {
        val y = device.displayHeight / 2
        device.swipe(device.displayWidth * 3 / 10, y, device.displayWidth * 9 / 10, y, SWIPE_STEPS)
        waitForNavigationSettled()
    }

    // Панель выезжает с анимацией: ждём, пока её границы перестанут меняться
    private fun waitForNavigationSettled() {
        var last: Rect? = null
        val settled = pollUntil {
            val bounds = device.findObject(NAVIGATION)?.visibleBounds
            (bounds != null && bounds == last).also { last = bounds }
        }
        assertTrue("Навигация не открылась. Кликабельное на экране: ${describeClickable()}", settled)
    }

    fun assertNavigationClosed() {
        assertGone(NAVIGATION, "навигация")
    }

    /**
     * Пункт навигации — самый маленький кликабельный объект с текстом [title] внутри навигации; если его не видно,
     * список навигации прокручивается.
     */
    fun navigationItem(title: String): UiObject2 {
        var item: UiObject2? = null
        var direction = Direction.DOWN
        pollUntil {
            item = findNavigationItem(title)
            if (item == null) {
                val list = device.findObject(NAVIGATION)?.findObject(By.scrollable(true))
                if (list != null && !list.scroll(direction, SCROLL_PERCENT)) direction = Direction.UP
            }
            item != null
        }
        assertNotNull("Нет пункта навигации «$title». Кликабельное на экране: ${describeClickable()}", item)
        return item!!
    }

    /** Подсвечен ли пункт: на Views — `checked`, в Compose (`NavigationDrawerItem`) — `selected`. */
    fun isNavigationItemChecked(title: String): Boolean = navigationItem(title).let { it.isChecked || it.isSelected }

    private fun findNavigationItem(title: String): UiObject2? =
        device.findObject(NAVIGATION)
            ?.findObjects(By.clickable(true))
            ?.filter { it.text == title || it.hasObject(By.text(title)) }
            ?.minByOrNull { it.visibleBounds.width() * it.visibleBounds.height() }

    // ---- Раскладка ----

    /** Элементы идут сверху вниз в этом порядке; ждёт, пока список перестроится. */
    fun assertVerticalOrder(vararg names: String) {
        waitUntil("Порядок сверху вниз не ${names.toList()}") {
            val tops = names.map { waitForText(it).visibleBounds.top }
            tops.zipWithNext().all { (a, b) -> a < b }
        }
    }

    /** Элементы стоят в одном ряду слева направо — сетка. */
    fun assertSameRow(left: String, right: String) {
        waitUntil("$left и $right не в одном ряду") {
            val a = waitForText(left).visibleBounds
            val b = waitForText(right).visibleBounds
            a.top == b.top && a.right <= b.left
        }
    }

    fun waitUntil(message: String, condition: () -> Boolean) {
        val deadline = SystemClock.uptimeMillis() + TIMEOUT
        while (SystemClock.uptimeMillis() < deadline) {
            if (runCatching(condition).getOrDefault(false)) return // список мог перестроиться во время проверки
            SystemClock.sleep(POLL_INTERVAL)
        }
        assertTrue(message, runCatching(condition).getOrDefault(false))
    }

    companion object {
        const val TIMEOUT = 5_000L
        private const val POLL_INTERVAL = 200L
        private const val KEYBOARD_TIMEOUT = 1_000L // за это время поиск закрывается, если клавиатуры не было
        private const val SWIPE_STEPS = 20 // ~100 мс: быстрый свайп, а не перетаскивание
        private const val SCROLL_PERCENT = 0.5f

        /** Поле ввода; у поля поиска в SearchView класс — AutoCompleteTextView. Новый объект: BySelector изменяемый. */
        fun editText(): BySelector = By.clazz(Pattern.compile("android\\.widget\\.(EditText|AutoCompleteTextView)"))
        private val FILE_ITEM: BySelector = By.res(Pattern.compile("(.+:id/)?fileItem"))

        // Контейнер навигации: testTag("navigation") панели в Compose (на Views был id navigationFragment)
        private val NAVIGATION: BySelector = By.res(Pattern.compile("(.+:id/)?navigation(Fragment)?"))
        private val VIEW_SORT_PANEL: BySelector = By.res(Pattern.compile("(.+:id/)?viewSortPanel"))
    }
}
