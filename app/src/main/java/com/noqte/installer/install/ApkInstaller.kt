package com.noqte.installer.install

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.app.PendingIntent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.os.Build
import java.io.File
import java.io.FileInputStream

/**
 * نصب واقعی APK با PackageInstaller.
 *
 * چرا سریع است:
 *  - فایل از کش مستقیماً به نشست نصب استریم می‌شود؛ هیچ کپی اضافه‌ای ساخته نمی‌شود.
 *  - اندازهٔ کل از قبل اعلام می‌شود (setSize) تا سیستم فضای لازم را یک‌جا رزرو کند.
 *  - چند فایل split در یک نشست واحد نوشته می‌شوند (یک بار باز کردن نشست، یک بار تأیید).
 */
object ApkInstaller {

    const val ACTION_INSTALL_COMMIT = "com.noqte.installer.INSTALL_COMMIT"
    const val EXTRA_SESSION_ID = "session_id"

    private const val BUFFER = 256 * 1024

    /** آیا کاربر/سیستم اجازهٔ نصب از این برنامه را داده است؟ */
    fun canRequestInstalls(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    /** نصب بی‌صدا فقط برای Device Owner / Profile Owner یا روت ممکن است. */
    fun isPrivileged(context: Context): Boolean {
        return try {
            val dpm = context.getSystemService(Context.DEVICE_POLICY_SERVICE)
                as? android.app.admin.DevicePolicyManager ?: return false
            dpm.isDeviceOwnerApp(context.packageName) || dpm.isProfileOwnerApp(context.packageName)
        } catch (t: Throwable) {
            false
        }
    }

    /**
     * یک نشست نصب می‌سازد و همهٔ فایل‌ها را در آن می‌نویسد.
     * @return شناسهٔ نشست
     */
    fun install(context: Context, apks: List<File>): Int {
        require(apks.isNotEmpty()) { "فایلی برای نصب وجود ندارد" }
        val installer = context.packageManager.packageInstaller
        val totalSize = apks.sumOf { it.length() }

        val params = PackageInstaller.SessionParams(
            PackageInstaller.SessionParams.MODE_FULL_INSTALL
        )
        params.setSize(totalSize)
        params.setInstallLocation(PackageInfo.INSTALL_LOCATION_AUTO)

        // فقط روی دستگاه دارای دسترسی ویژه اثر دارد؛ در غیر این صورت سیستم نادیده می‌گیرد
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            try {
                params.setRequiresUserAction(!isPrivileged(context))
            } catch (_: Throwable) {
                // نادیده گرفتن؛ رفتار پیش‌فرض امن است
            }
        }

        val sessionId = installer.createSession(params)
        try {
            installer.openSession(sessionId).use { session ->
                apks.forEach { file -> writeIntoSession(session, file) }
                session.commit(buildCallback(context, sessionId))
            }
        } catch (t: Throwable) {
            runCatching { installer.abandonSession(sessionId) }
            throw t
        }
        return sessionId
    }

    private fun writeIntoSession(session: PackageInstaller.Session, file: File) {
        val size = file.length()
        val name = if (file.name.isBlank()) "base.apk" else file.name
        session.openWrite(name, 0, size).use { out ->
            FileInputStream(file).use { input ->
                val buffer = ByteArray(BUFFER)
                var copied = 0L
                while (true) {
                    val read = input.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    out.write(buffer, 0, read)
                    copied += read
                }
                if (copied != size) {
                    throw IllegalStateException("طول فایل $name با اندازهٔ اعلام‌شده نمی‌خواند")
                }
                out.flush()
                session.fsync(out)
            }
        }
    }

    private fun buildCallback(context: Context, sessionId: Int): IntentSender {
        val intent = Intent(context, InstallResultReceiver::class.java).apply {
            action = ACTION_INSTALL_COMMIT
            putExtra(EXTRA_SESSION_ID, sessionId)
        }
        var flags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            flags = flags or PendingIntent.FLAG_MUTABLE
        }
        return PendingIntent.getBroadcast(context, sessionId, intent, flags).intentSender
    }
}
