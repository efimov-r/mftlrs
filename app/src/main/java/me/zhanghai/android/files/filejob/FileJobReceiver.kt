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
        val jobId = intent.getIntExtra(EXTRA_JOB_ID, 0)
        when (val action = intent.action) {
            ACTION_CANCEL -> FileJobService.cancelJob(jobId)
            ACTION_RESUME -> FileJobService.resumeJob(jobId)
            else -> throw IllegalArgumentException(action)
        }
    }

    companion object {
        private const val ACTION_CANCEL = "cancel"
        private const val ACTION_RESUME = "resume"

        private const val EXTRA_JOB_ID = "jobId"

        fun createCancelIntent(jobId: Int): Intent = createIntent(ACTION_CANCEL, jobId)

        fun createResumeIntent(jobId: Int): Intent = createIntent(ACTION_RESUME, jobId)

        private fun createIntent(action: String, jobId: Int): Intent =
            Intent(application, FileJobReceiver::class.java)
                .setAction(action)
                .putExtra(EXTRA_JOB_ID, jobId)
    }
}
