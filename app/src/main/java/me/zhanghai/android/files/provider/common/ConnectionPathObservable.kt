/*
 * Copyright (c) 2027 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package me.zhanghai.android.files.provider.common

import kotlinx.coroutines.Job

// Слежение, которое живёт, пока живо соединение с сервером
interface ConnectionPathObservable : PathObservable {
    // Кончается, когда соединение оборвалось: об изменениях больше не узнать, начать слежение заново. Следить стало не
    // за чем или сервер отказал — не кончается
    val connectionLoss: Job
}
