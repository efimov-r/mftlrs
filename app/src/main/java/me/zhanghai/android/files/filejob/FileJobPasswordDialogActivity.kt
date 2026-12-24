/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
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

// Окно пароля архива посреди операции — FileJobPasswordPage
internal class FileJobPasswordDialogActivity : FileJobQuestionActivity() {
    private val args by args<Args>()

    private val onAnswer: (FileJobPasswordAction) -> Unit = { action -> answerOnce { args.listener(action) } }

    override fun createPage(): MftlrsPage = FileJobPasswordPage(args.question)

    @Composable
    override fun ProvideAnswer(content: @Composable () -> Unit) {
        CompositionLocalProvider(LocalFileJobPasswordAnswer provides onAnswer, content = content)
    }

    // «Назад» — как «Пропустить»
    override fun answerDismissed() {
        args.listener(FileJobPasswordAction.SKIP)
    }

    @Parcelize
    class Args(
        val question: FileJobPasswordQuestion,
        val listener: @WriteWith<ListenerParceler>() (FileJobPasswordAction) -> Unit,
    ) : ParcelableArgs {
        object ListenerParceler : Parceler<(FileJobPasswordAction) -> Unit> {
            override fun create(parcel: Parcel): (FileJobPasswordAction) -> Unit =
                parcel.readParcelable<RemoteCallback>()!!.let {
                    { action -> it.sendResult(Bundle().putArgs(ListenerArgs(action))) }
                }

            override fun ((FileJobPasswordAction) -> Unit).write(parcel: Parcel, flags: Int) {
                parcel.writeParcelable(RemoteCallback { this(it.getArgs<ListenerArgs>().action) }, flags)
            }

            @Parcelize
            private class ListenerArgs(val action: FileJobPasswordAction) : ParcelableArgs
        }
    }
}
