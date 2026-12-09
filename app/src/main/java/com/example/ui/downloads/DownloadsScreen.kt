package com.example.ui.downloads

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.core.data.local.OfflineDownloadEntity
import com.example.ui.livetv.StreamLahFilterPill
import com.example.ui.theme.EmeraldOnline

@Composable
fun DownloadsScreen(
    downloads: List<OfflineDownloadEntity>,
    autoDeleteHours: Long,
    resolutionOrder: String,
    onPlayOffline: (OfflineDownloadEntity) -> Unit,
    onRetryDownload: (OfflineDownloadEntity) -> Unit,
    onCancelDownload: (String) -> Unit = {},
    onDeleteDownload: (String) -> Unit,
    onChangeAutoDeleteHours: (Long) -> Unit,
    onRunExpirySweep: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary
    val bgColor = MaterialTheme.colorScheme.background
    val surfaceColor = MaterialTheme.colorScheme.surfaceContainerLow
    val elevatedColor = MaterialTheme.colorScheme.surfaceContainerHigh
    val onBg = MaterialTheme.colorScheme.onBackground
    val onSurface = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant

    var showTimerStrip by remember { mutableStateOf(false) }

    val downloadingItems = remember(downloads) {
        downloads.filter { it.status == "DOWNLOADING" || it.status == "QUEUED" }
    }
    val completedItems = remember(downloads) { downloads.filter { it.status == "COMPLETED" } }
    val failedItems = remember(downloads) {
        downloads.filter { it.status != "DOWNLOADING" && it.status != "QUEUED" && it.status != "COMPLETED" }
    }

    val totalMb = downloads.sumOf { it.sizeBytes } / (1024.0 * 1024.0)
    val timerOptions = listOf(0L to "Off", 24L to "24h", 48L to "48h", 168L to "7 Days")
    val activeTimerLabel = timerOptions.firstOrNull { it.first == autoDeleteHours }?.second ?: "${autoDeleteHours}h"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(bgColor)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    onClick = onBack,
                    shape = CircleShape,
                    color = elevatedColor,
                    modifier = Modifier
                        .size(44.dp)
                        .testTag("downloads_back_button")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = onSurface
                        )
                    }
                }
                Column {
                    Text(
                        text = "Downloads",
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = onBg
                    )
                    Text(
                        text = "${downloads.size} ${if (downloads.size == 1) "file" else "files"} · ${String.format("%.1f", totalMb)} MB",
                        style = MaterialTheme.typography.labelSmall,
                        color = secondary
                    )
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    onClick = { showTimerStrip = !showTimerStrip },
                    shape = RoundedCornerShape(50),
                    color = elevatedColor,
                    modifier = Modifier.height(38.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Timer,
                            contentDescription = "Auto-delete timer",
                            tint = secondary,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = activeTimerLabel,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = onSurface
                        )
                    }
                }

                Surface(
                    onClick = onRunExpirySweep,
                    shape = RoundedCornerShape(50),
                    color = elevatedColor,
                    modifier = Modifier
                        .height(38.dp)
                        .testTag("downloads_sweep_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CleaningServices,
                            contentDescription = "Clean expired",
                            tint = accent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Clean",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = onSurface
                        )
                    }
                }
            }
        }

        // Collapsible Auto-Delete Timer Strip
        AnimatedVisibility(visible = showTimerStrip) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "Auto-delete watched downloads after",
                    style = MaterialTheme.typography.labelMedium,
                    color = secondary
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(timerOptions) { (hrs, label) ->
                        StreamLahFilterPill(
                            label = label,
                            selected = autoDeleteHours == hrs,
                            onClick = {
                                onChangeAutoDeleteHours(hrs)
                                showTimerStrip = false
                            }
                        )
                    }
                }
            }
        }

        if (downloads.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DownloadDone,
                        contentDescription = null,
                        tint = secondary,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = "No offline downloads yet",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = onBg
                    )
                    Text(
                        text = "Save any movie or episode from its page to watch anytime without internet.",
                        style = MaterialTheme.typography.bodySmall,
                        color = secondary,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 36.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (downloadingItems.isNotEmpty()) {
                    item(key = "section_downloading") {
                        DownloadSectionTitle("Downloading (${downloadingItems.size})")
                    }
                    items(downloadingItems, key = { "dl_${it.id}" }) { item ->
                        DownloadItemCard(
                            item = item,
                            accent = accent,
                            onAccent = onAccent,
                            surfaceColor = surfaceColor,
                            elevatedColor = elevatedColor,
                            onSurface = onSurface,
                            secondary = secondary,
                            onPlayOffline = { onPlayOffline(item) },
                            onRetry = { onRetryDownload(item) },
                            onCancel = { onCancelDownload(item.id) },
                            onDelete = { onDeleteDownload(item.id) }
                        )
                    }
                }

                if (completedItems.isNotEmpty()) {
                    item(key = "section_completed") {
                        DownloadSectionTitle("Completed (${completedItems.size})")
                    }
                    items(completedItems, key = { "done_${it.id}" }) { item ->
                        DownloadItemCard(
                            item = item,
                            accent = accent,
                            onAccent = onAccent,
                            surfaceColor = surfaceColor,
                            elevatedColor = elevatedColor,
                            onSurface = onSurface,
                            secondary = secondary,
                            onPlayOffline = { onPlayOffline(item) },
                            onRetry = { onRetryDownload(item) },
                            onCancel = { onCancelDownload(item.id) },
                            onDelete = { onDeleteDownload(item.id) }
                        )
                    }
                }

                if (failedItems.isNotEmpty()) {
                    item(key = "section_failed") {
                        DownloadSectionTitle("Failed (${failedItems.size})")
                    }
                    items(failedItems, key = { "fail_${it.id}" }) { item ->
                        DownloadItemCard(
                            item = item,
                            accent = accent,
                            onAccent = onAccent,
                            surfaceColor = surfaceColor,
                            elevatedColor = elevatedColor,
                            onSurface = onSurface,
                            secondary = secondary,
                            onPlayOffline = { onPlayOffline(item) },
                            onRetry = { onRetryDownload(item) },
                            onCancel = { onCancelDownload(item.id) },
                            onDelete = { onDeleteDownload(item.id) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DownloadSectionTitle(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.ExtraBold,
        color = MaterialTheme.colorScheme.onBackground,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp)
    )
}

@Composable
private fun DownloadItemCard(
    item: OfflineDownloadEntity,
    accent: androidx.compose.ui.graphics.Color,
    onAccent: androidx.compose.ui.graphics.Color,
    surfaceColor: androidx.compose.ui.graphics.Color,
    elevatedColor: androidx.compose.ui.graphics.Color,
    onSurface: androidx.compose.ui.graphics.Color,
    secondary: androidx.compose.ui.graphics.Color,
    onPlayOffline: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit
) {
    val sizeMb = item.sizeBytes / (1024.0 * 1024.0)
    val formatExt = remember(item.localFilePath, item.streamUrl) {
        val src = item.localFilePath.ifBlank { item.streamUrl }.lowercase()
        when {
            src.contains(".mkv") -> "MKV"
            src.contains(".ts") || src.contains(".m3u8") -> "HLS"
            src.contains(".webm") -> "WEBM"
            else -> "MP4"
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(surfaceColor)
            .border(
                1.dp,
                MaterialTheme.colorScheme.outline.copy(alpha = 0.12f),
                RoundedCornerShape(16.dp)
            )
            .clickable(enabled = item.status == "COMPLETED", onClick = onPlayOffline)
            .padding(12.dp)
            .testTag("download_row_${item.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        AsyncImage(
            model = item.posterUrl,
            contentDescription = item.title,
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .size(width = 56.dp, height = 80.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(elevatedColor)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = item.title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (item.episodeTitle.isNotBlank()) {
                Text(
                    text = item.episodeTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            when (item.status) {
                "QUEUED" -> {
                    LinearProgressIndicator(
                        color = accent,
                        trackColor = elevatedColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                    )
                    Text(
                        text = "Queued for background download…",
                        style = MaterialTheme.typography.labelSmall,
                        color = secondary
                    )
                }
                "DOWNLOADING" -> {
                    LinearProgressIndicator(
                        progress = { (item.progressPercent / 100f).coerceIn(0.02f, 1f) },
                        color = accent,
                        trackColor = elevatedColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(50))
                    )
                    val totalMbText = if (item.totalBytes > 0L) {
                        " / ${String.format("%.1f", item.totalBytes / (1024.0 * 1024.0))} MB"
                    } else ""
                    Text(
                        text = "${item.progressPercent}% · ${String.format("%.1f", sizeMb)} MB$totalMbText",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent
                    )
                }
                "COMPLETED" -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = null,
                            tint = EmeraldOnline,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "$formatExt · ${String.format("%.1f", sizeMb)} MB",
                            style = MaterialTheme.typography.labelSmall,
                            color = EmeraldOnline,
                            maxLines = 1
                        )
                    }
                }
                else -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = item.errorMessage.ifBlank { "Download interrupted · $formatExt" },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (item.status == "COMPLETED") {
            Surface(
                onClick = onPlayOffline,
                shape = CircleShape,
                color = accent,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play offline",
                        tint = onAccent,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        } else if (item.status == "DOWNLOADING" || item.status == "QUEUED") {
            IconButton(
                onClick = onCancel,
                modifier = Modifier.testTag("download_cancel_${item.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cancel download",
                    tint = secondary
                )
            }
        } else {
            Button(
                onClick = onRetry,
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                modifier = Modifier
                    .height(36.dp)
                    .testTag("download_retry_${item.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Refresh,
                    contentDescription = "Retry download",
                    modifier = Modifier.size(15.dp)
                )
                Spacer(modifier = Modifier.width(4.dp))
                Text("Retry", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold)
            }
        }

        IconButton(onClick = onDelete) {
            Icon(
                imageVector = Icons.Rounded.DeleteOutline,
                contentDescription = "Delete download",
                tint = secondary
            )
        }
    }
}
