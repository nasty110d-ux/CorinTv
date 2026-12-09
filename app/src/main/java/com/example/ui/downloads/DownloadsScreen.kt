package com.example.ui.downloads

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Downloading
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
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
    onDeleteDownload: (String) -> Unit,
    onChangeAutoDeleteHours: (Long) -> Unit,
    onRunExpirySweep: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val accent = MaterialTheme.colorScheme.primary
    val bgColor = MaterialTheme.colorScheme.background
    val surfaceColor = MaterialTheme.colorScheme.surface
    val elevatedColor = MaterialTheme.colorScheme.surfaceVariant
    val onBg = MaterialTheme.colorScheme.onBackground
    val onSurface = MaterialTheme.colorScheme.onSurface
    val secondary = MaterialTheme.colorScheme.onSurfaceVariant

    val totalMb = downloads.sumOf { it.sizeBytes } / (1024.0 * 1024.0)
    val timerOptions = listOf(0L to "Off", 24L to "24h", 48L to "48h", 168L to "7 Days")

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
                        text = "${downloads.size} saved · ${String.format("%.1f", totalMb)} MB",
                        style = MaterialTheme.typography.labelSmall,
                        color = secondary
                    )
                }
            }

            Surface(
                onClick = onRunExpirySweep,
                shape = RoundedCornerShape(50),
                color = elevatedColor,
                modifier = Modifier
                    .height(40.dp)
                    .testTag("downloads_sweep_button")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CleaningServices,
                        contentDescription = "Clean expired",
                        tint = accent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Clean",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = onSurface
                    )
                }
            }
        }

        // Smart Auto-Delete Timer strip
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
                        onClick = { onChangeAutoDeleteHours(hrs) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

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
                        color = secondary
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(downloads, key = { it.id }) { item ->
                    val sizeMb = item.sizeBytes / (1024.0 * 1024.0)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(surfaceColor)
                            .clickable(enabled = item.status == "COMPLETED") { onPlayOffline(item) }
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
                                .size(width = 58.dp, height = 82.dp)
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
                            if (item.status == "DOWNLOADING") {
                                LinearProgressIndicator(
                                    progress = { (item.progressPercent / 100f).coerceIn(0.02f, 1f) },
                                    color = accent,
                                    trackColor = elevatedColor,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(5.dp)
                                        .clip(RoundedCornerShape(50))
                                )
                                Text(
                                    text = "Downloading ${item.progressPercent}% · ${String.format("%.1f", sizeMb)} MB",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent
                                )
                            } else {
                                val statusColor = if (item.status == "COMPLETED") EmeraldOnline else MaterialTheme.colorScheme.error
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (item.status == "COMPLETED") Icons.Rounded.DownloadDone else Icons.Rounded.Downloading,
                                        contentDescription = null,
                                        tint = statusColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = if (item.status == "COMPLETED") {
                                            "Ready offline · ${String.format("%.1f", sizeMb)} MB"
                                        } else {
                                            "Failed — tap Retry"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = statusColor
                                    )
                                }
                            }
                        }
                        if (item.status == "COMPLETED") {
                            Surface(
                                onClick = { onPlayOffline(item) },
                                shape = CircleShape,
                                color = accent,
                                modifier = Modifier.size(40.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.PlayArrow,
                                        contentDescription = "Play offline",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }
                            }
                        } else if (item.status == "FAILED") {
                            Surface(
                                onClick = { onRetryDownload(item) },
                                shape = CircleShape,
                                color = accent,
                                modifier = Modifier
                                    .size(40.dp)
                                    .testTag("download_retry_${item.id}")
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = "Retry download",
                                        tint = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { onDeleteDownload(item.id) }) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Delete download",
                                tint = secondary
                            )
                        }
                    }
                }
            }
        }
    }
}
