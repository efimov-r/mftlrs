/*
 * Copyright (c) 2021 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package net.schmizz.sshj.sftp;

import net.schmizz.concurrent.Promise;

import java.io.IOException;

import androidx.annotation.NonNull;

public class RemoteFileAccessor {
    private RemoteFileAccessor() {}

    @NonNull
    public static Promise<Response, SFTPException> asyncRead(@NonNull RemoteFile file, long offset,
                                                             int length) throws IOException {
        return file.asyncRead(offset, length);
    }

    /**
     * Sends the request before returning; the data is copied into the request.
     */
    @NonNull
    public static Promise<Response, SFTPException> asyncWrite(@NonNull RemoteFile file, long fileOffset,
                                                              @NonNull byte[] data, int off, int len)
            throws IOException {
        return file.asyncWrite(fileOffset, data, off, len);
    }

    @NonNull
    public static SFTPEngine getRequester(@NonNull RemoteFile file) {
        return file.requester;
    }
}
