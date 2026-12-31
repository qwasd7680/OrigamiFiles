package com.origami.files.data.install

import android.content.Intent
import android.os.IBinder
import android.os.Process
import androidx.annotation.Keep
import com.topjohnwu.superuser.ipc.RootService

/** libsu creates this bound service after the user's root manager has authorized the app. */
@Keep
class RootInstallService : RootService() {
    override fun onBind(intent: Intent): IBinder {
        check(Process.myUid() == 0)
        return AuthorizedInstallService(this)
    }
}
