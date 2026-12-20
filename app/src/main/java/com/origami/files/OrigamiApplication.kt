package com.origami.files

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.origami.files.data.FtpSftpRepository
import com.origami.files.data.OrigamiImageLoader
import com.origami.files.data.RootRepository
import com.origami.files.data.SmbRepository
import org.bouncycastle.jce.provider.BouncyCastleProvider
import java.security.Security

class OrigamiApplication : Application(), SingletonImageLoader.Factory {

    val smbRepository: SmbRepository by lazy { SmbRepository() }
    val ftpSftpRepository: FtpSftpRepository by lazy { FtpSftpRepository() }
    val rootRepository: RootRepository by lazy { RootRepository() }

    override fun onCreate() {
        super.onCreate()
        Security.removeProvider(BouncyCastleProvider.PROVIDER_NAME)
        Security.addProvider(BouncyCastleProvider())
    }

    override fun newImageLoader(context: PlatformContext): ImageLoader =
        OrigamiImageLoader.create(context, smbRepository, ftpSftpRepository, rootRepository)
}
