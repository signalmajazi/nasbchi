package com.noqte.installer.data

/**
 * یک بستهٔ آمادهٔ نصب که در حافظهٔ داخلی برنامه نگه داشته می‌شود.
 * اطلاعاتش یک بار خوانده و ذخیره می‌شود تا لیست بدون بازخوانی فایل نمایش داده شود.
 */
data class CacheEntry(
    val key: String,
    val packageName: String,
    val label: String,
    val versionName: String?,
    val versionCode: Long,
    val minSdk: Int,
    val targetSdk: Int,
    val sizeBytes: Long,
    val sha256: String,
    val signerSha256: String?,
    val iconPath: String?,
    val splitFiles: List<String>,
    val addedAt: Long,
    val lastUsedAt: Long
) {
    val isSplit: Boolean get() = splitFiles.size > 1
}
