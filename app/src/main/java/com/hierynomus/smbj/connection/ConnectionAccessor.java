/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package com.hierynomus.smbj.connection;

import androidx.annotation.NonNull;

import com.hierynomus.protocol.transport.TransportLayer;
import com.hierynomus.smb.SMBPacket;

public class ConnectionAccessor {
    private ConnectionAccessor() {}

    @NonNull
    public static TransportLayer<SMBPacket<?, ?>> getTransport(@NonNull Connection connection) {
        return connection.transport;
    }

    // Сервер никак не отозвался на запрос: ни ответа, ни STATUS_PENDING («принял, думаю» — тогда есть asyncId)
    public static boolean isUnanswered(@NonNull Connection connection, long messageId) {
        final Request request = connection.outstandingRequests.getRequestByMessageId(messageId);
        return request != null && request.getAsyncId() == 0;
    }
}
