package com.example.ui.library

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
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
import com.example.core.model.CanonicalMedia
import com.example.core.model.MediaType
import com.example.core.model.TrackingStatus
import com.example.core.model.WatchlistItemDoc
import com.example.ui.livetv.StreamLahFilterPill
import com.example.ui.theme.ObsidianSurface
import com.example.ui.theme.ObsidianSurfaceElevated
import com.example.ui.theme.TextSecondaryDark

@Composable
fun LibraryScreen(
    watchlist: List<WatchlistItemDoc>,
    downloadsCount: Int,
    customCollections: Map<String, Set<String>>,
    onOpenMedia: (CanonicalMedia) -> Unit,
    onRemoveWatchlistItem: (String) -> Unit,
    onCreateCollection: (String) -> Unit,
    onDeleteCollection: (String) -> Unit,
    onOpenDownloads: () -> Unit
) {
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary

    var selectedFilter by remember { mutableStateOf("All") }
    var showNewCollectionDialog by remember { mutableStateOf(false) }

    val builtInFilters = listOf("All", "Movies", "Series", "Anime", "Watching", "Completed")
    val customNames = remember(customCollections) { customCollections.keys.toList() }

    val filtered = remember(watchlist, selectedFilter, customCollections) {
        when (selectedFilter) {
            "All" -> watchlist
            "Movies" -> watchlist.filter { MediaType.fromRaw(it.mediaType) == MediaType.MOVIE }
            "Series" -> watchlist.filter {
                val t = MediaType.fromRaw(it.mediaType)
                t == MediaType.SERIES || t == MediaType.DRAMA
            }
            "Anime" -> watchlist.filter { MediaType.fromRaw(it.mediaType) == MediaType.ANIME }
            "Watching" -> watchlist.filter { TrackingStatus.fromRaw(it.trackingStatus) == TrackingStatus.WATCHING }
            "Completed" -> watchlist.filter { TrackingStatus.fromRaw(it.trackingStatus) == TrackingStatus.COMPLETED }
            else -> {
                val ids = customCollections[selectedFilter].orEmpty()
                watchlist.filter { ids.contains(it.mediaId) }
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
    ) {
        // Header + quick Offline Downloads vault shortcut pill
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = "Library",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Surface(
                onClick = onOpenDownloads,
                shape = RoundedCornerShape(50),
                color = ObsidianSurfaceElevated,
                modifier = Modifier
                    .height(40.dp)
                    .testTag("library_downloads_shortcut")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = "Offline downloads",
                        tint = accent,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = if (downloadsCount > 0) "Downloads ($downloadsCount)" else "Downloads",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )
                }
            }
        }

        // StreamLah Filter Pills + Custom Collections + "+ New collection"
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(builtInFilters) { label ->
                StreamLahFilterPill(
                    label = label,
                    selected = selectedFilter == label,
                    onClick = { selectedFilter = label }
                )
            }
            items(customNames) { colName ->
                StreamLahFilterPill(
                    label = colName,
                    selected = selectedFilter == colName,
                    onClick = { selectedFilter = colName }
                )
            }
            item {
                Surface(
                    onClick = { showNewCollectionDialog = true },
                    shape = RoundedCornerShape(50),
                    color = ObsidianSurfaceElevated,
                    modifier = Modifier
                        .height(38.dp)
                        .testTag("library_new_collection_button")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "New collection",
                            tint = Color.White.copy(alpha = 0.85f),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = "New collection",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White.copy(alpha = 0.85f)
                        )
                    }
                }
            }
        }

        // Optional delete pill when viewing a custom collection
        if (customNames.contains(selectedFilter)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(
                    onClick = {
                        onDeleteCollection(selectedFilter)
                        selectedFilter = "All"
                    }
                ) {
                    Text("Delete \"$selectedFilter\"", color = MaterialTheme.colorScheme.error)
                }
            }
        } else {
            Spacer(modifier = Modifier.height(14.dp))
        }

        if (filtered.isEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(32.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.BookmarkBorder,
                        contentDescription = null,
                        tint = TextSecondaryDark,
                        modifier = Modifier.size(46.dp)
                    )
                    Text(
                        text = if (selectedFilter == "All") "Your library is empty" else "Nothing in $selectedFilter yet",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "Tap + My list on any movie, series, or anime to save it here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondaryDark
                    )
                }
            }
        } else {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val cols = when {
                    maxWidth >= 900.dp -> 5
                    maxWidth >= 600.dp -> 4
                    else -> 3
                }
                LazyVerticalGrid(
                    columns = GridCells.Fixed(cols),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 128.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(filtered, key = { it.id }) { item ->
                        LibraryPosterItem(
                            item = item,
                            onClick = {
                                onOpenMedia(
                                    CanonicalMedia(
                                        id = item.mediaId,
                                        type = MediaType.fromRaw(item.mediaType),
                                        title = item.title,
                                        posterUrl = item.posterUrl,
                                        backdropUrl = item.backdropUrl,
                                        year = item.year,
                                        rating = item.rating,
                                        imdbId = item.mediaId.removePrefix("imdb_").takeIf { item.mediaId.startsWith("imdb_") },
                                        anilistId = item.mediaId.removePrefix("anilist_").toIntOrNull()
                                    )
                                )
                            },
                            onRemove = { onRemoveWatchlistItem(item.id) }
                        )
                    }
                }
            }
        }
    }

    if (showNewCollectionDialog) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showNewCollectionDialog = false },
            title = { Text("New collection", fontWeight = FontWeight.Bold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Collection name") },
                    placeholder = { Text("e.g., Weekend binge, With family") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) {
                            onCreateCollection(name.trim())
                            selectedFilter = name.trim()
                            showNewCollectionDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent)
                ) {
                    Text("Create", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showNewCollectionDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun LibraryPosterItem(
    item: WatchlistItemDoc,
    onClick: () -> Unit,
    onRemove: () -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag("library_item_${item.id}")
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.67f)
                .clip(RoundedCornerShape(14.dp))
                .background(ObsidianSurface)
        ) {
            AsyncImage(
                model = item.posterUrl.ifBlank { item.backdropUrl },
                contentDescription = item.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.65f))
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove ${item.title}",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = item.title,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onBackground,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
