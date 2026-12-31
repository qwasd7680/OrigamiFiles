package com.origami.files.data.install

import android.content.Context
import android.content.IntentSender
import android.os.ParcelFileDescriptor
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.io.File
import java.io.OutputStream
import java.security.DigestInputStream
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

internal object ApkInstaller {
    suspend fun submit(
        context: Context,
        method: InstallMethod,
        packageName: String,
        files: List<File>,
        expectedSha256: String,
        obbs: ObbRequest? = null,
    ) {
        InstallerAuthorization.authorize(context, method)
        withContext(Dispatchers.IO) {
            val callback = InstallResultReceiver.callback(context, obbs?.copy(method = method.name))
            val sizes = files.map { it.length() }.toLongArray()
            try {
                if (method == InstallMethod.SYSTEM) {
                    val job = currentCoroutineContext()
                    val buffer = ByteArray(128 * 1024)
                    writeSession(context, packageName, sizes, callback.intentSender) { index, output ->
                        job.ensureActive()
                        files[index].inputStream().use { input ->
                            input.copyPart(output, sizes[index], buffer) { job.ensureActive() }
                        }
                        job.ensureActive()
                    }
                } else {
                    InstallerAuthorization.withService(context, method) { service ->
                        streamPackage(service, packageName, files, sizes, expectedSha256, callback.intentSender)
                    }
                }
            } catch (e: Exception) {
                callback.cancel()
                throw e
            }
        }
    }

    private suspend fun streamPackage(
        service: IInstallService,
        packageName: String,
        files: List<File>,
        sizes: LongArray,
        expectedSha256: String,
        callback: IntentSender,
    ) = streamToService(
        consume = { service.install(packageName, sizes, it, callback) },
        produce = { output ->
            val job = currentCoroutineContext()
            val digest = expectedSha256.takeIf { it.isNotEmpty() }?.let { MessageDigest.getInstance("SHA-256") }
            val buffer = ByteArray(128 * 1024)
            files.forEachIndexed { index, file ->
                job.ensureActive()
                file.inputStream().use { raw ->
                    val input = if (digest == null) raw else DigestInputStream(raw, digest)
                    input.copyPart(output, sizes[index], buffer) { job.ensureActive() }
                    check(raw.read() == -1) { AppStrings.get(R.string.err_source_changed, file.name) }
                }
            }
            if (digest != null) {
                val actual = digest.digest().joinToString("") { "%02X".format(it) }
                check(actual == expectedSha256) { AppStrings.get(R.string.err_source_changed, files.first().name) }
            }
        },
    )

    /** Keep private files in the app process. A missing final marker aborts the transaction. */
    suspend fun streamToService(
        consume: (ParcelFileDescriptor) -> Unit,
        produce: suspend (OutputStream) -> Unit,
    ) = coroutineScope {
        val (read, write) = ParcelFileDescriptor.createPipe()
        val producer = async(Dispatchers.IO) {
            ParcelFileDescriptor.AutoCloseOutputStream(write).use { output ->
                produce(output)
                ensureActive()
                output.write(END_OF_PACKAGE)
            }
        }
        // A cancellation before the producer starts must also wake a blocked service reader.
        producer.invokeOnCompletion { runCatching { write.close() } }
        read.use(consume)
        producer.await()
    }
}
