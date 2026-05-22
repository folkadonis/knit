package com.privateai.gallery.model

object DownloadPreCheck {
    sealed interface Result {
        data object Allowed : Result
        data object WaitingForWifi : Result
        data class InsufficientStorage(val neededBytes: Long, val freeBytes: Long) : Result
    }

    private const val STORAGE_HEADROOM = 1.2

    fun evaluate(fileSizeBytes: Long, freeBytes: Long, onWifi: Boolean, wifiOnly: Boolean): Result {
        val needed = (fileSizeBytes * STORAGE_HEADROOM).toLong()
        if (freeBytes < needed) return Result.InsufficientStorage(needed, freeBytes)
        if (wifiOnly && !onWifi) return Result.WaitingForWifi
        return Result.Allowed
    }
}
