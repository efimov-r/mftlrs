/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import me.zhanghai.android.files.util.findCauseByClass
import java.io.IOException
import java.io.InterruptedIOException

// Ошибка — от прерывания потока, а не сбой: sshj и smbj отдают прерывание обычным IOException, а флаг могут снять
internal val IOException.isInterruption: Boolean
    get() = this is InterruptedIOException || findCauseByClass<InterruptedException>() != null
