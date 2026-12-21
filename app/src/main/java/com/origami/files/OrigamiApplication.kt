package com.origami.files

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.origami.files.data.FtpSftpRepository
import com.origami.files.data.OrigamiImageLoader
import com.origami.files.data.PlaybackHistoryStore
import com.origami.files.data.PreferencesRepository
import com.origami.files.data.RemoteFiles
import com.origami.files.data.RootRepository
import com.origami.files.data.SmbRepository
import com.origami.files.data.WebDavRepository
import com.origami.files.i18n.AppStrings
import com.origami.files.i18n.LocaleHelper
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.io.File
import java.security.Security

class OrigamiApplication : Application(), SingletonImageLoader.Factory {

    val preferencesRepository by lazy { PreferencesRepository(this) }
    val smbRepository: SmbRepository by lazy { SmbRepository() }
    val ftpSftpRepository: FtpSftpRepository by lazy { FtpSftpRepository(this) }
    val webDavRepository: WebDavRepository by lazy { WebDavRepository() }
    val remoteFiles by lazy { RemoteFiles(smbRepository, ftpSftpRepository, webDavRepository) }
    val rootRepository: RootRepository by lazy { RootRepository() }
    val playbackHistoryStore: PlaybackHistoryStore by lazy {
        PlaybackHistoryStore(File(filesDir, "playback_history.tsv"))
    }

    override fun attachBaseContext(base: Context) {
        val wrapped = LocaleHelper.wrapContext(base)
        super.attachBaseContext(wrapped)
    }

    override fun onCreate() {
        super.onCreate()
        AppStrings.init(this)
        Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        Security.addProvider(BouncyCastleProvider())
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        AppStrings.updateContext(LocaleHelper.wrapContext(this))
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        OrigamiImageLoader.create(context, remoteFiles, rootRepository)
}
