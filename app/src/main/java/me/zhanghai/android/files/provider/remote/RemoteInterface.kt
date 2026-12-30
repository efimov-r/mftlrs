/*
 * Copyright (c) 2019 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.provider.remote

import android.os.IBinder.DeathRecipient
import android.os.IInterface
import android.os.RemoteException
import me.zhanghai.android.files.provider.root.ClosedFolders
import java.lang.ref.WeakReference

class RemoteInterface<T : IInterface>(
    // @Throws(RemoteFileSystemException::class)
    private val creator: () -> T
) {
    private var value: T? = null

    private val lock = Any()

    // У каждого значения свой: известие о смерти прежнего процесса может прийти уже после запуска нового
    private var deathRecipient: WeakDeathRecipient<T>? = null

    fun has(): Boolean = synchronized(lock) { value != null }

    @Throws(RemoteFileSystemException::class)
    fun get(): T {
        synchronized(lock) {
            value?.takeIf { it.asBinder().isBinderAlive }?.let { return it }
            unlink()
            val value = creator()
            val deathRecipient = WeakDeathRecipient(this)
            try {
                value.asBinder().linkToDeath(deathRecipient, 0)
            } catch (e: RemoteException) {
                // RemoteException is thrown if remote has already died.
                throw ClosedFolders.serviceDiedException(e)
            }
            this.value = value
            this.deathRecipient = deathRecipient
            return value
        }
    }

    private fun binderDied(deathRecipient: DeathRecipient) {
        synchronized(lock) {
            if (deathRecipient === this.deathRecipient) unlink()
        }
    }

    private fun unlink() {
        deathRecipient?.let { value?.asBinder()?.unlinkToDeath(it, 0) }
        value = null
        deathRecipient = null
    }

    protected fun finalize() {
        // We have to do this or JavaBinder will complain about BinderProxy being destroyed
        // without unlinkToDeath() being called first.
        unlink()
    }

    // Avoid a strong reference to the BinderProxy so that it can be garbage collected.
    private class WeakDeathRecipient<T : IInterface>(
        remoteInterface: RemoteInterface<T>
    ) : DeathRecipient {
        private val weakRemoteInterface = WeakReference(remoteInterface)

        override fun binderDied() {
            weakRemoteInterface.get()?.binderDied(this)
        }
    }
}
