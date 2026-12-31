package com.origami.files.data.install

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.widget.Toast
import androidx.core.content.IntentCompat
import com.origami.files.R
import com.origami.files.i18n.AppStrings
import java.util.UUID

/** Explicit, non-exported callback. A commit can first request confirmation, then send a final result. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            val confirmation = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
            if (confirmation != null && runCatching {
                    context.startActivity(confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.isSuccess
            ) return
        }
        val obbs = intent.getByteArrayExtra(ObbWorker.KEY)
        if (status == PackageInstaller.STATUS_SUCCESS && obbs != null) {
            val pending = goAsync()
            try {
                val request = ObbRequest.decode(obbs)
                val operation = ObbWorker.enqueue(context, request)
                operation.result.addListener({
                    try {
                        operation.result.get()
                    } catch (_: Exception) {
                        Toast.makeText(context, AppStrings.get(R.string.installer_obb_failed), Toast.LENGTH_LONG).show()
                    } finally {
                        pending.finish()
                    }
                }, context.mainExecutor)
            } catch (_: Exception) {
                pending.finish()
                Toast.makeText(context, AppStrings.get(R.string.installer_obb_failed), Toast.LENGTH_LONG).show()
            }
            return
        }
        val message = when (status) {
            PackageInstaller.STATUS_SUCCESS -> AppStrings.get(R.string.installer_success)
            PackageInstaller.STATUS_FAILURE_ABORTED -> AppStrings.get(R.string.installer_cancelled)
            PackageInstaller.STATUS_FAILURE_STORAGE -> AppStrings.get(R.string.installer_space)
            else -> AppStrings.get(
                R.string.installer_failure,
                intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)?.take(240)
                    ?: AppStrings.get(R.string.banner_installer_fail),
            )
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    companion object {
        fun callback(context: Context, obbs: ObbRequest? = null): PendingIntent {
            val intent = Intent(context, InstallResultReceiver::class.java).setAction(UUID.randomUUID().toString())
            if (obbs != null) intent.putExtra(ObbWorker.KEY, obbs.encode())
            val flags = if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            return PendingIntent.getBroadcast(context, 0, intent, flags)
        }
    }
}
