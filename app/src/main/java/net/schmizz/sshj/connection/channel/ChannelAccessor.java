/*
 * Copyright (c) 2026 mftlrs contributors
 * SPDX-License-Identifier: GPL-3.0-or-later
 */

package net.schmizz.sshj.connection.channel;

import net.schmizz.sshj.transport.Transport;

import androidx.annotation.NonNull;

// The transport of a channel, e.g. to kill a dead connection without waiting for the server: AbstractChannel.trans is
// protected, with no public getter.
public class ChannelAccessor {
    private ChannelAccessor() {}

    @NonNull
    public static Transport getTransport(@NonNull Channel channel) {
        return ((AbstractChannel) channel).trans;
    }
}
