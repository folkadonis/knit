package com.privateai.gallery.ui

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Compact "x ago" / day-of-week / date label for list rows. No relative-time
 * library dependency — just a few hand-rolled buckets that read naturally.
 */
fun relativeTime(epochMs: Long, now: Long = System.currentTimeMillis()): String {
    val deltaSec = (now - epochMs) / 1000
    return when {
        deltaSec < 45 -> "just now"
        deltaSec < 60 * 60 -> "${(deltaSec / 60).coerceAtLeast(1)}m ago"
        deltaSec < 60 * 60 * 24 -> "${deltaSec / 3600}h ago"
        deltaSec < 60 * 60 * 24 * 7 -> "${deltaSec / 86_400}d ago"
        else -> SimpleDateFormat("d MMM", Locale.getDefault()).format(Date(epochMs))
    }
}
