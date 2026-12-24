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

// Окно ошибки посреди операции — FileJobErrorPage
internal class FileJobErrorDialogActivity : FileJobQuestionActivity() {
    private val args by args<Args>()

    private val onAnswer: (FileJobErrorAction, Boolean) -> Unit = { action, isAll ->
        answerOnce { args.listener(action, isAll) }
    }

    override fun createPage(): MftlrsPage = FileJobErrorPage(args.question)

    @Composable
    override fun ProvideAnswer(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalFileJobErrorAnswer provides onAnswer, content = content)
    }

    override fun answerDismissed() {
        args.listener(args.question.dismissAction, false)
    }

    @Parcelize
    class Args(
        val question: FileJobErrorQuestion,
        val listener: @WriteWith<ListenerParceler>() (FileJobErrorAction, Boolean) -> Unit
    ) : ParcelableArgs {
        object ListenerParceler : Parceler<(FileJobErrorAction, Boolean) -> Unit> {
            override fun create(parcel: Parcel): (FileJobErrorAction, Boolean) -> Unit =
                parcel.readParcelable<RemoteCallback>()!!.let {
                    { action, isAll ->
                        it.sendResult(Bundle().putArgs(ListenerArgs(action, isAll)))
                    }
                }

            override fun ((FileJobErrorAction, Boolean) -> Unit).write(parcel: Parcel, flags: Int) {
                parcel.writeParcelable(RemoteCallback {
                    val args = it.getArgs<ListenerArgs>()
                    this(args.action, args.isAll)
                }, flags)
            }

            @Parcelize
            private class ListenerArgs(
                val action: FileJobErrorAction,
                val isAll: Boolean
            ) : ParcelableArgs
        }
    }
}
