package com.origami.files.data.install

import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageInstaller
import android.os.Binder
import android.os.ParcelFileDescriptor
import android.os.Process
import android.util.Log
import androidx.annotation.Keep
import com.origami.files.BuildConfig
import java.io.EOFException
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import kotlin.system.exitProcess

/**
 * Loaded by the authorized provider in its own process. No Android service or exported endpoint.
 * The app sends bytes and validated leaf names, never destination paths or shell commands.
 */
@Keep
class AuthorizedInstallService(private val context: Context) : IInstallService.Stub() {
    override fun install(packageName: String, sizes: LongArray, stream: ParcelFileDescriptor, result: IntentSender) {
        ParcelFileDescriptor.AutoCloseInputStream(stream).use { input ->
            val caller = Binder.getCallingUid()
            val token = Binder.clearCallingIdentity()
            try {
                check(context.packageManager.getPackageUid(BuildConfig.APPLICATION_ID, 0) == caller)
                val installerContext = when (Process.myUid()) {
                    0, 2000 -> context.createPackageContext("com.android.shell", 0)
                    else -> context // Dhizuku supplies its device/profile owner context.
                }
                val buffer = ByteArray(128 * 1024)
                writeSession(installerContext, packageName, sizes, result) { index, output ->
                    input.copyPart(output, sizes[index], buffer)
                    if (index == sizes.lastIndex) {
                        // The sender only writes this marker after verifying the previewed content.
                        check(input.read() == END_OF_PACKAGE && input.read() == -1)
                    }
                }
            } catch (e: Exception) {
                Log.e("OrigamiInstall", "Cannot submit package session", e)
                throw IllegalStateException(e.message ?: e.javaClass.simpleName)
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
    }

    override fun writeObbs(
        packageName: String,
        names: Array<out String>,
        sizes: LongArray,
        checksums: LongArray,
        stream: ParcelFileDescriptor,
    ) {
        ParcelFileDescriptor.AutoCloseInputStream(stream).use { input ->
            val caller = Binder.getCallingUid()
            val token = Binder.clearCallingIdentity()
            try {
                check(Process.myUid() == 0 || Process.myUid() == 2000)
                check(context.packageManager.getPackageUid(BuildConfig.APPLICATION_ID, 0) == caller)
                require(names.size == sizes.size && sizes.size == checksums.size)
                val parts = names.mapIndexed { i, name -> ObbPart(name, name, sizes[i], checksums[i]) }
                // A shell/root process has a different user environment. Derive the Android user
                // from the calling UID, never from the archive or an arbitrary client path.
                val storage = File("/storage/emulated/${caller / 100_000}")
                val buffer = ByteArray(128 * 1024)
                ObbWriter.write(storage, packageName, parts) { index, output ->
                    input.copyPart(output, sizes[index], buffer)
                    if (index == sizes.lastIndex) check(input.read() == END_OF_PACKAGE && input.read() == -1)
                }
            } catch (e: Exception) {
                Log.e("OrigamiInstall", "OBB write failed", e)
                throw IllegalStateException(e.message ?: e.javaClass.simpleName)
            } finally {
                Binder.restoreCallingIdentity(token)
            }
        }
    }

    override fun destroy() {
        // Shizuku asks the dedicated user service process to shut down on unbind.
        if (Process.myUid() == 0 || Process.myUid() == 2000) exitProcess(0)
    }
}

internal const val END_OF_PACKAGE = 0x7e

internal inline fun InputStream.copyPart(
    output: OutputStream,
    size: Long,
    buffer: ByteArray,
    checkActive: () -> Unit = {},
) {
    var remaining = size
    while (remaining > 0L) {
        checkActive()
        val n = read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
        if (n <= 0) throw EOFException("Incomplete APK")
        output.write(buffer, 0, n)
        remaining -= n
    }
}

internal fun writeSession(
    context: Context,
    packageName: String,
    sizes: LongArray,
    result: IntentSender,
    write: (Int, OutputStream) -> Unit,
) {
    require(packageName.isNotBlank() && sizes.size in 1..SplitArchive.MAX_PARTS)
    require(sizes.all { it in 1..SplitArchive.MAX_BYTES } && sizes.sum() <= SplitArchive.MAX_BYTES)
    val installer = context.packageManager.packageInstaller
    val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
        setAppPackageName(packageName)
        setSize(sizes.sum())
        // Android adds INSTALL_REPLACE_EXISTING for regular installers but expects shell/root
        // callers to opt in, just like "pm install -r". Keep signature and downgrade checks intact.
        if (Process.myUid() == 0 || Process.myUid() == 2000) {
            runCatching {
                val flags = PackageInstaller.SessionParams::class.java.getField("installFlags")
                flags.setInt(this, flags.getInt(this) or 0x00000002)
            }.onFailure { Log.w("OrigamiInstall", "This device may require a different installer for updates", it) }
        }
    }
    val id = installer.createSession(params)
    var submitted = false
    try {
        installer.openSession(id).use { session ->
            sizes.forEachIndexed { index, size ->
                val name = if (index == 0) "base.apk" else "split_$index.apk"
                session.openWrite(name, 0, size).use { output ->
                    write(index, output)
                    session.fsync(output)
                }
            }
            session.commit(result)
            submitted = true
        }
    } finally {
        if (!submitted) runCatching { installer.abandonSession(id) }
    }
}
