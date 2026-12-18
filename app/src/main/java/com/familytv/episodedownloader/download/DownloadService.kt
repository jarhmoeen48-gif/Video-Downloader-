package com.familytv.episodedownloader.download

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Environment
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import com.familytv.episodedownloader.MainActivity
import com.familytv.episodedownloader.data.DownloadItem
import com.familytv.episodedownloader.data.DownloadRepository
import com.familytv.episodedownloader.data.DownloadStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

class DownloadService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val activeJobs = ConcurrentHashMap<String, Job>()

    override fun onCreate() {
        super.onCreate()
        DownloadRepository.init(applicationContext)
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val action = intent?.action ?: ACTION_START_NEXT
        val itemId = intent?.getStringExtra(EXTRA_ITEM_ID)

        when (action) {
            ACTION_START_NEXT -> {
                startForeground(NOTIF_ID, buildNotification("Checking download queue...", 0, true))
                startNextQueued()
            }
            ACTION_START_ITEM -> if (itemId != null) {
                DownloadRepository.updateItem(applicationContext, itemId) {
                    it.copy(status = DownloadStatus.QUEUED, errorMessage = null)
                }
                startForeground(NOTIF_ID, buildNotification("Starting download...", 0, true))
                launchDownload(itemId)
            }
            ACTION_PAUSE -> if (itemId != null) {
                activeJobs.remove(itemId)?.cancel()
                DownloadRepository.updateItem(applicationContext, itemId) {
                    it.copy(status = DownloadStatus.PAUSED, speedBytesPerSec = 0L)
                }
                checkIdleOrNext()
            }
            ACTION_RESUME -> if (itemId != null) {
                DownloadRepository.updateItem(applicationContext, itemId) {
                    it.copy(status = DownloadStatus.QUEUED, errorMessage = null)
                }
                startForeground(NOTIF_ID, buildNotification("Resuming download...", 0, true))
                launchDownload(itemId)
            }
            ACTION_CANCEL -> if (itemId != null) {
                activeJobs.remove(itemId)?.cancel()
                DownloadRepository.removeItem(applicationContext, itemId)
                checkIdleOrNext()
            }
        }
        return START_NOT_STICKY
    }

    private fun startNextQueued() {
        if (activeJobs.isNotEmpty()) return
        val next = DownloadRepository.items.value.lastOrNull { it.status == DownloadStatus.QUEUED }
        if (next != null) {
            launchDownload(next.id)
        } else {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun checkIdleOrNext() {
        if (activeJobs.isEmpty()) {
            startNextQueued()
        }
    }

    private fun launchDownload(itemId: String) {
        if (activeJobs.containsKey(itemId)) return
        val job = serviceScope.launch {
            try {
                performDownload(itemId)
            } catch (_: CancellationException) {
                // Paused or cancelled cleanly
            } catch (e: Exception) {
                DownloadRepository.updateItem(applicationContext, itemId) {
                    it.copy(
                        status = DownloadStatus.FAILED,
                        speedBytesPerSec = 0L,
                        errorMessage = e.message ?: "Download failed"
                    )
                }
            } finally {
                activeJobs.remove(itemId)
                startNextQueued()
            }
        }
        activeJobs[itemId] = job
    }

    private fun performDownload(itemId: String) {
        val item = DownloadRepository.getItem(itemId) ?: return
        val partFile = DownloadRepository.getTempFile(applicationContext, itemId)
        var existingBytes = if (partFile.exists()) partFile.length() else 0L

        DownloadRepository.updateItem(applicationContext, itemId) {
            it.copy(
                status = DownloadStatus.DOWNLOADING,
                downloadedBytes = existingBytes,
                errorMessage = null
            )
        }

        val connection = (URL(item.url).openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 20_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "EpisodeDownloader/1.1")
            if (existingBytes > 0L) {
                setRequestProperty("Range", "bytes=$existingBytes-")
            }
        }

        try {
            val code = connection.responseCode
            val isResumed = code == HttpURLConnection.HTTP_PARTIAL
            if (code !in 200..299 && !isResumed) {
                if (code == 416 && existingBytes > 0L) {
                    val savedPath = moveToDownloads(partFile, item)
                    DownloadRepository.updateItem(applicationContext, itemId) {
                        it.copy(
                            status = DownloadStatus.COMPLETED,
                            speedBytesPerSec = 0L,
                            savedPath = savedPath
                        )
                    }
                    return
                }
                throw IllegalStateException("Server returned HTTP $code")
            }

            if (!isResumed && existingBytes > 0L) {
                existingBytes = 0L
                partFile.delete()
            }

            val contentLength = connection.contentLengthLong
            val totalBytes = when {
                isResumed && contentLength > 0L -> existingBytes + contentLength
                !isResumed && contentLength > 0L -> contentLength
                else -> item.totalBytes
            }

            DownloadRepository.updateItem(applicationContext, itemId) {
                it.copy(downloadedBytes = existingBytes, totalBytes = totalBytes)
            }

            var downloaded = existingBytes
            var lastUiUpdate = System.currentTimeMillis()
            var bytesSinceTick = 0L

            connection.inputStream.use { input ->
                FileOutputStream(partFile, isResumed).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        bytesSinceTick += read

                        val now = System.currentTimeMillis()
                        val elapsed = now - lastUiUpdate
                        if (elapsed >= 500L) {
                            val speed = (bytesSinceTick * 1000L) / elapsed.coerceAtLeast(1L)
                            DownloadRepository.updateItem(applicationContext, itemId) {
                                it.copy(
                                    downloadedBytes = downloaded,
                                    totalBytes = totalBytes,
                                    speedBytesPerSec = speed
                                )
                            }
                            val pct = if (totalBytes > 0L) ((downloaded * 100) / totalBytes).toInt() else 0
                            val notifText = if (totalBytes > 0L) {
                                "${item.title} • ${formatBytes(downloaded)} / ${formatBytes(totalBytes)} • ${formatBytes(speed)}/s"
                            } else {
                                "${item.title} • ${formatBytes(downloaded)} • ${formatBytes(speed)}/s"
                            }
                            updateNotification(notifText, pct, totalBytes <= 0L)
                            lastUiUpdate = now
                            bytesSinceTick = 0L
                        }
                    }
                }
            }

            val savedPath = moveToDownloads(partFile, item)
            DownloadRepository.updateItem(applicationContext, itemId) {
                it.copy(
                    downloadedBytes = downloaded,
                    totalBytes = if (totalBytes > 0L) totalBytes else downloaded,
                    speedBytesPerSec = 0L,
                    status = DownloadStatus.COMPLETED,
                    savedPath = savedPath
                )
            }
            updateNotification("Saved: ${item.fileName} (${formatBytes(downloaded)})", 100, false)
        } finally {
            connection.disconnect()
        }
    }

    private fun moveToDownloads(partFile: File, item: DownloadItem): String {
        val relativeDir = "TVShows/${item.folderName}"
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, item.fileName)
                put(MediaStore.Downloads.MIME_TYPE, guessMimeType(item.fileName))
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$relativeDir")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("Could not create file in Downloads")
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(partFile).use { input ->
                    input.copyTo(out)
                }
            } ?: throw IllegalStateException("Could not write to Downloads")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            partFile.delete()
            "Downloads/$relativeDir/${item.fileName}"
        } else {
            val dir = File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                relativeDir
            )
            if (!dir.exists()) dir.mkdirs()
            val target = File(dir, item.fileName)
            FileInputStream(partFile).use { input ->
                FileOutputStream(target).use { out ->
                    input.copyTo(out)
                }
            }
            partFile.delete()
            target.absolutePath
        }
    }

    private fun guessMimeType(fileName: String): String = when {
        fileName.endsWith(".mkv", true) -> "video/x-matroska"
        fileName.endsWith(".webm", true) -> "video/webm"
        fileName.endsWith(".mov", true) -> "video/quicktime"
        fileName.endsWith(".avi", true) -> "video/x-msvideo"
        else -> "video/mp4"
    }

    private fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 KB"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        val gb = mb / 1024.0
        return when {
            gb >= 1.0 -> String.format("%.2f GB", gb)
            mb >= 1.0 -> String.format("%.1f MB", mb)
            else -> String.format("%.0f KB", kb)
        }
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Episode Downloads",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String, progress: Int, indeterminate: Boolean): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("EpisodeDownloader")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentIntent(openIntent)
            .setOnlyAlertOnce(true)
            .setProgress(100, progress, indeterminate)
            .build()
    }

    private fun updateNotification(text: String, progress: Int, indeterminate: Boolean) {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text, progress, indeterminate))
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "episode_downloads"
        const val NOTIF_ID = 1001
        const val ACTION_START_NEXT = "com.familytv.episodedownloader.START_NEXT"
        const val ACTION_START_ITEM = "com.familytv.episodedownloader.START_ITEM"
        const val ACTION_PAUSE = "com.familytv.episodedownloader.PAUSE"
        const val ACTION_RESUME = "com.familytv.episodedownloader.RESUME"
        const val ACTION_CANCEL = "com.familytv.episodedownloader.CANCEL"
        const val EXTRA_ITEM_ID = "extra_item_id"

        fun sendAction(context: Context, action: String, itemId: String? = null) {
            val intent = Intent(context, DownloadService::class.java).apply {
                this.action = action
                if (itemId != null) putExtra(EXTRA_ITEM_ID, itemId)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }
}
