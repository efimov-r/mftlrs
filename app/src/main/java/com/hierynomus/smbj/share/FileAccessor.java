/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package com.hierynomus.smbj.share;

import com.hierynomus.mssmb2.messages.SMB2ReadResponse;
import com.hierynomus.mssmb2.messages.SMB2WriteResponse;
import com.hierynomus.smbj.common.SMBRuntimeException;
import com.hierynomus.smbj.io.ByteChunkProvider;

import java.util.concurrent.Future;

import androidx.annotation.NonNull;

public class FileAccessor {
    private FileAccessor() {}

    /**
     * @see File#readAsync(long, int)
     */
    @NonNull
    public static Future<SMB2ReadResponse> readAsync(@NonNull File file, long offset, int length)
            throws SMBRuntimeException {
        return file.readAsync(offset, length);
    }

    /**
     * Sends a single request, which may take less than {@param provider} has. Unlike
     * {@link File#writeAsync(byte[], long, int, int)}, gives the response as is, so that the status
     * of a failed write isn't lost.
     *
     * @see Share#writeAsync(com.hierynomus.mssmb2.SMB2FileId, ByteChunkProvider)
     */
    @NonNull
    public static Future<SMB2WriteResponse> writeAsync(@NonNull File file,
                                                       @NonNull ByteChunkProvider provider)
            throws SMBRuntimeException {
        return file.share.writeAsync(file.fileId, provider);
    }
}
