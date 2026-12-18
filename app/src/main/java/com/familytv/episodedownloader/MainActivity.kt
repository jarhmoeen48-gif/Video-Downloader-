package com.familytv.episodedownloader

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.mutableStateOf
import androidx.core.content.ContextCompat
import com.familytv.episodedownloader.data.DownloadRepository
import com.familytv.episodedownloader.download.DownloadService
import com.familytv.episodedownloader.ui.EpisodeDownloaderTheme
import com.familytv.episodedownloader.ui.MainScreen

class MainActivity : ComponentActivity() {

    private val sharedBanner = mutableStateOf<String?>(null)

    private val requestNotifPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* optional for foreground notification */ }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DownloadRepository.init(applicationContext)
        askPermissionsIfNeeded()
        handleShareIntent(intent)

        setContent {
            EpisodeDownloaderTheme {
                MainScreen(sharedBannerMessage = sharedBanner.value)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleShareIntent(intent)
    }

    private fun handleShareIntent(intent: Intent?) {
        if (intent?.action != Intent.ACTION_SEND || intent.type != "text/plain") return
        val sharedText = intent.getStringExtra(Intent.EXTRA_TEXT) ?: return
        val urlRegex = Regex("https?://\\S+")
        val url = urlRegex.find(sharedText)?.value?.trimEnd('.', ',', ')', ']') ?: return
        val sharedSubject = intent.getStringExtra(Intent.EXTRA_SUBJECT)
        val quality = DownloadRepository.defaultQuality.value

        val added = DownloadRepository.enqueueSingle(applicationContext, url, sharedSubject, quality)
        DownloadService.sendAction(applicationContext, DownloadService.ACTION_START_ITEM, added.id)
        sharedBanner.value = "Started downloading shared link (${quality.label}): ${added.fileName}"

        intent.action = Intent.ACTION_MAIN
    }

    private fun askPermissionsIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
