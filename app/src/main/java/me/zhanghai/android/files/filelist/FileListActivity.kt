/*
 * Copyright (c) 2018 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filelist

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContract
import androidx.activity.viewModels
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.text.TextRange
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java8.nio.file.Path
import kotlinx.coroutines.launch
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.app.clipboardManager
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.toUserFriendlyString
import me.zhanghai.android.files.filelist.data.PickOptions
import me.zhanghai.android.files.filelist.ui.FileListOpenWait
import me.zhanghai.android.files.filelist.ui.FileListRoot
import me.zhanghai.android.files.filelist.ui.ScrollPosition
import me.zhanghai.android.files.filelist.ui.scrollPosition
import me.zhanghai.android.files.filelist.ui.scrollTo
import me.zhanghai.android.files.navigation.NavigationItem
import me.zhanghai.android.files.settings.showBookmarkExistsToast
import me.zhanghai.android.files.terminal.Termux
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.ui.page.isMftlrsWideWindow
import me.zhanghai.android.files.ui.theme.MftlrsTheme
import me.zhanghai.android.files.util.asFileName
import me.zhanghai.android.files.util.copyText
import me.zhanghai.android.files.util.createInstallPackageIntent
import me.zhanghai.android.files.util.createIntent
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.getParcelableSafe
import me.zhanghai.android.files.util.layoutInNavigation
import me.zhanghai.android.files.util.layoutInStatusBar
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe
import me.zhanghai.android.files.util.tryStartActivity

// The whole screen is FileListRoot in Compose, the logic and the screen
// state are in FileListViewModel. This activity executes the one-time events, keeps the states of
// Compose elements and is the listener of the navigation; permissions are in FileListPermissions.
// Окно в своей задаче (другое приложение, ярлык) — SeparateFileListActivity
open class FileListActivity : AppActivity(), NavigationItem.Listener {
    protected val viewModel by viewModels<FileListViewModel>()

    // Окно в своей задаче (SeparateFileListActivity)
    protected open val isSeparateWindow: Boolean
        get() = false

    // Эту папку показывает другое окно, а это закрывается, не показавшись
    protected open fun openInExistingWindow(): Boolean = false

    // Как открыто окно: «Назад» в начальной папке и вопрос при выходе
    protected val launch: FileListLaunch by lazy {
        FileListLaunch.of(intent, isSeparateWindow, isResultExpected = callingActivity != null)
    }

    // Registers its launchers on creation.
    private val permissions = FileListPermissions(this) { viewModel }

    // Only the states of Compose elements are kept here: the scroll position of
    // FileListContent and the file name of FileListBottomBar.
    private val gridState = LazyGridState()
    private val createFileNameState = TextFieldState()
    private var isCreateFileNameFocusRequested by mutableStateOf(false)

    // System window insets for FileListScreen.
    private var windowInsets by mutableStateOf(Insets.NONE)

    // Keyboard height from the bottom of the window, including the navigation bar; follows the
    // keyboard animation on R+.
    private var imeInset by mutableIntStateOf(0)
    private var isImeAnimating = false
    private var imeInsetAfterAnimation = 0

    // Файл открывается в другом окне, а наше ещё впереди — затемнение с крутилкой; сигналы — из жизненного цикла окна
    private val openWait = FileListOpenWait()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (savedInstanceState == null && openInExistingWindow()) return

        setTitle(R.string.file_list_title)
        setContent {
            MftlrsTheme {
                FileListRoot(
                    viewModel = viewModel,
                    windowInsets = windowInsets,
                    imeInset = imeInset,
                    gridState = gridState,
                    createFileName = createFileNameState,
                    isCreateFileNameFocusRequested = isCreateFileNameFocusRequested,
                    onCreateFileNameFocused = { isCreateFileNameFocusRequested = false },
                    navigationListener = this@FileListActivity,
                    onTitleChange = { title = it },
                    onNavigationOpenChange = { setNavigationOpen(it) },
                    onOpenInNewTask = { startActivitySafe(createOpenInNewTaskIntent(it)) },
                    openWait = openWait,
                )
            }
        }
        // Not on the ComposeView: Compose may replace
        // its insets listener.
        findViewById<View>(android.R.id.content).apply {
            // Was set by DrawerLayout and PersistentDrawerLayout with fitsSystemWindows: the screen
            // is drawn under the status bar.
            layoutInStatusBar = true
            // Was set by CoordinatorScrollingFrameLayout: the list is drawn under the navigation bar.
            layoutInNavigation = true
            // adjustResize: the window is neither panned nor resized, the keyboard comes in the insets.
            // The screen gets only the system bars, the keyboard goes separately to the panels with text fields.
            setOnApplyWindowInsetsListener { view, insets ->
                val insetsCompat = WindowInsetsCompat.toWindowInsetsCompat(insets, view)
                windowInsets = insetsCompat.getInsets(WindowInsetsCompat.Type.systemBars())
                imeInsetAfterAnimation = insetsCompat.getInsets(WindowInsetsCompat.Type.ime()).bottom
                // During the animation the end state comes here at once, the frames come to the callback.
                if (!isImeAnimating) {
                    imeInset = imeInsetAfterAnimation
                }
                insets
            }
            setWindowInsetsAnimationCallback(ImeAnimationCallback())
        }

        savedInstanceState?.getString(STATE_CREATE_FILE_NAME)
            ?.let { createFileNameState.setTextAndPlaceCursorAtEnd(it) }
        savedInstanceState?.getParcelableSafe<ScrollPosition>(STATE_SCROLL_POSITION)
            ?.let { gridState.scrollTo(it) }
        setNavigationOpen(savedInstanceState?.getBoolean(STATE_NAVIGATION_OPEN) == true)

        viewModel.windowTaskId = taskId
        // The start path and the pick mode are read from the intent by the view model.
        viewModel.start(intent, callingPackage, launch)
        viewModel.pickOptionsLiveData.observe(this) { initCreateFileName(it) }
        lifecycleScope.launch {
            snapshotFlow { gridState.scrollPosition }.collect { viewModel.scrollPosition = it }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.events.collect { onEvent(it) }
            }
        }
    }

    // Окно было скрыто целиком и вернулось; поворот экрана сюда не попадает — Activity создаётся заново
    override fun onRestart() {
        super.onRestart()

        viewModel.onScreenReturn()
    }

    override fun onResume() {
        super.onResume()

        permissions.onResume()
        openWait.onResume()
    }

    override fun onPause() {
        super.onPause()

        openWait.onPause()
    }

    override fun onStop() {
        super.onStop()

        openWait.onStop()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)

        if (hasFocus) openWait.onFocusGained() else openWait.onFocusLost(SystemClock.uptimeMillis())
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        val state = viewModel.uiState.value
        outState.putParcelable(STATE_SCROLL_POSITION, gridState.scrollPosition)
        outState.putString(STATE_CREATE_FILE_NAME, createFileNameState.text.toString())
        outState.putBoolean(STATE_NAVIGATION_OPEN, state.isNavigationOpen)
    }

    override fun onKeyShortcut(keyCode: Int, event: KeyEvent): Boolean {
        if (viewModel.onKeyShortcut(keyCode)) {
            return true
        }
        return super.onKeyUp(keyCode, event)
    }

    // One-time events of FileListViewModel.
    private fun onEvent(event: FileListEvent) {
        when (event) {
            is FileListEvent.ScrollTo -> gridState.scrollTo(event.position)
            is FileListEvent.ShowToast -> showToast(event.textRes)
            is FileListEvent.ShowBookmarkExists -> showBookmarkExistsToast(event.existing)
            is FileListEvent.SetCreateFileName -> setCreateFileName(event.name)
            is FileListEvent.OpenInNewTask ->
                startActivitySafe(createOpenInNewTaskIntent(event.path))
            is FileListEvent.ViewFile ->
                openInOtherWindow(createViewFileIntent(event.file, event.withChooser, event.files))
            is FileListEvent.ViewFileAs ->
                openInOtherWindow(createViewFileAsIntent(event.path, event.uri, event.mimeType, event.withChooser))
            is FileListEvent.InstallApk -> openInOtherWindow(event.uri.createInstallPackageIntent())
            is FileListEvent.Share ->
                startActivitySafe(createShareIntent(event.paths, event.mimeTypes))
            is FileListEvent.CopyPath -> copyPath(event.path)
            is FileListEvent.OpenInTermux -> Termux.open(event.path.toFile().path, this)
            is FileListEvent.Pick -> finishWithPickResult(event.paths, event.pickOptions)
            FileListEvent.Finish -> finish()
            is FileListEvent.PermissionRationaleResult ->
                permissions.onPermissionRationaleResult(event.rationale, event.shouldRequest)
            FileListEvent.RequestAllFilesAccess -> permissions.requestAllFilesAccess()
            FileListEvent.FileJobStarted -> permissions.onFileJobStarted()
        }
    }

    // Файл открывается другим приложением, окном выбора, установщиком или своим просмотрщиком: пока наше окно впереди —
    // затемнение с крутилкой (FileListOpenWait). Файл из архива, когда распакован, — отсюда же (FileJobOpener)
    internal fun openInOtherWindow(intent: Intent) {
        openWait.start(SystemClock.uptimeMillis())
        if (tryStartActivity(intent)) return

        openWait.onLaunchFailed()
        val path = if (intent.action == Intent.ACTION_VIEW) intent.extraPath else null // установщик — не VIEW
        val uri = intent.data
        val isAsked = path != null && uri != null && viewModel.askTypeWithoutApp(path, uri)
        if (!isAsked) showToast(R.string.activity_not_found)
    }

    // The bottom sheet of places; the persistent panel in a wide window is always shown.
    private fun setNavigationOpen(open: Boolean) {
        viewModel.setNavigationOpen(open && !resources.configuration.isMftlrsWideWindow)
    }

    private fun copyPath(path: Path) {
        clipboardManager.copyText(path.toUserFriendlyString(), this)
    }

    // The file name field is a Compose state kept here.
    private fun initCreateFileName(pickOptions: PickOptions?) {
        if (pickOptions?.mode != PickOptions.Mode.CREATE_FILE ||
            viewModel.isCreateFileNameEditInitialized) {
            return
        }
        setCreateFileName(pickOptions.fileName!!)
        isCreateFileNameFocusRequested = true
        viewModel.isCreateFileNameEditInitialized = true
    }

    // The base name is selected.
    private fun setCreateFileName(fileName: String) {
        createFileNameState.edit {
            replace(0, length, fileName)
            selection = TextRange(0, fileName.asFileName().baseName.length)
        }
    }

    // NavigationItem.Listener. A tap on a place is a fresh start: the selection mode ends even if
    // the place is the current directory, unless the selection is persistent.
    override fun navigateTo(path: Path) {
        viewModel.endSelectionForNewList()
        viewModel.navigateTo(path, isEntry = true)
    }

    override val currentPath: Path
        get() = viewModel.currentPath

    override fun navigateToRoot(path: Path) {
        viewModel.endSelectionForNewList()
        viewModel.navigateToRoot(path)
    }

    override fun launchIntent(intent: Intent) {
        startActivitySafe(intent)
    }

    override fun openPage(page: MftlrsPage) {
        viewModel.navigationStack.open(page)
    }

    override fun closeNavigationDrawer() {
        setNavigationOpen(false)
    }

    // Keyboard height frame by frame: the panels with text fields grow together with the keyboard.
    private inner class ImeAnimationCallback :
        WindowInsetsAnimation.Callback(DISPATCH_MODE_CONTINUE_ON_SUBTREE) {
        override fun onPrepare(animation: WindowInsetsAnimation) {
            if (animation.typeMask and WindowInsets.Type.ime() != 0) {
                isImeAnimating = true
            }
        }

        override fun onProgress(
            insets: WindowInsets,
            runningAnimations: List<WindowInsetsAnimation>
        ): WindowInsets {
            if (isImeAnimating) {
                imeInset = insets.getInsets(WindowInsets.Type.ime()).bottom
            }
            return insets
        }

        override fun onEnd(animation: WindowInsetsAnimation) {
            if (animation.typeMask and WindowInsets.Type.ime() == 0) {
                return
            }
            isImeAnimating = false
            imeInset = imeInsetAfterAnimation
        }
    }

    companion object {
        // States of Compose elements across recreation.
        private const val STATE_SCROLL_POSITION = "scrollPosition"
        private const val STATE_CREATE_FILE_NAME = "createFileName"
        private const val STATE_NAVIGATION_OPEN = "navigationOpen"

        // The target of a new link: a file or a directory on the storage of extraPath, starting there.
        internal const val ACTION_PICK_LINK_TARGET = "me.zhanghai.android.files.intent.action.PICK_LINK_TARGET"

        // «Загрузки» из ярлыков значка (res/xml/shortcuts.xml)
        internal const val ACTION_VIEW_DOWNLOADS = "me.zhanghai.android.files.intent.action.VIEW_DOWNLOADS"

        // Окно открыто ярлыком папки на рабочем столе (FileListLaunch.SHORTCUT)
        internal const val EXTRA_SHORTCUT = "me.zhanghai.android.files.extra.SHORTCUT"

        fun createViewIntent(path: Path): Intent =
            FileListActivity::class.createIntent()
                .setAction(Intent.ACTION_VIEW)
                .apply { extraPath = path }
    }

    class OpenFileContract : ActivityResultContract<List<MimeType>, Path?>() {
        override fun createIntent(context: Context, input: List<MimeType>): Intent =
            FileListActivity::class.createIntent()
                .setAction(Intent.ACTION_OPEN_DOCUMENT)
                .setType(MimeType.ANY.value)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .putExtra(Intent.EXTRA_MIME_TYPES, input.map { it.value }.toTypedArray())

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }

    class CreateFileContract : ActivityResultContract<Triple<MimeType, String?, Path?>, Path?>() {
        override fun createIntent(
            context: Context,
            input: Triple<MimeType, String?, Path?>
        ): Intent =
            FileListActivity::class.createIntent()
                .setAction(Intent.ACTION_CREATE_DOCUMENT)
                .setType(input.first.value)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .apply {
                    input.second?.let { putExtra(Intent.EXTRA_TITLE, it) }
                    input.third?.let { extraPath = it }
                }

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }

    // Input — the directory of the new link.
    class PickLinkTargetContract : ActivityResultContract<Path, Path?>() {
        override fun createIntent(context: Context, input: Path): Intent =
            FileListActivity::class.createIntent()
                .setAction(ACTION_PICK_LINK_TARGET)
                .apply { extraPath = input }

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }

    class OpenDirectoryContract : ActivityResultContract<Path?, Path?>() {
        override fun createIntent(context: Context, input: Path?): Intent =
            FileListActivity::class.createIntent()
                .setAction(Intent.ACTION_OPEN_DOCUMENT_TREE)
                .apply { input?.let { extraPath = it } }

        override fun parseResult(resultCode: Int, intent: Intent?): Path? =
            if (resultCode == RESULT_OK) intent?.extraPath else null
    }
}
