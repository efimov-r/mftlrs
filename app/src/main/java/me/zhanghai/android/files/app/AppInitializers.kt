/*
 * Copyright (c) 2020 Hai Zhang <dreaming.in.code.zh@gmail.com>
 * All Rights Reserved.
 * Modified for mftlrs, 2026.
 */

package me.zhanghai.android.files.app

import android.webkit.WebView
import jcifs.context.SingletonContext
import kotlinx.coroutines.DelicateCoroutinesApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.GlobalScope
import kotlinx.coroutines.launch
import me.zhanghai.android.files.BuildConfig
import me.zhanghai.android.files.coil.initializeCoil
import me.zhanghai.android.files.documents.observeDocumentRoots
import me.zhanghai.android.files.filejob.FileJobOpener
import me.zhanghai.android.files.filejob.FileJobQuestionPresenter
import me.zhanghai.android.files.filejob.UploadCopies
import me.zhanghai.android.files.filejob.fileJobNotificationTemplate
import me.zhanghai.android.files.ftpserver.ftpServerServiceNotificationTemplate
import me.zhanghai.android.files.hiddenapi.HiddenApi
import me.zhanghai.android.files.log.Journal
import me.zhanghai.android.files.provider.FileSystemProviders
import me.zhanghai.android.files.provider.root.ClosedFolders
import me.zhanghai.android.files.settings.Settings
import me.zhanghai.android.files.storage.FtpServerAuthenticator
import me.zhanghai.android.files.storage.FtpsCertificates
import me.zhanghai.android.files.storage.SftpKnownHosts
import me.zhanghai.android.files.storage.SftpServerAuthenticator
import me.zhanghai.android.files.storage.SmbServerAuthenticator
import me.zhanghai.android.files.storage.StorageVolumeListLiveData
import me.zhanghai.android.files.storage.WebDavServerAuthenticator
import me.zhanghai.android.files.ui.theme.night.NightModeHelper
import java.util.Properties
import me.zhanghai.android.files.provider.ftp.client.Client as FtpClient
import me.zhanghai.android.files.provider.sftp.client.Client as SftpClient
import me.zhanghai.android.files.provider.smb.client.Client as SmbClient
import me.zhanghai.android.files.provider.webdav.client.Client as WebDavClient

// TODO(mftlrs): initialize ACRA. It should run as early as possible, ideally in
//  Application.attachBaseContext(), but this app has no Application subclass.
val appInitializers = listOf(
    ::initializeJournal, // первым: падения остальной инициализации — тоже в журнал
    ::disableHiddenApiChecks,
    ::initializeWebViewDebugging,
    ::initializeCoil,
    ::initializeFileSystemProviders,
    ::upgradeApp,
    ::initializeLiveDataObjects,
    ::initializeClosedFolders,
    ::initializeNightMode,
    ::createNotificationChannels,
    ::initializeFileJobs,
    ::observeDocumentRoots
)

private fun initializeJournal() {
    Journal.initialize(application)
}

private fun disableHiddenApiChecks() {
    HiddenApi.disableHiddenApiChecks()
}

private fun initializeWebViewDebugging() {
    if (BuildConfig.DEBUG) {
        WebView.setWebContentsDebuggingEnabled(true)
    }
}

// A one-off background start for the app's lifetime: nothing to cancel, hence GlobalScope.
@OptIn(DelicateCoroutinesApi::class)
private fun initializeFileSystemProviders() {
    FileSystemProviders.install()
    FileSystemProviders.overflowWatchEvents = true
    // SingletonContext.init() calls NameServiceClientImpl.initCache() which connects to network.
    GlobalScope.launch(Dispatchers.IO) {
        SingletonContext.init(
            Properties().apply {
                setProperty("jcifs.netbios.cachePolicy", "0")
                setProperty("jcifs.smb.client.maxVersion", "SMB1")
            }
        )
    }
    FtpClient.authenticator = FtpServerAuthenticator
    FtpClient.certificateStore = FtpsCertificates
    SftpClient.authenticator = SftpServerAuthenticator
    SftpClient.hostKeyStore = SftpKnownHosts
    SmbClient.authenticator = SmbServerAuthenticator
    WebDavClient.authenticator = WebDavServerAuthenticator
}

private fun initializeLiveDataObjects() {
    // Force initialization of LiveData objects so that it won't happen on a background thread.
    StorageVolumeListLiveData.value
    Settings.FILE_LIST_DEFAULT_DIRECTORY.value
}

private fun initializeClosedFolders() {
    ClosedFolders.initialize()
}

private fun initializeNightMode() {
    NightModeHelper.initialize(application)
}

private fun createNotificationChannels() {
    notificationManager.createNotificationChannels(
        listOf(
            backgroundActivityStartNotificationTemplate.channelTemplate,
            fileJobNotificationTemplate.channelTemplate,
            ftpServerServiceNotificationTemplate.channelTemplate
        ).map { it.create(application) }
    )
}

private fun initializeFileJobs() {
    FileJobQuestionPresenter.initialize(application)
    FileJobOpener.initialize(application)
    UploadCopies.initialize()
}
