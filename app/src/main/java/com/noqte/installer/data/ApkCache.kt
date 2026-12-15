package com.noqte.installer.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * انبار محلی بسته‌ها + فهرست JSON.
 *
 * چرا اینجا و نه cacheDir سیستم: سیستم می‌تواند پوشهٔ cache را هر لحظه خالی کند
 * و نصب وسط کار خراب شود. اینجا حافظهٔ داخلی خود برنامه است و فقط با دکمهٔ
 * «پاک‌سازی کش» یا سقف حجم پاک می‌شود.
 */
class ApkCache(context: Context) {

    companion object {
        /** سقف پیش‌فرض حجم کش: ۲ گیگابایت */
        const val DEFAULT_LIMIT_BYTES: Long = 2L * 1024L * 1024L * 1024L
        private const val INDEX_NAME = "index.json"
    }

    private val root = File(context.filesDir, "apk_store")
    private val indexFile = File(root, INDEX_NAME)
    private val entries = LinkedHashMap<String, CacheEntry>()

    init {
        root.mkdirs()
        load()
    }

    /** پوشهٔ اختصاصی هر بسته؛ نام پوشه از کلید ساخته می‌شود. */
    fun dirFor(key: String): File {
        val safe = key.map { ch ->
            if (ch.isLetterOrDigit() || ch == '.' || ch == '_' || ch == '-') ch else '_'
        }.joinToString("")
        return File(root, safe)
    }

    @Synchronized
    fun all(): List<CacheEntry> = entries.values.sortedByDescending { it.lastUsedAt }

    @Synchronized
    fun get(key: String): CacheEntry? = entries[key]

    @Synchronized
    fun put(entry: CacheEntry) {
        entries[entry.key] = entry
        save()
    }

    @Synchronized
    fun touch(key: String) {
        val existing = entries[key] ?: return
        entries[key] = existing.copy(lastUsedAt = System.currentTimeMillis())
        save()
    }

    @Synchronized
    fun remove(key: String) {
        entries.remove(key)
        dirFor(key).deleteRecursively()
        save()
    }

    @Synchronized
    fun clear() {
        entries.clear()
        root.listFiles()?.forEach { f ->
            if (f.name != INDEX_NAME) f.deleteRecursively()
        }
        save()
    }

    @Synchronized
    fun totalSize(): Long = entries.values.sumOf { it.sizeBytes }

    /** قدیمی‌ترین‌ها را حذف می‌کند تا حجم کش زیر سقف بیاید. */
    @Synchronized
    fun enforceLimit(limit: Long) {
        var total = totalSize()
        if (total <= limit) return
        val ordered = entries.values.sortedBy { it.lastUsedAt }
        for (entry in ordered) {
            if (total <= limit) break
            entries.remove(entry.key)
            dirFor(entry.key).deleteRecursively()
            total -= entry.sizeBytes
        }
        save()
    }

    /** فایل‌های واقعی نصب برای یک بسته (پایه + splitها). */
    fun apkFiles(entry: CacheEntry): List<File> {
        val dir = dirFor(entry.key)
        return entry.splitFiles.map { File(dir, it) }.filter { it.exists() }
    }

    private fun load() {
        if (!indexFile.exists()) return
        try {
            val array = JSONArray(indexFile.readText())
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val splits = mutableListOf<String>()
                val splitsJson = o.optJSONArray("splitFiles")
                if (splitsJson != null) {
                    for (j in 0 until splitsJson.length()) splits += splitsJson.getString(j)
                }
                val entry = CacheEntry(
                    key = o.getString("key"),
                    packageName = o.getString("packageName"),
                    label = o.getString("label"),
                    versionName = if (o.isNull("versionName")) null else o.getString("versionName"),
                    versionCode = o.getLong("versionCode"),
                    minSdk = o.optInt("minSdk", 0),
                    targetSdk = o.optInt("targetSdk", 0),
                    sizeBytes = o.optLong("sizeBytes", 0L),
                    sha256 = o.optString("sha256", ""),
                    signerSha256 = if (o.isNull("signerSha256")) null else o.optString("signerSha256"),
                    iconPath = if (o.isNull("iconPath")) null else o.optString("iconPath"),
                    splitFiles = splits,
                    addedAt = o.optLong("addedAt", 0L),
                    lastUsedAt = o.optLong("lastUsedAt", 0L)
                )
                // اگر فایل‌ها دستی پاک شده باشند، رکورد را دور می‌ریزیم
                if (dirFor(entry.key).exists()) entries[entry.key] = entry
            }
        } catch (t: Throwable) {
            // فهرست خراب: از صفر شروع می‌کنیم، فایل‌های یتیم بعداً پاک می‌شوند
            entries.clear()
        }
    }

    private fun save() {
        try {
            val array = JSONArray()
            for (entry in entries.values) {
                val o = JSONObject()
                o.put("key", entry.key)
                o.put("packageName", entry.packageName)
                o.put("label", entry.label)
                o.put("versionName", entry.versionName ?: JSONObject.NULL)
                o.put("versionCode", entry.versionCode)
                o.put("minSdk", entry.minSdk)
                o.put("targetSdk", entry.targetSdk)
                o.put("sizeBytes", entry.sizeBytes)
                o.put("sha256", entry.sha256)
                o.put("signerSha256", entry.signerSha256 ?: JSONObject.NULL)
                o.put("iconPath", entry.iconPath ?: JSONObject.NULL)
                o.put("splitFiles", JSONArray().apply { entry.splitFiles.forEach { put(it) } })
                o.put("addedAt", entry.addedAt)
                o.put("lastUsedAt", entry.lastUsedAt)
                array.put(o)
            }
            val tmp = File(root, "$INDEX_NAME.tmp")
            tmp.writeText(array.toString())
            if (!tmp.renameTo(indexFile)) {
                indexFile.writeText(array.toString())
                tmp.delete()
            }
        } catch (_: Throwable) {
            // نوشتن فهرست نباید نصب را متوقف کند
        }
    }
}
