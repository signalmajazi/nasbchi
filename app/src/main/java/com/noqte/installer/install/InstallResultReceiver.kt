package com.noqte.installer.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build

/**
 * سیستم نتیجهٔ هر نشست نصب را به این گیرنده می‌فرستد.
 * در حالت عادی اندروید ابتدا STATUS_PENDING_USER_ACTION می‌فرستد و باید
 * صفحهٔ تأیید خود سیستم را باز کنیم؛ همین نقطه، «یک کلیک» واقعی است.
 */
class InstallResultReceiver : BroadcastReceiver() {

    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        val sessionId = intent.getIntExtra(ApkInstaller.EXTRA_SESSION_ID, -1)
        val status = intent.getIntExtra(
            PackageInstaller.EXTRA_STATUS,
            PackageInstaller.STATUS_FAILURE
        )
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                InstallEvents.emit(InstallEvent.Pending(sessionId))
                val confirm: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirm != null) {
                    confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirm) }
                }
            }

            PackageInstaller.STATUS_SUCCESS -> {
                InstallEvents.emit(InstallEvent.Success(sessionId))
            }

            else -> {
                InstallEvents.emit(InstallEvent.Failure(sessionId, message))
            }
        }
    }
}
