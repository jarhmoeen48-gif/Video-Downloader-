package com.familytv.episodedownloader.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.familytv.episodedownloader.data.DownloadItem
import com.familytv.episodedownloader.data.DownloadRepository
import com.familytv.episodedownloader.data.DownloadStatus
import com.familytv.episodedownloader.data.QualityOption
import com.familytv.episodedownloader.download.DownloadService

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(sharedBannerMessage: String?) {
    val context = LocalContext.current
    val items by DownloadRepository.items.collectAsState()
    val selectedQuality by DownloadRepository.defaultQuality.collectAsState()
    val showSizeAndSpeed by DownloadRepository.showSizeAndSpeed.collectAsState()

    var selectedTab by remember { mutableIntStateOf(0) }

    var singleUrl by remember { mutableStateOf("") }
    var singleTitle by remember { mutableStateOf("") }

    var showName by remember { mutableStateOf("") }
    var urlTemplate by remember { mutableStateOf("") }
    var fromEp by remember { mutableStateOf("1") }
    var toEp by remember { mutableStateOf("8") }

    val totalKnownSize = items.filter { it.totalBytes > 0L }.sumOf { it.totalBytes }
    val activeSpeed = items.filter { it.status == DownloadStatus.DOWNLOADING }.sumOf { it.speedBytesPerSec }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("EpisodeDownloader", fontWeight = FontWeight.SemiBold) }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!sharedBannerMessage.isNullOrBlank()) {
                item {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Text(
                            text = sharedBannerMessage,
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            item {
                Text(
                    text = "Preferred Quality & Display",
                    style = MaterialTheme.typography.labelLarge
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    QualityOption.entries.forEach { option ->
                        FilterChip(
                            selected = selectedQuality == option,
                            onClick = { DownloadRepository.setDefaultQuality(context, option) },
                            label = { Text(option.label) }
                        )
                    }
                    Spacer(modifier = Modifier.weight(1f))
                    FilterChip(
                        selected = showSizeAndSpeed,
                        onClick = { DownloadRepository.setShowSizeAndSpeed(context, !showSizeAndSpeed) },
                        label = { Text("Size & Speed") }
                    )
                }
                Text(
                    text = "Saved to Downloads/TVShows/ as FAT32-safe files. Batch templates can use {ep} and {quality}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            item {
                TabRow(selectedTabIndex = selectedTab) {
                    Tab(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        text = { Text("Direct Link") }
                    )
                    Tab(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        text = { Text("Episode Batch") }
                    )
                }
            }

            item {
                if (selectedTab == 0) {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = singleUrl,
                                onValueChange = { singleUrl = it },
                                label = { Text("Direct MP4 / Media Link") },
                                placeholder = { Text("https://example.com/video.mp4") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            OutlinedTextField(
                                value = singleTitle,
                                onValueChange = { singleTitle = it },
                                label = { Text("Custom Name (optional)") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            Button(
                                onClick = {
                                    val trimmed = singleUrl.trim()
                                    if (trimmed.startsWith("http://") || trimmed.startsWith("https://")) {
                                        val added = DownloadRepository.enqueueSingle(
                                            context,
                                            trimmed,
                                            singleTitle.trim().takeIf { it.isNotBlank() },
                                            selectedQuality
                                        )
                                        DownloadService.sendAction(context, DownloadService.ACTION_START_ITEM, added.id)
                                        singleUrl = ""
                                        singleTitle = ""
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Download (${selectedQuality.label})")
                            }
                        }
                    }
                } else {
                    Card(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedTextField(
                                value = showName,
                                onValueChange = { showName = it },
                                label = { Text("Show Name") },
                                placeholder = { Text("MySeries") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                OutlinedTextField(
                                    value = fromEp,
                                    onValueChange = { fromEp = it.filter(Char::isDigit) },
                                    label = { Text("From Ep") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                                OutlinedTextField(
                                    value = toEp,
                                    onValueChange = { toEp = it.filter(Char::isDigit) },
                                    label = { Text("To Ep") },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    modifier = Modifier.weight(1f),
                                    singleLine = true
                                )
                            }
                            OutlinedTextField(
                                value = urlTemplate,
                                onValueChange = { urlTemplate = it },
                                label = { Text("URL Pattern") },
                                placeholder = { Text("https://example.com/ep-{ep}-{quality}p.mp4") },
                                modifier = Modifier.fillMaxWidth(),
                                singleLine = true
                            )
                            Button(
                                onClick = {
                                    val tpl = urlTemplate.trim()
                                    val start = fromEp.toIntOrNull() ?: 1
                                    val end = toEp.toIntOrNull() ?: start
                                    if (tpl.startsWith("http://") || tpl.startsWith("https://")) {
                                        DownloadRepository.enqueueBatch(
                                            context = context,
                                            showName = showName.trim().ifBlank { "Show" },
                                            urlTemplate = tpl,
                                            fromEp = start,
                                            toEp = end,
                                            quality = selectedQuality
                                        )
                                        DownloadService.sendAction(context, DownloadService.ACTION_START_NEXT)
                                        urlTemplate = ""
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Queue Episodes (${selectedQuality.label})")
                            }
                        }
                    }
                }
            }

            item {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Downloads (${items.size})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    if (showSizeAndSpeed && (totalKnownSize > 0L || activeSpeed > 0L)) {
                        val summary = buildString {
                            if (activeSpeed > 0L) append("${formatBytes(activeSpeed)}/s")
                            if (activeSpeed > 0L && totalKnownSize > 0L) append(" • ")
                            if (totalKnownSize > 0L) append("Total ${formatBytes(totalKnownSize)}")
                        }
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            if (items.isEmpty()) {
                item {
                    Text(
                        text = "No downloads yet. Paste a direct link above, queue a batch, or share a link from another app.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                }
            } else {
                items(items, key = { it.id }) { item ->
                    DownloadItemCard(
                        item = item,
                        showSizeAndSpeed = showSizeAndSpeed,
                        onPause = { DownloadService.sendAction(context, DownloadService.ACTION_PAUSE, item.id) },
                        onResume = { DownloadService.sendAction(context, DownloadService.ACTION_RESUME, item.id) },
                        onRemove = { DownloadService.sendAction(context, DownloadService.ACTION_CANCEL, item.id) }
                    )
                }
            }

            item { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun DownloadItemCard(
    item: DownloadItem,
    showSizeAndSpeed: Boolean,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRemove: () -> Unit
) {
    val progress = if (item.totalBytes > 0L) {
        (item.downloadedBytes.toFloat() / item.totalBytes.toFloat()).coerceIn(0f, 1f)
    } else 0f

    val pct = if (item.status == DownloadStatus.COMPLETED) 100 else (progress * 100).toInt()

    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = item.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${item.fileName} • ${item.quality}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                when (item.status) {
                    DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED -> {
                        IconButton(onClick = onPause) {
                            Icon(Icons.Default.Pause, contentDescription = "Pause")
                        }
                    }
                    DownloadStatus.PAUSED -> {
                        IconButton(onClick = onResume) {
                            Icon(Icons.Default.PlayArrow, contentDescription = "Resume")
                        }
                    }
                    DownloadStatus.FAILED -> {
                        IconButton(onClick = onResume) {
                            Icon(Icons.Default.Refresh, contentDescription = "Retry")
                        }
                    }
                    DownloadStatus.COMPLETED -> Unit
                }

                IconButton(onClick = onRemove) {
                    Icon(Icons.Default.Delete, contentDescription = "Remove")
                }
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (item.status == DownloadStatus.DOWNLOADING && item.totalBytes <= 0L) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else {
                LinearProgressIndicator(
                    progress = { if (item.status == DownloadStatus.COMPLETED) 1f else progress },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            if (showSizeAndSpeed) {
                val statsLine = when (item.status) {
                    DownloadStatus.QUEUED -> "Queued"
                    DownloadStatus.DOWNLOADING -> {
                        val sizePart = if (item.totalBytes > 0L) {
                            "${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)} ($pct%)"
                        } else {
                            "${formatBytes(item.downloadedBytes)} (size unknown)"
                        }
                        val speedPart = "${formatBytes(item.speedBytesPerSec)}/s"
                        val etaPart = formatEta(item.totalBytes, item.downloadedBytes, item.speedBytesPerSec)
                        if (etaPart != null) "$sizePart • $speedPart • ETA $etaPart" else "$sizePart • $speedPart"
                    }
                    DownloadStatus.PAUSED -> {
                        val sizePart = if (item.totalBytes > 0L) {
                            "${formatBytes(item.downloadedBytes)} / ${formatBytes(item.totalBytes)} ($pct%)"
                        } else {
                            formatBytes(item.downloadedBytes)
                        }
                        "Paused • $sizePart"
                    }
                                        DownloadStatus.COMPLETED -> {
                        val finalSize = if (item.totalBytes > 0L) item.totalBytes else item.downloadedBytes
                        "Saved (${formatBytes(finalSize)}) • ${item.savedPath ?: item.fileName}"
                    }
                    DownloadStatus.FAILED -> "Failed: ${item.errorMessage ?: "Network error"}"
                }

                Text(
                    text = statsLine,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.status == DownloadStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            } else {
                val simpleStatus = when (item.status) {
                    DownloadStatus.QUEUED -> "Queued"
                    DownloadStatus.DOWNLOADING -> "Downloading ($pct%)"
                    DownloadStatus.PAUSED -> "Paused ($pct%)"
                    DownloadStatus.COMPLETED -> "Saved"
                    DownloadStatus.FAILED -> "Failed"
                }
                Text(
                    text = simpleStatus,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.status == DownloadStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )
            }
        }
    }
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

private fun formatEta(totalBytes: Long, downloadedBytes: Long, speedBytesPerSec: Long): String? {
    if (totalBytes <= 0L || speedBytesPerSec <= 0L || downloadedBytes >= totalBytes) return null
    val seconds = ((totalBytes - downloadedBytes) / speedBytesPerSec).coerceAtLeast(1L)
    val mins = seconds / 60L
    val secs = seconds % 60L
    return if (mins >= 60L) {
        val hrs = mins / 60L
        val remMins = mins % 60L
        "${hrs}h ${remMins}m"
    } else if (mins > 0L) {
        "${mins}m ${secs}s"
    } else {
        "${secs}s"
    }
}
