package com.familytv.episodedownloader.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

object DownloadRepository {
    private const val PREFS_NAME = "episode_downloader_prefs"
    private const val KEY_DEFAULT_QUALITY = "default_quality"
    private const val KEY_SHOW_STATS = "show_size_and_speed"
    private const val QUEUE_FILE = "download_queue.json"

    private val _items = MutableStateFlow<List<DownloadItem>>(emptyList())
    val items: StateFlow<List<DownloadItem>> = _items.asStateFlow()

    private val _defaultQuality = MutableStateFlow(QualityOption.Q480)
    val defaultQuality: StateFlow<QualityOption> = _defaultQuality.asStateFlow()

    private val _showSizeAndSpeed = MutableStateFlow(true)
    val showSizeAndSpeed: StateFlow<Boolean> = _showSizeAndSpeed.asStateFlow()

    @Volatile
    private var initialized = false

    fun init(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val savedQ = prefs.getString(KEY_DEFAULT_QUALITY, QualityOption.Q480.name)
            _defaultQuality.value = QualityOption.entries.firstOrNull { it.name == savedQ }
                ?: QualityOption.Q480
            _showSizeAndSpeed.value = prefs.getBoolean(KEY_SHOW_STATS, true)
            _items.value = loadQueue(context)
            initialized = true
        }
    }

    fun setDefaultQuality(context: Context, quality: QualityOption) {
        _defaultQuality.value = quality
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DEFAULT_QUALITY, quality.name)
            .apply()
    }

    fun setShowSizeAndSpeed(context: Context, enabled: Boolean) {
        _showSizeAndSpeed.value = enabled
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_SHOW_STATS, enabled)
            .apply()
    }

    fun enqueueSingle(context: Context, url: String, title: String?, quality: QualityOption): DownloadItem {
        init(context)
        val cleanUrl = url.trim()
        val inferredName = title?.takeIf { it.isNotBlank() } ?: inferTitleFromUrl(cleanUrl)
        val safeTitle = sanitizeFat32(inferredName)
        val ext = inferExtension(cleanUrl)
        val fileName = "${safeTitle}_${quality.label}.$ext"
        val item = DownloadItem(
            id = UUID.randomUUID().toString(),
            title = inferredName,
            folderName = "SharedLinks",
            fileName = fileName,
            url = cleanUrl,
            quality = quality.label,
            status = DownloadStatus.QUEUED
        )
        updateItems(context) { listOf(item) + it }
        return item
    }

    fun enqueueBatch(
        context: Context,
        showName: String,
        urlTemplate: String,
        fromEp: Int,
        toEp: Int,
        quality: QualityOption
    ): List<DownloadItem> {
        init(context)
        val safeShow = sanitizeFat32(showName.ifBlank { "Show" })
        val start = minOf(fromEp, toEp).coerceAtLeast(1)
        val end = maxOf(fromEp, toEp).coerceAtLeast(start)
        val newItems = mutableListOf<DownloadItem>()
        for (ep in start..end) {
            val epPadded = ep.toString().padStart(2, '0')
            val resolvedUrl = urlTemplate.trim()
                .replace("{ep}", ep.toString())
                .replace("{ep2}", epPadded)
                .replace("{quality}", quality.token)
            val ext = inferExtension(resolvedUrl)
            newItems.add(
                DownloadItem(
                    id = UUID.randomUUID().toString(),
                    title = "$showName — Ep$ep",
                    folderName = safeShow,
                    fileName = "${safeShow}_Ep${epPadded}_${quality.label}.$ext",
                    url = resolvedUrl,
                    quality = quality.label,
                    status = DownloadStatus.QUEUED
                )
            )
        }
        updateItems(context) { newItems + it }
        return newItems
    }

    fun updateItem(context: Context, id: String, transform: (DownloadItem) -> DownloadItem) {
        updateItems(context) { list ->
            list.map { if (it.id == id) transform(it) else it }
        }
    }

    fun removeItem(context: Context, id: String) {
        val tempFile = getTempFile(context, id)
        if (tempFile.exists()) tempFile.delete()
        updateItems(context) { list -> list.filterNot { it.id == id } }
    }

    fun getItem(id: String): DownloadItem? = _items.value.firstOrNull { it.id == id }

    fun getTempFile(context: Context, id: String): File {
        val dir = File(context.filesDir, "partial_downloads")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "$id.part")
    }

    fun sanitizeFat32(raw: String): String {
        val cleaned = raw.trim()
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .replace(Regex("\\s+"), "_")
            .replace(Regex("_+"), "_")
            .trim('_')
        return cleaned.take(60).ifBlank { "video" }
    }

    private fun inferTitleFromUrl(url: String): String {
        val path = url.substringBefore('?').substringAfterLast('/')
        val base = path.substringBeforeLast('.', path)
        return base.takeIf { it.isNotBlank() && it.length <= 60 } ?: "Video_${System.currentTimeMillis() % 10000}"
    }

    private fun inferExtension(url: String): String {
        val last = url.substringBefore('?').substringAfterLast('/').lowercase()
        val ext = last.substringAfterLast('.', "")
        return if (ext in listOf("mp4", "mkv", "avi", "mov", "webm")) ext else "mp4"
    }

    private fun updateItems(context: Context, transform: (List<DownloadItem>) -> List<DownloadItem>) {
        val updated = transform(_items.value)
        _items.value = updated
        saveQueue(context, updated)
    }

        private fun saveQueue(context: Context, items: List<DownloadItem>) {
        runCatching {
            val arr = JSONArray()
            items.forEach { item ->
                arr.put(JSONObject().apply {
                    put("id", item.id)
                    put("title", item.title)
                    put("folderName", item.folderName)
                    put("fileName", item.fileName)
                    put("url", item.url)
                    put("quality", item.quality)
                    put("downloadedBytes", item.downloadedBytes)
                    put("totalBytes", item.totalBytes)
                    put("status", item.status.name)
                    put("errorMessage", item.errorMessage ?: "")
                    put("savedPath", item.savedPath ?: "")
                })
            }
            File(context.filesDir, QUEUE_FILE).writeText(arr.toString())
        }
    }

    private fun loadQueue(context: Context): List<DownloadItem> {
        val file = File(context.filesDir, QUEUE_FILE)
        if (!file.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(file.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val status = runCatching {
                        DownloadStatus.valueOf(o.getString("status"))
                    }.getOrDefault(DownloadStatus.PAUSED)
                    val normalizedStatus = if (status == DownloadStatus.DOWNLOADING) {
                        DownloadStatus.PAUSED
                    } else status
                    add(
                        DownloadItem(
                            id = o.getString("id"),
                            title = o.getString("title"),
                            folderName = o.getString("folderName"),
                            fileName = o.getString("fileName"),
                            url = o.getString("url"),
                            quality = o.getString("quality"),
                            downloadedBytes = o.optLong("downloadedBytes", 0L),
                            totalBytes = o.optLong("totalBytes", -1L),
                            status = normalizedStatus,
                            errorMessage = o.optString("errorMessage").takeIf { it.isNotBlank() },
                            savedPath = o.optString("savedPath").takeIf { it.isNotBlank() }
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }
}
