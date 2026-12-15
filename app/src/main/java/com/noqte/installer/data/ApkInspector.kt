package com.noqte.installer.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.graphics.drawable.toBitmap
import java.io.File
import java.security.MessageDigest

data class ApkInfo(
    val packageName: String,
    val label: String,
    val versionName: String?,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val signerSha256: String?,
    val icon: Bitmap?
)

/**
 * خواندن اطلاعات بسته مستقیماً از فایل APK، بدون نیاز به نصب یا برنامهٔ کمکی.
 */
object ApkInspector {

    @Suppress("DEPRECATION")
    fun inspect(context: Context, apk: File): ApkInfo? {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }

        val info: PackageInfo = try {
            pm.getPackageArchiveInfo(apk.absolutePath, flags) ?: return null
        } catch (t: Throwable) {
            return null
        }

        val app = info.applicationInfo ?: return null
        app.sourceDir = apk.absolutePath
        app.publicSourceDir = apk.absolutePath

        val label = try {
            app.loadLabel(pm)?.toString()?.takeIf { it.isNotBlank() }
        } catch (t: Throwable) {
            null
        } ?: info.packageName

        val icon = try {
            app.loadIcon(pm)?.toBitmap(144, 144)
        } catch (t: Throwable) {
            null
        }

        var minSdk = 0
        var targetSdk = 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                minSdk = app.minSdkVersion
                targetSdk = app.targetSdkVersion
            } catch (_: Throwable) {
                // روی برخی نسخه‌ها این فیلدها در بستهٔ آرشیوی پر نمی‌شوند
            }
        }

        return ApkInfo(
            packageName = info.packageName,
            label = label,
            versionName = info.versionName,
            versionCode = PackageInfoCompat.getLongVersionCode(info),
            minSdk = minSdk,
            targetSdk = targetSdk,
            signerSha256 = signerDigest(info),
            icon = icon
        )
    }

    @Suppress("DEPRECATION")
    private fun signerDigest(info: PackageInfo): String? {
        return try {
            val bytes: ByteArray? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                val signing = info.signingInfo ?: return null
                val signers = if (signing.hasMultipleSigners()) {
                    signing.apkContentsSigners
                } else {
                    signing.signingCertificateHistory
                }
                signers?.firstOrNull()?.toByteArray()
            } else {
                info.signatures?.firstOrNull()?.toByteArray()
            }
            bytes?.let { sha256(it) }
        } catch (t: Throwable) {
            null
        }
    }

    fun sha256(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
