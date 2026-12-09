package com.example.ui.hub

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.annotation.ExperimentalCoilApi
import coil.imageLoader
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.core.data.local.CorinPreferences
import com.example.core.model.MediaSourceDoc
import com.example.core.model.SourceType
import com.example.core.model.UserProfileDoc
import com.example.core.sources.PreferredAudioOption
import com.example.core.sources.ResolutionOrder
import com.example.ui.profiles.ProfileAvatarTile
import com.example.ui.theme.CorinAccentPreset

/**
 * Decluttered Settings Hub wired directly to the full-screen Extensions Hub,
 * Preferred Audio + Unrestricted Resolution Priority (High to Low / Low to High, up to 4K / 8K) Player settings,
 * Local SAF Media, Appearance Accent Picker, and Cloud Sync.
 */
@OptIn(ExperimentalCoilApi::class, ExperimentalLayoutApi::class)
@Composable
fun HubScreen(
    isGuestMode: Boolean,
    userEmail: String?,
    activeProfile: UserProfileDoc?,
    preferences: CorinPreferences,
    sources: List<MediaSourceDoc>,
    downloadsCount: Int,
    onOpenProfiles: () -> Unit,
    onUpgradeGuestToGoogle: () -> Unit,
    onSignOut: () -> Unit,
    onOpenExtensions: (ExtensionCategoryTab) -> Unit,
    onOpenLocalVideoPicker: () -> Unit,
    onOpenLocalAudioPicker: () -> Unit,
    onImportLocalM3u: () -> Unit,
    onOpenFreeCountries: () -> Unit,
    onOpenLiveTv: () -> Unit,
    onOpenDownloads: () -> Unit,
    onClearAllWatchProgress: () -> Unit,
    onSetDarkTheme: (Boolean) -> Unit,
    onSetAccentPreset: (String) -> Unit,
    onSetLiveTvSpace: (Boolean) -> Unit,
    onSetAutoNext: (Boolean) -> Unit,
    onSetAutoSkipIntro: (Boolean) -> Unit,
    onSetSubtitleScale: (Float) -> Unit,
    onSetPreferredAudio: (String) -> Unit,
    onSetResolutionOrder: (String) -> Unit,
    onExportBackupJson: () -> String
) {
    val context = LocalContext.current
    val accent = MaterialTheme.colorScheme.primary
    val onAccent = MaterialTheme.colorScheme.onPrimary

    var showLocalMediaDialog by remember { mutableStateOf(false) }
    var showPlayerSettingsDialog by remember { mutableStateOf(false) }
    var showAppearanceDialog by remember { mutableStateOf(false) }
    var showHistoryDialog by remember { mutableStateOf(false) }
    var showSyncDialog by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }

    val stremioCount = remember(sources) {
        sources.count { SourceType.fromRaw(it.sourceType) == SourceType.STREMIO_ADDON }
    }
    val iptvCount = remember(sources) {
        sources.count {
            SourceType.fromRaw(it.sourceType) in setOf(SourceType.IPTV_M3U, SourceType.XTREAM_CODES)
        }
    }
    val serverCount = remember(sources) {
        sources.count {
            SourceType.fromRaw(it.sourceType) in setOf(SourceType.JELLYFIN, SourceType.PLEX, SourceType.WEBDAV)
        }
    }
    val radioCount = remember(sources) {
        sources.count { SourceType.fromRaw(it.sourceType) == SourceType.RADIO_RSS }
    }

    var cacheBytes by remember {
        mutableLongStateOf(context.imageLoader.diskCache?.size ?: 0L)
    }
    val cacheMbLabel = String.format("%.1f MB", cacheBytes / (1024.0 * 1024.0))
    val accentDisplay = CorinAccentPreset.fromKey(preferences.accentPreset).displayName
    val audioOption = PreferredAudioOption.fromCode(preferences.preferredAudioLanguage)
    val resOrder = ResolutionOrder.fromKey(preferences.resolutionOrder)

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 132.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        item {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.ExtraBold,
                color = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp)
            )
        }

        // GROUP 1: Profile & Cloud Sync
        item {
            SettingsGroupSection(title = "Profile") {
                SettingsGroupedRow(
                    position = RowPosition.TOP,
                    leading = {
                        ProfileAvatarTile(
                            avatarKey = activeProfile?.avatarKey ?: "cyan_bot",
                            kidsMode = activeProfile?.kidsMode ?: false,
                            size = 42.dp,
                            cornerRadius = 12.dp
                        )
                    },
                    title = activeProfile?.name ?: "Me",
                    subtitle = "Profiles & kids mode",
                    onClick = onOpenProfiles,
                    testTag = "settings_profile_row"
                )
                SettingsGroupedRow(
                    position = RowPosition.BOTTOM,
                    icon = Icons.Rounded.Cloud,
                    iconTint = Color(0xFFF7C9B0),
                    iconBg = Color(0xFF34201A),
                    title = "Cloud sync",
                    subtitle = if (isGuestMode) {
                        "Local vault · Sign in with Google"
                    } else {
                        userEmail ?: "Synced with Google"
                    },
                    trailingStatus = if (isGuestMode) "Guest" else "On",
                    onClick = { showSyncDialog = true },
                    testTag = "settings_sync_row"
                )
            }
        }

        // GROUP 2: Extensions (Opens full-screen Extension Market!)
        item {
            SettingsGroupSection(title = "Extensions") {
                SettingsGroupedRow(
                    position = RowPosition.TOP,
                    icon = Icons.Rounded.Extension,
                    iconTint = Color(0xFFFF5268),
                    iconBg = Color(0xFF3D131B),
                    title = "Extension market",
                    subtitle = "Nuvio, CloudStream & Stremio sources",
                    trailingStatus = "${sources.size} added",
                    onClick = { onOpenExtensions(ExtensionCategoryTab.ALL) },
                    testTag = "settings_stremio_row"
                )
                if (preferences.liveTvSpaceEnabled) {
                    SettingsGroupedRow(
                        position = RowPosition.MIDDLE,
                        icon = Icons.Rounded.LiveTv,
                        iconTint = Color(0xFFE62E45),
                        iconBg = Color(0xFF38141A),
                        title = "Live TV playlists",
                        subtitle = "M3U & Xtream channel lists",
                        trailingStatus = "$iptvCount added",
                        onClick = { onOpenExtensions(ExtensionCategoryTab.IPTV_XTREAM) },
                        testTag = "settings_iptv_extensions_row"
                    )
                }
                SettingsGroupedRow(
                    position = RowPosition.BOTTOM,
                    icon = Icons.Rounded.FolderOpen,
                    iconTint = Color(0xFFE8A98A),
                    iconBg = Color(0xFF342119),
                    title = "Local files",
                    subtitle = "Play device videos & audio",
                    onClick = { showLocalMediaDialog = true },
                    testTag = "settings_localmedia_row"
                )
            }
        }

        // GROUP 3: Playback & Downloads
        item {
            SettingsGroupSection(title = "Playback") {
                SettingsGroupedRow(
                    position = RowPosition.TOP,
                    icon = Icons.Rounded.PlayArrow,
                    iconTint = Color(0xFFFF5268),
                    iconBg = Color(0xFF3D131B),
                    title = "Audio & quality",
                    subtitle = "${audioOption.shortChainLabel()} · ${resOrder.shortLabel}",
                    onClick = { showPlayerSettingsDialog = true },
                    testTag = "settings_player_row"
                )
                SettingsGroupedRow(
                    position = RowPosition.MIDDLE,
                    icon = Icons.Rounded.Download,
                    iconTint = Color(0xFFE8A98A),
                    iconBg = Color(0xFF342119),
                    title = "Downloads",
                    subtitle = "Offline videos & auto-cleanup",
                    trailingStatus = "$downloadsCount saved",
                    onClick = onOpenDownloads,
                    testTag = "settings_downloads_row"
                )
                SettingsGroupedRow(
                    position = RowPosition.MIDDLE,
                    icon = Icons.Rounded.LiveTv,
                    iconTint = Color(0xFFE62E45),
                    iconBg = Color(0xFF38141A),
                    title = "Live TV",
                    subtitle = if (preferences.liveTvSpaceEnabled) "Shown in navigation & Home" else "Hidden · Tap to turn on",
                    trailingToggle = preferences.liveTvSpaceEnabled,
                    onToggleChange = { onSetLiveTvSpace(it) },
                    onClick = { onSetLiveTvSpace(!preferences.liveTvSpaceEnabled) },
                    testTag = "settings_livetv_toggle_row"
                )
                if (preferences.liveTvSpaceEnabled) {
                    SettingsGroupedRow(
                        position = RowPosition.MIDDLE,
                        icon = Icons.Rounded.LiveTv,
                        iconTint = Color(0xFFE62E45),
                        iconBg = Color(0xFF38141A),
                        title = "Free Live TV countries",
                        subtitle = "Public channels by country",
                        onClick = onOpenFreeCountries,
                        testTag = "settings_livetv_row"
                    )
                }
                SettingsGroupedRow(
                    position = RowPosition.BOTTOM,
                    icon = Icons.Rounded.History,
                    iconTint = Color(0xFFF7C9B0),
                    iconBg = Color(0xFF33201A),
                    title = "Watch history",
                    subtitle = "Manage continue watching",
                    onClick = { showHistoryDialog = true },
                    testTag = "settings_history_row"
                )
            }
        }

        // GROUP 4: App
        item {
            SettingsGroupSection(title = "App") {
                SettingsGroupedRow(
                    position = RowPosition.TOP,
                    icon = Icons.Rounded.Palette,
                    iconTint = Color(0xFFFF5268),
                    iconBg = Color(0xFF3D131B),
                    title = "Appearance",
                    subtitle = "Theme & accent color",
                    trailingStatus = "${if (preferences.darkTheme) "Dark" else "Light"} · $accentDisplay",
                    onClick = { showAppearanceDialog = true },
                    testTag = "settings_appearance_row"
                )
                SettingsGroupedRow(
                    position = RowPosition.MIDDLE,
                    icon = Icons.Rounded.Image,
                    iconTint = Color(0xFFE8A98A),
                    iconBg = Color(0xFF342119),
                    title = "Image cache",
                    subtitle = "Tap to clear cached artwork",
                    trailingStatus = cacheMbLabel,
                    trailingActionIcon = Icons.Rounded.DeleteOutline,
                    onClick = {
                        context.imageLoader.memoryCache?.clear()
                        context.imageLoader.diskCache?.clear()
                        cacheBytes = 0L
                    },
                    testTag = "settings_cache_row"
                )
                SettingsGroupedRow(
                    position = RowPosition.BOTTOM,
                    icon = Icons.Rounded.Backup,
                    iconTint = Color(0xFFF7C9B0),
                    iconBg = Color(0xFF33201A),
                    title = "Backup & export",
                    subtitle = "Export sources & preferences",
                    onClick = {
                        val json = onExportBackupJson()
                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                            type = "application/json"
                            putExtra(Intent.EXTRA_SUBJECT, "CorinTv Backup")
                            putExtra(Intent.EXTRA_TEXT, json)
                        }
                        context.startActivity(Intent.createChooser(sendIntent, "Export CorinTv Backup"))
                    },
                    testTag = "settings_backup_row"
                )
            }
        }

        // GROUP 5: About
        item {
            SettingsGroupSection(title = "About") {
                SettingsGroupedRow(
                    position = RowPosition.SINGLE,
                    icon = Icons.Rounded.Info,
                    iconTint = Color(0xFFE8A98A),
                    iconBg = Color(0xFF2D1E1B),
                    title = "CorinTv",
                    subtitle = "Version 1.0 · Minimal Cinema",
                    onClick = { showAboutDialog = true },
                    testTag = "settings_about_row"
                )
            }
        }
    }

    // 1. Local Media & Music Picker Dialog (zero-permission SAF)
    if (showLocalMediaDialog) {
        AlertDialog(
            onDismissRequest = { showLocalMediaDialog = false },
            title = { Text("Local media & music", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Surface(
                        onClick = {
                            showLocalMediaDialog = false
                            onOpenLocalVideoPicker()
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.VideoFile, contentDescription = null, tint = accent)
                            Column {
                                Text("Play local video", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                                Text("MP4, MKV, WebM via system picker", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Surface(
                        onClick = {
                            showLocalMediaDialog = false
                            onOpenLocalAudioPicker()
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.MusicNote, contentDescription = null, tint = Color(0xFFF5B73B))
                            Column {
                                Text("Play local music / audio", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                                Text("MP3, FLAC, M4A in audio-only mode", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                    Surface(
                        onClick = {
                            showLocalMediaDialog = false
                            onImportLocalM3u()
                        },
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Rounded.LiveTv, contentDescription = null, tint = Color(0xFFEF5350))
                            Column {
                                Text("Import channel list", color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                                Text("Open a saved TV playlist file from your device", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showLocalMediaDialog = false }) { Text("Close") } }
        )
    }

    // 2. Player, Preferred Audio & Video Quality Dialog
    if (showPlayerSettingsDialog) {
        AlertDialog(
            onDismissRequest = { showPlayerSettingsDialog = false },
            title = { Text("Player, Audio & Quality", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Preferred video quality",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Choose whether to pick the sharpest picture or save mobile data first.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            ResolutionOrder.entries.forEach { order ->
                                val selected = order == resOrder
                                Surface(
                                    onClick = { onSetResolutionOrder(order.key) },
                                    shape = RoundedCornerShape(12.dp),
                                    color = if (selected) accent else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("settings_res_${order.key}")
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally
                                    ) {
                                        Text(
                                            text = order.shortLabel,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.ExtraBold,
                                            color = if (selected) onAccent else MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = if (order == ResolutionOrder.HIGH_TO_LOW) "Best picture first" else "Data saver first",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (selected) onAccent.copy(alpha = 0.85f) else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // Preferred Audio Language chips (Sequence: Preferred Audio > English > Original)
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Preferred audio sequence",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Active fallback sequence: ${audioOption.shortChainLabel()}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = accent
                        )
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            PreferredAudioOption.entries.forEach { option ->
                                val selected = option == audioOption
                                Surface(
                                    onClick = { onSetPreferredAudio(option.code) },
                                    shape = RoundedCornerShape(50),
                                    color = if (selected) accent else MaterialTheme.colorScheme.surfaceVariant,
                                    modifier = Modifier.testTag("settings_audio_${option.code}")
                                ) {
                                    Text(
                                        text = option.label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.Medium,
                                        color = if (selected) onAccent else MaterialTheme.colorScheme.onSurface,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }

                    SettingToggleLine(
                        "Auto-next episode",
                        "Countdown to next episode automatically",
                        preferences.autoNextEpisode,
                        onSetAutoNext
                    )
                    SettingToggleLine(
                        "Auto-skip anime intros",
                        "Use AniSkip timestamps automatically",
                        preferences.autoSkipIntro,
                        onSetAutoSkipIntro
                    )
                    Column {
                        Text(
                            text = "Subtitle size: ${(preferences.subtitleFontScale * 100).toInt()}%",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Slider(
                            value = preferences.subtitleFontScale,
                            onValueChange = onSetSubtitleScale,
                            valueRange = 0.75f..1.6f
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showPlayerSettingsDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent)
                ) {
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // 3. Appearance & Accent Color Picker Dialog
    if (showAppearanceDialog) {
        AlertDialog(
            onDismissRequest = { showAppearanceDialog = false },
            title = { Text("Appearance", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    SettingToggleLine("Dark cinema mode", "Deep obsidian canvas for OLED clarity", preferences.darkTheme, onSetDarkTheme)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Accent colour", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            CorinAccentPreset.entries.forEach { preset ->
                                val selected = preferences.accentPreset.equals(preset.key, ignoreCase = true)
                                Column(
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    modifier = Modifier
                                        .clickable { onSetAccentPreset(preset.key) }
                                        .testTag("accent_swatch_${preset.key}")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(42.dp)
                                            .clip(CircleShape)
                                            .background(preset.darkPrimary)
                                            .border(
                                                width = if (selected) 3.dp else 0.dp,
                                                color = Color.White,
                                                shape = CircleShape
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (selected) {
                                            Icon(
                                                imageVector = Icons.Rounded.Check,
                                                contentDescription = preset.displayName,
                                                tint = preset.onDarkPrimary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Text(
                                        text = preset.displayName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = { showAppearanceDialog = false },
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent)
                ) {
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            }
        )
    }

    // 4. Watching & History Dialog
    if (showHistoryDialog) {
        AlertDialog(
            onDismissRequest = { showHistoryDialog = false },
            title = { Text("Watching and history", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    SettingToggleLine(
                        "Live TV strip on Home",
                        "Show square channel strip directly on Home",
                        preferences.liveTvSpaceEnabled,
                        onSetLiveTvSpace
                    )
                    OutlinedButton(
                        onClick = {
                            onClearAllWatchProgress()
                            showHistoryDialog = false
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Clear Keep Watching History")
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showHistoryDialog = false }) { Text("Done") } }
        )
    }

    // 5. Sync & Account Dialog
    if (showSyncDialog) {
        AlertDialog(
            onDismissRequest = { showSyncDialog = false },
            title = { Text("Cloud Sync & Account", fontWeight = FontWeight.Bold) },
            text = {
                Text(
                    if (isGuestMode) {
                        "You are using Guest Mode (saved privately on this device). Sign in with Google anytime to sync your profiles, library, progress, and extensions across all devices."
                    } else {
                        "Signed in as ${userEmail ?: "Google Account"}. Your profiles, library, progress, and Stremio/IPTV/Media Server extensions sync in real time."
                    },
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                if (isGuestMode) {
                    Button(
                        onClick = {
                            showSyncDialog = false
                            onUpgradeGuestToGoogle()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = onAccent)
                    ) {
                        Text("Sign in with Google", fontWeight = FontWeight.Bold)
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            showSyncDialog = false
                            onSignOut()
                        }
                    ) {
                        Text("Sign out")
                    }
                }
            },
            dismissButton = { TextButton(onClick = { showSyncDialog = false }) { Text("Close") } }
        )
    }

    // 6. Minimal About Dialog
    if (showAboutDialog) {
        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.corintv_crimson_icon_1796791251208),
                        contentDescription = "CorinTv",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(11.dp))
                    )
                    Column {
                        Text("CorinTv", fontWeight = FontWeight.ExtraBold)
                        Text(
                            "Version 1.0",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "A clean, cozy home for your movies, web series, live TV, and personal videos.",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    Text(
                        "Active sources: ${sources.count { it.enabled }} turned on (${sources.size} added)",
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) {
                    Text("Close", fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

private enum class RowPosition { TOP, MIDDLE, BOTTOM, SINGLE }

@Composable
private fun SettingsGroupSection(
    title: String,
    content: @Composable () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 6.dp, bottom = 6.dp)
        )
        content()
    }
}

@Composable
private fun SettingsGroupedRow(
    position: RowPosition,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    testTag: String,
    icon: ImageVector? = null,
    iconTint: Color = Color.White,
    iconBg: Color = Color(0xFF23262F),
    leading: (@Composable () -> Unit)? = null,
    trailingStatus: String? = null,
    trailingActionIcon: ImageVector? = null,
    trailingToggle: Boolean? = null,
    onToggleChange: ((Boolean) -> Unit)? = null
) {
    val shape = when (position) {
        RowPosition.TOP -> RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
        RowPosition.MIDDLE -> RoundedCornerShape(4.dp)
        RowPosition.BOTTOM -> RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 20.dp, bottomEnd = 20.dp)
        RowPosition.SINGLE -> RoundedCornerShape(20.dp)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .testTag(testTag),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        if (leading != null) {
            leading()
        } else if (icon != null) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(iconBg),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = title,
                    tint = iconTint,
                    modifier = Modifier.size(21.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (trailingToggle != null && onToggleChange != null) {
            Switch(
                checked = trailingToggle,
                onCheckedChange = onToggleChange
            )
        } else {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (!trailingStatus.isNullOrBlank()) {
                    Text(
                        text = trailingStatus,
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                Icon(
                    imageVector = trailingActionIcon ?: Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
private fun SettingToggleLine(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
