/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filejob

import android.os.Bundle
import android.os.Parcel
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import kotlinx.parcelize.Parceler
import kotlinx.parcelize.Parcelize
import kotlinx.parcelize.WriteWith
import me.zhanghai.android.files.ui.page.MftlrsPage
import me.zhanghai.android.files.util.ParcelableArgs
import me.zhanghai.android.files.util.RemoteCallback
import me.zhanghai.android.files.util.args
import me.zhanghai.android.files.util.getArgs
import me.zhanghai.android.files.util.putArgs
import me.zhanghai.android.files.util.readParcelable

// Окно конфликта: файл или папка уже есть — FileJobConflictPage
internal class FileJobConflictDialogActivity : FileJobQuestionActivity() {
    private val args by args<Args>()

    private val onAnswer: (FileJobConflictAction, String?, Boolean) -> Unit = { action, name, isAll ->
        answerOnce { args.listener(action, name, isAll) }
    }

    override fun createPage(): MftlrsPage = FileJobConflictPage(args.question)

    @Composable
    override fun ProvideAnswer(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalFileJobConflictAnswer provides onAnswer, content = content)
    }

    // Пропустить только этот файл
    override fun answerDismissed() {
        args.listener(FileJobConflictAction.SKIP, null, false)
    }

    @Parcelize
    class Args(
        val question: FileJobConflictQuestion,
        val listener: @WriteWith<ListenerParceler>()
        (FileJobConflictAction, String?, Boolean) -> Unit
    ) : ParcelableArgs {
        object ListenerParceler : Parceler<(FileJobConflictAction, String?, Boolean) -> Unit> {
            override fun create(parcel: Parcel): (FileJobConflictAction, String?, Boolean) -> Unit =
                parcel.readParcelable<RemoteCallback>()!!.let {
                    { action, name, isAll ->
                        it.sendResult(Bundle().putArgs(ListenerArgs(action, name, isAll)))
                    }
                }

            override fun ((FileJobConflictAction, String?, Boolean) -> Unit).write(
                parcel: Parcel,
                flags: Int
            ) {
                parcel.writeParcelable(
                    RemoteCallback {
                        val args = it.getArgs<ListenerArgs>()
                        this(args.action, args.name, args.isAll)
                    }, flags
                )
            }

            @Parcelize
            private class ListenerArgs(
                val action: FileJobConflictAction,
                val name: String?,
                val isAll: Boolean
            ) : ParcelableArgs
        }
    }
}
