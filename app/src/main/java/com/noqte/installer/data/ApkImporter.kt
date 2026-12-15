package com.noqte.installer.data

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.OpenableColumns
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipFile

class ImportException(message: String) : Exception(message)

/**
 * یک فایل (APK ساده یا آرشیو چندبخشی XAPK/APKS/APKM) را می‌گیرد و
 * به یک بستهٔ آمادهٔ نصب در کش تبدیل می‌کند.
 *
 * آرشیوهای چندبخشی خودشان به برنامهٔ خارجی نیاز دارند؛ اینجا خودمان بازشان می‌کنیم.
 */
class ApkImporter(
    private val context: Context,
    private val cache: ApkCache
) {

    enum class Stage { COPYING, EXTRACTING, INSPECTING }

    data class Progress(val stage: Stage, val percent: Int)

    @Throws(ImportException::class)
    fun import(uri: Uri, onProgress: (Progress) -> Unit): CacheEntry {
        val tmpRoot = File(context.cacheDir, "import").apply { mkdirs() }
        val stamp = System.nanoTime()
        val tmpFile = File(tmpRoot, "in-$stamp")
        val staging = File(tmpRoot, "stage-$stamp")

        try {
            val sha = copyWithDigest(uri, tmpFile) { p ->
                onProgress(Progress(Stage.COPYING, p))
            }

            if (!staging.mkdirs()) throw ImportException("ساخت پوشهٔ موقت ناموفق بود")

            val extracted = extractSplits(tmpFile, staging) { p ->
                onProgress(Progress(Stage.EXTRACTING, p))
            }

            val files: List<File>
            if (extracted.isEmpty()) {
                // APK ساده است؛ همان فایل کپی‌شده را پایه می‌گیریم
                val base = File(staging, "base.apk")
                if (!tmpFile.renameTo(base)) {
                    tmpFile.copyTo(base, overwrite = true)
                    tmpFile.delete()
                }
                files = listOf(base)
            } else {
                files = extracted
            }

            onProgress(Progress(Stage.INSPECTING, -1))

            val baseFile = pickBase(files) ?: throw ImportException("فایل APK معتبر پیدا نشد")
            val info = ApkInspector.inspect(context, baseFile)
                ?: throw ImportException("اطلاعات بسته خوانده نشد")

            val key = "${info.packageName}@${info.versionCode}"
            val dir = cache.dirFor(key)
            if (dir.exists()) dir.deleteRecursively()

            if (!staging.renameTo(dir)) {
                dir.mkdirs()
                files.forEach { f -> f.copyTo(File(dir, f.name), overwrite = true) }
            }

            val iconPath = info.icon?.let { bitmap -> saveIcon(dir, bitmap) }

            val storedApks = dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".apk", ignoreCase = true) }
                ?.sortedBy { it.name }
                ?: emptyList()

            if (storedApks.isEmpty()) throw ImportException("هیچ فایل APK ذخیره نشد")

            val entry = CacheEntry(
                key = key,
                packageName = info.packageName,
                label = info.label,
                versionName = info.versionName,
                versionCode = info.versionCode,
                minSdk = info.minSdk,
                targetSdk = info.targetSdk,
                sizeBytes = storedApks.sumOf { it.length() },
                sha256 = sha,
                signerSha256 = info.signerSha256,
                iconPath = iconPath,
                splitFiles = storedApks.map { it.name },
                addedAt = System.currentTimeMillis(),
                lastUsedAt = System.currentTimeMillis()
            )

            cache.put(entry)
            cache.enforceLimit(ApkCache.DEFAULT_LIMIT_BYTES)
            return entry
        } finally {
            tmpFile.delete()
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    private fun saveIcon(dir: File, bitmap: Bitmap): String? {
        return try {
            val file = File(dir, "icon.png")
            FileOutputStream(file).use { out ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 90, out)
            }
            file.absolutePath
        } catch (t: Throwable) {
            null
        }
    }

    private fun contentLength(uri: Uri): Long {
        return try {
            context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                val index = cursor.getColumnIndex(OpenableColumns.SIZE)
                if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) {
                    cursor.getLong(index)
                } else {
                    -1L
                }
            } ?: -1L
        } catch (t: Throwable) {
            -1L
        }
    }

    private fun copyWithDigest(uri: Uri, dest: File, onProgress: (Int) -> Unit): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val total = contentLength(uri)
        val input = context.contentResolver.openInputStream(uri)
            ?: throw ImportException("فایل قابل خواندن نیست")

        input.use { source ->
            FileOutputStream(dest).use { out ->
                val buffer = ByteArray(256 * 1024)
                var readTotal = 0L
                var lastPercent = -1
                while (true) {
                    val read = source.read(buffer)
                    if (read < 0) break
                    if (read == 0) continue
                    out.write(buffer, 0, read)
                    digest.update(buffer, 0, read)
                    readTotal += read
                    if (total > 0) {
                        val percent = ((readTotal * 100) / total).toInt().coerceIn(0, 100)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            onProgress(percent)
                        }
                    }
                }
                out.flush()
            }
        }

        if (dest.length() == 0L) throw ImportException("فایل خالی است")
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    /**
     * اگر فایل یک آرشیو چندبخشی باشد، همهٔ APKهای داخلش را بیرون می‌کشد.
     * برای APK ساده (که خودش zip است ولی هیچ entry با پسوند .apk ندارد) لیست خالی برمی‌گردد.
     */
    private fun extractSplits(zip: File, dest: File, onProgress: (Int) -> Unit): List<File> {
        val result = mutableListOf<File>()
        val zipFile = try {
            ZipFile(zip)
        } catch (t: Throwable) {
            return emptyList()
        }

        zipFile.use { zf ->
            val apkEntries = zf.entries().toList()
                .filter { !it.isDirectory && it.name.endsWith(".apk", ignoreCase = true) }

            if (apkEntries.isEmpty()) return emptyList()

            val totalBytes = apkEntries.sumOf { it.size.coerceAtLeast(0L) }
            var doneBytes = 0L

            for (entry in apkEntries) {
                var name = File(entry.name).name
                if (name.isBlank()) continue
                if (!name.endsWith(".apk", ignoreCase = true)) name = "$name.apk"

                var target = File(dest, name)
                var suffix = 1
                while (target.exists()) {
                    val stem = name.substringBeforeLast('.', name)
                    target = File(dest, "${stem}_${suffix++}.apk")
                }

                zf.getInputStream(entry).use { input ->
                    FileOutputStream(target).use { out ->
                        input.copyTo(out, 256 * 1024)
                    }
                }
                result += target
                doneBytes += entry.size.coerceAtLeast(0L)
                if (totalBytes > 0) {
                    onProgress(((doneBytes * 100) / totalBytes).toInt().coerceIn(0, 100))
                }
            }
        }
        return result
    }

    private fun pickBase(files: List<File>): File? {
        if (files.isEmpty()) return null
        if (files.size == 1) return files[0]

        files.firstOrNull { it.name.equals("base.apk", ignoreCase = true) }?.let { return it }

        val pm = context.packageManager
        for (file in files) {
            val info = try {
                pm.getPackageArchiveInfo(file.absolutePath, 0)
            } catch (t: Throwable) {
                null
            }
            val splits = info?.splitNames
            if (info != null && (splits == null || splits.isEmpty())) {
                return file
            }
        }
        return files.maxByOrNull { it.length() }
    }
}
