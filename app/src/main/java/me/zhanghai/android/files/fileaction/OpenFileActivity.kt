/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.fileaction

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import java8.nio.file.Path
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.R
import me.zhanghai.android.files.app.AppActivity
import me.zhanghai.android.files.app.application
import me.zhanghai.android.files.file.FileError
import me.zhanghai.android.files.file.FileErrorReason
import me.zhanghai.android.files.file.MimeType
import me.zhanghai.android.files.file.asMimeTypeOrNull
import me.zhanghai.android.files.file.fileProviderUri
import me.zhanghai.android.files.file.getText
import me.zhanghai.android.files.file.name
import me.zhanghai.android.files.file.toFileError
import me.zhanghai.android.files.filejob.FileJobService
import me.zhanghai.android.files.provider.archive.isArchivePath
import me.zhanghai.android.files.provider.document.isDocumentPath
import me.zhanghai.android.files.ui.theme.MFTLRS_SCRIM_ALPHA
import me.zhanghai.android.files.ui.theme.MftlrsTheme
import me.zhanghai.android.files.util.Failure
import me.zhanghai.android.files.util.Loading
import me.zhanghai.android.files.util.Success
import me.zhanghai.android.files.util.createViewIntent
import me.zhanghai.android.files.util.extraPath
import me.zhanghai.android.files.util.layoutInNavigation
import me.zhanghai.android.files.util.layoutInStatusBar
import me.zhanghai.android.files.util.showToast
import me.zhanghai.android.files.util.startActivitySafe

private const val WAIT_FADE_MILLIS = 150
private val WAIT_SPINNER_PADDING = 12.dp

// Ярлык файла на рабочем столе. Обычный файл и файл из архива — экран закрывается сразу; файл из папки другого
// приложения сначала ищет OpenFileViewModel, дольше 0,2 с — затемнение с крутилкой поверх рабочего стола
class OpenFileActivity : AppActivity() {
    private val viewModel by viewModels<OpenFileViewModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val path = intent.extraPath
        val mimeType = intent.type?.asMimeTypeOrNull()
        if (path != null && mimeType != null && path.isDocumentPath) {
            openDocument(path, mimeType)
            return
        }
        if (path != null && mimeType != null) {
            openFile(path, mimeType)
        }
        finish()
    }

    private fun openFile(path: Path, mimeType: MimeType) {
        if (path.isArchivePath) {
            FileJobService.open(path, mimeType, false, this, windowTaskId = null) // закрывается сразу
        } else {
            startViewActivity(path, path.fileProviderUri, mimeType)
        }
    }

    private fun openDocument(path: Path, mimeType: MimeType) {
        viewModel.find(path, intent.getStringExtra(EXTRA_DOCUMENT_ID))
        lifecycleScope.launch {
            viewModel.isSpinnerShown.first { it }
            showWait()
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                when (val uri = viewModel.uri.first { it !is Loading }) {
                    is Success -> startViewActivity(path, uri.value, mimeType)
                    is Failure -> showError(path, uri.throwable)
                    is Loading -> {}
                }
                finish()
            }
        }
    }

    // Ушли, не дождавшись, — не открываем: запуск из фона Android всё равно теряет
    override fun onStop() {
        super.onStop()

        if (!isChangingConfigurations) finish()
    }

    private fun startViewActivity(path: Path, uri: Uri, mimeType: MimeType) {
        val intent = uri.createViewIntent(mimeType)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            .apply { extraPath = path }
        startActivitySafe(intent)
    }

    // Папки уже нет, приложение удалили — причины нет в словаре: для человека это тоже «не найдено»
    private fun showError(path: Path, throwable: Throwable) {
        val error = throwable.toFileError().let {
            if (it.reason == FileErrorReason.OTHER) FileError(FileErrorReason.NOT_FOUND, path.name, null) else it
        }
        showToast(error.getText(this))
    }

    private fun showWait() {
        setContent {
            MftlrsTheme {
                OpenFileWait()
            }
        }
        // Затемнение — и под системными панелями
        findViewById<View>(android.R.id.content).apply {
            layoutInStatusBar = true
            layoutInNavigation = true
        }
    }

    companion object {
        private const val ACTION_OPEN_FILE = "me.zhanghai.android.files.intent.action.OPEN_FILE"
        private const val EXTRA_DOCUMENT_ID = "${BuildConfig.APPLICATION_ID}.extra.DOCUMENT_ID"

        // documentId — у файла из папки другого приложения (Path.documentId); null — искать по имени
        fun createIntent(path: Path, mimeType: MimeType, documentId: String?): Intent =
            Intent(ACTION_OPEN_FILE)
                .setPackage(application.packageName)
                .setType(mimeType.value)
                .apply {
                    extraPath = path
                    if (documentId != null) putExtra(EXTRA_DOCUMENT_ID, documentId)
                }
    }
}

@Composable
private fun OpenFileWait() {
    val waitAlpha = remember { Animatable(0f) }
    val scrimColor = MaterialTheme.colorScheme.scrim
    val loading = stringResource(R.string.loading)

    LaunchedEffect(Unit) { waitAlpha.animateTo(1f, tween(WAIT_FADE_MILLIS)) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawBehind { drawRect(scrimColor, alpha = MFTLRS_SCRIM_ALPHA * waitAlpha.value) },
        contentAlignment = Alignment.Center,
    ) {
        // Кружок: крутилка поверх обоев, а они бывают любого цвета
        Surface(
            modifier = Modifier.graphicsLayer { alpha = waitAlpha.value },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
        ) {
            CircularProgressIndicator(
                modifier = Modifier
                    .padding(WAIT_SPINNER_PADDING)
                    .semantics { contentDescription = loading },
            )
        }
    }
}
