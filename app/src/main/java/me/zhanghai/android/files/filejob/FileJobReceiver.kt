/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.filejob

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import me.zhanghai.android.files.app.application

class FileJobReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getIntExtra(EXTRA_JOB_ID, 0)
        when (val action = intent.action) {
            ACTION_CANCEL -> FileJobService.cancelJob(id)
            ACTION_RESUME -> FileJobService.resumeJob(id)
            ACTION_SEND_COPY -> UploadCopies.sendAgain(id)
            ACTION_DELETE_COPY -> UploadCopies.delete(id)
            else -> throw IllegalArgumentException(action)
        }
    }

    companion object {
        private const val ACTION_CANCEL = "cancel"
        private const val ACTION_RESUME = "resume"
        private const val ACTION_SEND_COPY = "sendCopy"
        private const val ACTION_DELETE_COPY = "deleteCopy"

        private const val EXTRA_JOB_ID = "jobId" // у SEND_COPY и DELETE_COPY — id копии

        fun createCancelIntent(jobId: Int): Intent = createIntent(ACTION_CANCEL, jobId)

        fun createResumeIntent(jobId: Int): Intent = createIntent(ACTION_RESUME, jobId)

        fun createSendCopyIntent(copyId: Int): Intent = createIntent(ACTION_SEND_COPY, copyId)

        fun createDeleteCopyIntent(copyId: Int): Intent = createIntent(ACTION_DELETE_COPY, copyId)

        private fun createIntent(action: String, jobId: Int): Intent =
            Intent(application, FileJobReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_JOB_ID, jobId)
    }
}
