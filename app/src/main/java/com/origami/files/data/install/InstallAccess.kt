package com.origami.files.data.install

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.os.IBinder
import androidx.annotation.StringRes
import com.origami.files.BuildConfig
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import com.rosan.dhizuku.api.Dhizuku
import com.rosan.dhizuku.api.DhizukuRequestPermissionListener
import com.rosan.dhizuku.api.DhizukuUserServiceArgs
import com.topjohnwu.superuser.Shell
import com.topjohnwu.superuser.ipc.RootService
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import rikka.shizuku.Shizuku

enum class InstallMethod(@StringRes val label: Int, @StringRes val description: Int) {
    SYSTEM(R.string.installer_system, R.string.installer_system_desc),
    SHIZUKU(R.string.installer_shizuku, R.string.installer_shizuku_desc),
    DHIZUKU(R.string.installer_dhizuku, R.string.installer_dhizuku_desc),
    ROOT(R.string.installer_root, R.string.installer_root_desc),
}

internal enum class InstallAccess { UNAVAILABLE, REQUEST, GRANTED }

internal object InstallerAuthorization {
    private val requestId = AtomicInteger(4560)

    suspend fun status(context: Context, method: InstallMethod): InstallAccess = withContext(Dispatchers.IO) {
        try {
            when (method) {
                InstallMethod.SYSTEM -> InstallAccess.GRANTED
                // Just looking at the picker must never start su.
                InstallMethod.ROOT -> if (Shell.getCachedShell()?.isRoot == true) {
                    InstallAccess.GRANTED
                } else {
                    InstallAccess.REQUEST
                }
                InstallMethod.SHIZUKU -> when {
                    !Shizuku.pingBinder() || Shizuku.getVersion() < 13 -> InstallAccess.UNAVAILABLE
                    Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED -> InstallAccess.GRANTED
                    else -> InstallAccess.REQUEST
                }
                InstallMethod.DHIZUKU -> when {
                    !Dhizuku.init(context.applicationContext) -> InstallAccess.UNAVAILABLE
                    Dhizuku.isPermissionGranted() -> InstallAccess.GRANTED
                    else -> InstallAccess.REQUEST
                }
            }
        } catch (_: RuntimeException) {
            InstallAccess.UNAVAILABLE
        }
    }

    suspend fun authorize(context: Context, method: InstallMethod) {
        when (status(context, method)) {
            InstallAccess.GRANTED -> return
            InstallAccess.UNAVAILABLE -> error(AppStrings.get(method.description))
            InstallAccess.REQUEST -> Unit
        }
        val granted = try {
            withTimeoutOrNull(60_000L) {
                val result = CompletableDeferred<Int>()
                when (method) {
                    InstallMethod.SYSTEM -> true
                    InstallMethod.ROOT -> withContext(Dispatchers.IO) {
                        val shell = Shell.getShell()
                        if (shell.isRoot) true else {
                            // libsu may cache an ordinary shell after denial. Allow the next explicit tap to retry.
                            shell.close()
                            false
                        }
                    }
                    InstallMethod.SHIZUKU -> {
                        if (Shizuku.shouldShowRequestPermissionRationale()) return@withTimeoutOrNull false
                        val code = requestId.incrementAndGet()
                        val listener = Shizuku.OnRequestPermissionResultListener { id, grant ->
                            if (code == id) result.complete(grant)
                        }
                        Shizuku.addRequestPermissionResultListener(listener)
                        try {
                            Shizuku.requestPermission(code)
                            result.await() == PackageManager.PERMISSION_GRANTED
                        } finally {
                            Shizuku.removeRequestPermissionResultListener(listener)
                        }
                    }
                    InstallMethod.DHIZUKU -> {
                        Dhizuku.requestPermission(object : DhizukuRequestPermissionListener() {
                            override fun onRequestPermission(grantResult: Int) {
                                result.complete(grantResult)
                            }
                        })
                        result.await() == PackageManager.PERMISSION_GRANTED
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            false
        }
        check(granted == true && status(context, method) == InstallAccess.GRANTED) {
            if (method == InstallMethod.ROOT) AppStrings.get(R.string.installer_root_denied)
            else AppStrings.get(R.string.installer_denied, AppStrings.get(method.label))
        }
    }

    /** Bind only for the requested installation. A service startup failure must not switch methods. */
    suspend fun withService(context: Context, method: InstallMethod, run: suspend (IInstallService) -> Unit) {
        require(method != InstallMethod.SYSTEM)
        val component = ComponentName(context, AuthorizedInstallService::class.java)
        val shizuku = Shizuku.UserServiceArgs(component)
            .daemon(false).processNameSuffix("installer").version(BuildConfig.VERSION_CODE)
        val connected = CompletableDeferred<IBinder?>()
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                connected.complete(service)
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                connected.complete(null)
            }
        }
        try {
            when (method) {
                InstallMethod.ROOT -> withContext(Dispatchers.Main.immediate) {
                    RootService.bind(Intent(context, RootInstallService::class.java), connection)
                }
                InstallMethod.SHIZUKU -> Shizuku.bindUserService(shizuku, connection)
                InstallMethod.DHIZUKU -> Dhizuku.bindUserService(
                    DhizukuUserServiceArgs(component), connection, 15_000L,
                ) { _, _, _ -> connected.complete(null) }
            }
            val binder = withTimeoutOrNull(16_000L) { connected.await() }
            check(binder?.pingBinder() == true) {
                AppStrings.get(R.string.installer_connection_failed, AppStrings.get(method.label))
            }
            run(IInstallService.Stub.asInterface(binder))
        } finally {
            runCatching {
                when (method) {
                    InstallMethod.ROOT -> withContext(NonCancellable + Dispatchers.Main.immediate) {
                        RootService.unbind(connection)
                    }
                    InstallMethod.SHIZUKU -> Shizuku.unbindUserService(shizuku, connection, true)
                    InstallMethod.DHIZUKU -> Dhizuku.unbindUserService(connection)
                }
            }
        }
    }
}
