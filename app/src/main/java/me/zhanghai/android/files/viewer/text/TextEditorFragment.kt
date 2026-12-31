/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.viewer.text

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.graphics.Insets
import androidx.core.view.children
import androidx.core.widget.doAfterTextChanged
import androidx.fragment.app.Fragment
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java8.nio.file.Path
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import me.zhanghai.android.files.R
import me.zhanghai.android.files.databinding.TextEditorFragmentBinding
import me.zhanghai.android.files.file.errorText
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.settings.Encodings
import me.zhanghai.android.files.ui.page.MftlrsPageContainer
import me.zhanghai.android.files.ui.theme.MftlrsTheme
import me.zhanghai.android.files.ui.view.ThemedFastScroller
import me.zhanghai.android.files.util.DataState
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.addOnBackPressedCallback
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.fadeInUnsafe
import me.zhanghai.android.files.util.fadeOutUnsafe
import me.zhanghai.android.files.util.fadeToVisibilityUnsafe
import me.zhanghai.android.files.util.finish
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.viewModels
import java.nio.charset.Charset

class TextEditorFragment : Fragment() {
    private val args by args<Args>()
    private lateinit var argsFile: Path

    private lateinit var binding: TextEditorFragmentBinding

    private lateinit var menuBinding: MenuBinding

    private val viewModel by viewModels { { TextEditorViewModel(argsFile) } }

    private val onBackPressedCallback = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() {
            viewModel.onBack()
        }
    }

    private var isSettingText = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setHasOptionsMenu(true)
        lifecycleScope.launch { onEncodingsLoaded(Encodings.load()) }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View =
        TextEditorFragmentBinding.inflate(inflater, container, false)
            .also { binding = it }
            .root

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        val argsFile = args.intent.extraPath
        if (argsFile == null) {
            // TODO: Show a toast.
            finish()
            return
        }
        this.argsFile = argsFile

        val activity = requireActivity() as AppCompatActivity
        activity.lifecycleScope.launchWhenCreated {
            activity.setSupportActionBar(binding.toolbar)
            activity.supportActionBar!!.setDisplayHomeAsUpEnabled(true)
        }

        // TODO: Move reload-prevent here so that we can also handle save-as, etc.
        ThemedFastScroller.create(binding.scrollView)
        // Manually save and restore state in view model to avoid TransactionTooLargeException.
        binding.textEdit.isSaveEnabled = false
        val textEditSavedState = viewModel.removeEditTextSavedState()
        if (textEditSavedState != null) {
            binding.textEdit.onRestoreInstanceState(textEditSavedState)
        }
        binding.textEdit.doAfterTextChanged {
            if (isSettingText) {
                return@doAfterTextChanged
            }
            // Might happen if the animation is running and user is quick enough.
            if (viewModel.textState.value !is DataState.Success) {
                return@doAfterTextChanged
            }
            viewModel.onEdited()
        }

        addOnBackPressedCallback(onBackPressedCallback)
        setQuestionContent()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect { onUiStateChanged(it) } }
                launch { viewModel.encoding.collect { updateEncodingMenuItems() } }
                launch { viewModel.textState.collect { onTextStateChanged(it) } }
                launch { viewModel.events.collect { onEvent(it) } }
            }
        }
        // Also in background, or the editor would be there for a moment when the user returns.
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.isDone.first { it }
            finish()
        }

        // TODO: Request storage permission if not granted.
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        viewModel.setEditTextSavedState(binding.textEdit.onSaveInstanceState())
    }

    // The question is a dialog in a window of its own: the view takes no space here, and needs no insets.
    private fun setQuestionContent() {
        binding.questionView.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        binding.questionView.setContent {
            val uiState by viewModel.uiState.collectAsState()
            val saveChanges = SaveChanges(
                isFileMaybeBroken = uiState.isFileMaybeBroken,
                onSave = { viewModel.saveAndClose(text, requireActivity().taskId) },
                onDiscard = { finish() }
            )
            MftlrsTheme {
                CompositionLocalProvider(LocalSaveChanges provides saveChanges) {
                    MftlrsPageContainer(viewModel.questionStack, windowInsets = Insets.NONE, imeInset = 0)
                }
            }
        }
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)

        menuBinding = MenuBinding.inflate(menu, inflater)
        Encodings.list?.let { menuBinding.setEncodings(it) }
    }

    private fun onEncodingsLoaded(encodings: List<Pair<String, String>>) {
        if (!this::menuBinding.isInitialized) {
            return
        }
        menuBinding.setEncodings(encodings)
        updateMenuItems()
    }

    override fun onPrepareOptionsMenu(menu: Menu) {
        super.onPrepareOptionsMenu(menu)

        updateMenuItems()
    }

    override fun onOptionsItemSelected(item: MenuItem): Boolean =
        when (item.itemId) {
            R.id.action_save -> {
                viewModel.save(text, requireActivity().taskId)
                true
            }
            R.id.action_reload -> {
                viewModel.reload(text)
                true
            }
            R.id.action_restore_edits -> {
                viewModel.restoreEdits(text)?.let { setText(it) }
                true
            }
            Menu.FIRST -> {
                viewModel.setEncoding(Charset.forName(item.titleCondensed!!.toString()))
                true
            }
            else -> super.onOptionsItemSelected(item)
        }

    fun onSupportNavigateUp(): Boolean {
        if (onBackPressedCallback.isEnabled) {
            onBackPressedCallback.handleOnBackPressed()
            return true
        }
        return false
    }

    private fun onUiStateChanged(uiState: TextEditorUiState) {
        requireActivity().title = getString(
            if (uiState.isTextChanged) {
                R.string.text_editor_title_changed_format
            } else {
                R.string.text_editor_title_format
            }, viewModel.file.name
        )
        onBackPressedCallback.isEnabled = uiState.isBackHandled
        binding.textEdit.isEnabled = !uiState.isClosing
        updateProgress()
        updateMenuItems()
    }

    private fun updateMenuItems() {
        if (!this::menuBinding.isInitialized) {
            return
        }
        val uiState = viewModel.uiState.value
        menuBinding.saveItem.isEnabled = uiState.canSave
        menuBinding.reloadItem.isEnabled = uiState.canReload
        menuBinding.restoreEditsItem.isVisible = uiState.canRestoreEdits
        menuBinding.encodingItem.isEnabled =
            uiState.canChangeEncoding && menuBinding.encodingItem.subMenu!!.size() != 0
        updateEncodingMenuItems()
    }

    private fun updateEncodingMenuItems() {
        if (!this::menuBinding.isInitialized) {
            return
        }
        val charsetName = viewModel.encoding.value.name()
        // No item yet if the encodings are still being loaded.
        val charsetItem = menuBinding.encodingItem.subMenu!!.children
            .find { it.titleCondensed == charsetName }
        charsetItem?.isChecked = true
    }

    private fun onTextStateChanged(state: DataState<String>) {
        updateProgress()
        when (state) {
            is DataState.Loading -> {
                binding.errorText.fadeOutUnsafe()
                binding.textEdit.fadeOutUnsafe()
            }
            is DataState.Success -> {
                binding.errorText.fadeOutUnsafe()
                binding.textEdit.fadeInUnsafe()
                if (!viewModel.isTextChanged) {
                    setText(state.data)
                }
            }
            is DataState.Error -> {
                binding.errorText.fadeInUnsafe()
                binding.errorText.text = getErrorText(state.throwable)
                binding.textEdit.fadeOutUnsafe()
            }
        }
    }

    private fun updateProgress() {
        val isLoading = viewModel.textState.value is DataState.Loading
        binding.progress.fadeToVisibilityUnsafe(isLoading || viewModel.uiState.value.isClosing)
    }

    private fun getErrorText(throwable: Throwable): String =
        if (throwable is TextFileTooLargeException) {
            getString(R.string.text_editor_file_too_large)
        } else {
            throwable.errorText(requireContext())
        }

    private val text: String
        get() = binding.textEdit.text.toString()

    private fun setText(text: String) {
        // This is also called after saving because we'll be updating our state of the unchanged
        // text, but we don't want to call TextView.setText() again which resets things like cursor
        // position.
        if (this.text != text) {
            isSettingText = true
            binding.textEdit.setText(text)
            isSettingText = false
        }
    }

    private fun onEvent(event: TextEditorEvent) {
        when (event) {
            is TextEditorEvent.Saved -> showToast(R.string.text_editor_save_success)
            is TextEditorEvent.EditsReplaced -> {
                val restoreEdits = getString(R.string.text_editor_restore_edits)
                requireContext().showToast(
                    getString(R.string.text_editor_edits_replaced_format, restoreEdits), Toast.LENGTH_LONG
                )
            }
            is TextEditorEvent.ReloadFailed ->
                requireContext().showToast(getErrorText(event.exception), Toast.LENGTH_LONG)
        }
    }

    @Parcelize
    class Args(val intent: Intent) : ParcelableArgs

    private class MenuBinding private constructor(
        val menu: Menu,
        val saveItem: MenuItem,
        val reloadItem: MenuItem,
        val restoreEditsItem: MenuItem,
        val encodingItem: MenuItem
    ) {
        fun setEncodings(encodings: List<Pair<String, String>>) {
            val encodingSubMenu = encodingItem.subMenu!!
            if (encodingSubMenu.size() != 0) {
                return
            }
            for ((charsetName, displayName) in encodings) {
                // HACK: Use titleCondensed to store charset name.
                encodingSubMenu.add(Menu.NONE, Menu.FIRST, Menu.NONE, displayName)
                    .titleCondensed = charsetName
            }
            encodingSubMenu.setGroupCheckable(Menu.NONE, true, true)
        }

        companion object {
            fun inflate(menu: Menu, inflater: MenuInflater): MenuBinding {
                inflater.inflate(R.menu.text_editor, menu)
                return MenuBinding(
                    menu, menu.findItem(R.id.action_save), menu.findItem(R.id.action_reload),
                    menu.findItem(R.id.action_restore_edits), menu.findItem(R.id.action_encoding)
                )
            }
        }
    }
}
