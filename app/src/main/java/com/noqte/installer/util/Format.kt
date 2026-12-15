package com.noqte.installer.util

import java.util.Locale

fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes بایت"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(Locale.US, "%.0f کیلوبایت", kb)
    val mb = kb / 1024.0
    if (mb < 1024.0) return String.format(Locale.US, "%.1f مگابایت", mb)
    return String.format(Locale.US, "%.2f گیگابایت", mb / 1024.0)
}
