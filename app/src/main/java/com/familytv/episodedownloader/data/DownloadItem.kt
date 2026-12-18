package com.familytv.episodedownloader.data

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    PAUSED,
    COMPLETED,
    FAILED
}

enum class QualityOption(val label: String, val token: String) {
    Q360("360p", "360"),
    Q480("480p", "480"),
    Q720("720p", "720")
}

data class DownloadItem(
    val id: String,
    val title: String,
    val folderName: String,
    val fileName: String,
    val url: String,
    val quality: String,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = -1L,
    val speedBytesPerSec: Long = 0L,
    val status: DownloadStatus = DownloadStatus.QUEUED,
    val errorMessage: String? = null,
    val savedPath: String? = null
)
