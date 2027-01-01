/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.viewer.text

import android.content.Intent
import android.os.Bundle
import android.text.method.KeyListener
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.graphics.Insets
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.isVisible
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

    private var textKeyListener: KeyListener? = null // of the text that can be edited

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        setHasOptionsMenu(true)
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
        textKeyListener = binding.textEdit.keyListener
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
        setPageContent()
        setEncodingBarContent()

        viewLifecycleOwner.lifecycleScope.launch {
            viewLifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.uiState.collect { onUiStateChanged(it) } }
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

    // The view is over the whole window: the list of encodings is a sheet at its bottom. No page has a text field, and
    // the keyboard is hidden when a page opens, so its height isn't needed.
    private fun setPageContent() {
        var windowInsets by mutableStateOf(Insets.NONE)
        binding.root.setOnApplyWindowInsetsListener { view, insets ->
            windowInsets = WindowInsetsCompat.toWindowInsetsCompat(insets, view).getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            insets
        }
        binding.pageView.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        binding.pageView.setContent {
            val uiState by viewModel.uiState.collectAsState()
            val editorActions = TextEditorActions(
                isFileMaybeBroken = uiState.isFileMaybeBroken,
                encodingName = uiState.encodingName.takeIf { !uiState.needsEncoding },
                readSample = { viewModel.readEncodingSample() },
                onEncodingChoose = { viewModel.chooseEncoding(text, Charset.forName(it)) },
                onSave = { viewModel.save(text, requireActivity().taskId, it) },
                onDiscard = { finish() }
            )
            MftlrsTheme {
                CompositionLocalProvider(LocalTextEditorActions provides editorActions) {
                    MftlrsPageContainer(viewModel.pageStack, windowInsets, imeInset = 0)
                }
            }
        }
    }

    private fun setEncodingBarContent() {
        binding.encodingBarView.setViewCompositionStrategy(
            ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed
        )
        binding.encodingBarView.setContent {
            MftlrsTheme {
                TextEncodingBar(onChooseClick = { openEncodingPage(isForSaving = false) })
            }
        }
    }

    private fun openEncodingPage(isForSaving: Boolean) {
        // The page can't do it: Compose ignores hide() while a text field that isn't its own has the focus.
        WindowCompat.getInsetsController(requireActivity().window, binding.textEdit)
            .hide(WindowInsetsCompat.Type.ime())
        viewModel.openEncodingPage(isForSaving)
    }

    override fun onCreateOptionsMenu(menu: Menu, inflater: MenuInflater) {
        super.onCreateOptionsMenu(menu, inflater)

        menuBinding = MenuBinding.inflate(menu, inflater)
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
            R.id.action_encoding -> {
                openEncodingPage(isForSaving = false)
                true
            }
            R.id.action_save_in_other_encoding -> {
                openEncodingPage(isForSaving = true)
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
        binding.toolbar.subtitle = uiState.encodingName.takeIf { it != Charsets.UTF_8.name() }
            ?.let { Encodings.label(it, requireContext()) }
        onBackPressedCallback.isEnabled = uiState.isBackHandled
        binding.encodingBarView.isVisible = uiState.needsEncoding
        binding.textEdit.isEnabled = !uiState.isClosing
        setTextEditable(!uiState.needsEncoding)
        updateProgress()
        updateMenuItems()
    }

    // The text that can't be edited can still be scrolled, selected and copied.
    private fun setTextEditable(isEditable: Boolean) {
        val keyListener = if (isEditable) textKeyListener else null
        if (binding.textEdit.keyListener !== keyListener) {
            binding.textEdit.keyListener = keyListener
        }
    }

    private fun updateMenuItems() {
        if (!this::menuBinding.isInitialized) {
            return
        }
        val uiState = viewModel.uiState.value
        menuBinding.saveItem.isEnabled = uiState.canSave
        menuBinding.reloadItem.isEnabled = uiState.canReload
        menuBinding.restoreEditsItem.isVisible = uiState.canRestoreEdits
        menuBinding.encodingItem.isEnabled = uiState.canChangeEncoding
        menuBinding.saveInOtherEncodingItem.isEnabled = uiState.canSaveInOtherEncoding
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
        val encodingItem: MenuItem,
        val saveInOtherEncodingItem: MenuItem
    ) {
        companion object {
            fun inflate(menu: Menu, inflater: MenuInflater): MenuBinding {
                inflater.inflate(R.menu.text_editor, menu)
                return MenuBinding(
                    menu, menu.findItem(R.id.action_save), menu.findItem(R.id.action_reload),
                    menu.findItem(R.id.action_restore_edits), menu.findItem(R.id.action_encoding),
                    menu.findItem(R.id.action_save_in_other_encoding)
                )
            }
        }
    }
}
