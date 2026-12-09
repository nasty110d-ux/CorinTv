package com.example.ui.hub

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MonitorHeart
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.model.MediaSourceDoc
import com.example.core.model.SourceType
import com.example.core.sources.ExtensionMarketEngine
import com.example.core.sources.ExtensionMarketSnapshot
import com.example.core.sources.MarketEngineType
import com.example.core.sources.MarketExtensionItem
import com.example.core.sources.MarketRepoInfo
import com.example.core.sources.ProviderRuntimeHealth
import com.example.core.sources.ReadOnlyRepoSummary
import com.example.core.sources.SmartLinkClassifier

enum class ExtensionCategoryTab(val label: String) {
    ALL("All"),
    STREMIO("Stremio"),
    IPTV_XTREAM("IPTV & Xtream"),
    MEDIA_SERVERS("Media Servers"),
    MUSIC_RADIO("Music & Radio"),
    LISTS_REPOS("Lists & Repos")
}

private enum class MarketSectionTab(val label: String) {
    DISCOVER("Discover"),
    REPOS("Repos"),
    INSTALLED("Installed")
}

/**
 * Unified CorinTv Extension Market supporting CloudStream, Nuvio, Stremio, IPTV, Radio, and Media Servers:
 * - Compact header: CORINTV kicker, Extension market title, live extension & repository count, Search / Filter / + Add
 * - Segmented pill switcher: Discover | Repos | Installed
 * - Discover: Official CorinTv All-in-One toggle card + ranked extensions aggregated across repos with 1-tap Install
 * - Repos: CloudStream & Nuvio repository list with extension counts, inspect, ping, auto-update toggle
 * - Installed: Active extensions & providers with live health probe, enable switches, and remove
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExtensionsHubScreen(
    sources: List<MediaSourceDoc>,
    marketSnapshot: ExtensionMarketSnapshot = ExtensionMarketSnapshot(),
    isLoadingMarket: Boolean = false,
    sourceHealthMap: Map<String, Pair<Boolean, Long>>,
    isCheckingHealth: Boolean,
    autoUpdateExtensions: Boolean,
    allowLegacyHttpSources: Boolean = false,
    pausedProviders: List<ProviderRuntimeHealth> = emptyList(),
    inspectedRepo: Pair<MediaSourceDoc, ReadOnlyRepoSummary?>? = null,
    isInspectingRepo: Boolean = false,
    initialTab: ExtensionCategoryTab = ExtensionCategoryTab.ALL,
    onToggleOfficialAllInOne: () -> Unit = {},
    onInstallMarketExtension: (MarketExtensionItem) -> Unit = {},
    onUninstallMarketExtension: (MarketExtensionItem) -> Unit = {},
    onInstallAllSubProviders: (List<MarketExtensionItem>) -> Unit = {},
    onUninstallAllSubProviders: (List<MarketExtensionItem>) -> Unit = {},
    onImportSmartLink: (url: String, customName: String) -> Unit,
    onToggleSource: (String, Boolean) -> Unit,
    onEnableAllSources: () -> Unit = {},
    onDisableAllSources: () -> Unit = {},
    onDeleteSource: (String) -> Unit,
    onInspectRepo: (MediaSourceDoc) -> Unit = {},
    onDismissInspectedRepo: () -> Unit = {},
    onProbeSourceHealth: (MediaSourceDoc) -> Unit,
    onProbeAllHealth: () -> Unit,
    onCheckForUpdates: () -> Unit,
    onSetAutoUpdateExtensions: (Boolean) -> Unit,
    onSetAllowLegacyHttpSources: (Boolean) -> Unit = {},
    onResetPausedProviders: () -> Unit = {},
    onOpenFreeCountries: () -> Unit,
    onOpenLocalVideoPicker: () -> Unit,
    onOpenLocalAudioPicker: () -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val accent = MaterialTheme.colorScheme.primary
    val initialMarketTab = remember(initialTab) {
        when (initialTab) {
            ExtensionCategoryTab.LISTS_REPOS -> MarketSectionTab.REPOS
            ExtensionCategoryTab.MEDIA_SERVERS -> MarketSectionTab.INSTALLED
            else -> MarketSectionTab.DISCOVER
        }
    }

    var activeSection by remember(initialTab) { mutableStateOf(initialMarketTab) }
    var searchVisible by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var selectedEngineFilter by remember(initialTab) {
        mutableStateOf<MarketEngineType?>(
            when (initialTab) {
                ExtensionCategoryTab.IPTV_XTREAM -> MarketEngineType.IPTV
                ExtensionCategoryTab.MUSIC_RADIO -> MarketEngineType.RADIO
                else -> null
            }
        )
    }
    var selectedCategoryFilter by remember { mutableStateOf<String?>(null) }
    var selectedLanguageFilter by remember { mutableStateOf<String?>(null) }
    var workingOnlyFilter by remember { mutableStateOf(false) }

    var showFilterDialog by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var showAdvancedSettings by remember { mutableStateOf(false) }
    var selectedDetailExt by remember { mutableStateOf<MarketExtensionItem?>(null) }

    val isOfficialEnabled = remember(sources) {
        sources.any {
            it.enabled && (
                it.id == ExtensionMarketEngine.OFFICIAL_ALL_IN_ONE_ID ||
                    it.url.equals(ExtensionMarketEngine.OFFICIAL_ALL_IN_ONE_URL, ignoreCase = true)
                )
        }
    }

    val repoSources = remember(sources) {
        sources.filter { ExtensionMarketEngine.isParentRepo(it) }
    }
    val installedEntries = remember(sources) {
        sources.filterNot { ExtensionMarketEngine.isParentRepo(it) }
    }

    val displayedRepos = remember(repoSources, marketSnapshot.repos) {
        val byId = marketSnapshot.repos.associateBy { it.sourceId }
        repoSources.map { src ->
            byId[src.id] ?: MarketRepoInfo(
                sourceId = src.id,
                name = src.name,
                engine = if (src.url.contains("nuvio", true) || src.name.contains("nuvio", true)) {
                    MarketEngineType.NUVIO
                } else {
                    MarketEngineType.CLOUDSTREAM
                },
                url = src.url,
                description = src.description,
                extensionCount = 0,
                enabled = src.enabled
            )
        }
    }

    val hasActiveFilter = selectedEngineFilter != null ||
        selectedCategoryFilter != null ||
        selectedLanguageFilter != null ||
        workingOnlyFilter

    val filteredDiscover = remember(
        marketSnapshot.extensions,
        searchQuery,
        selectedEngineFilter,
        selectedCategoryFilter,
        selectedLanguageFilter,
        workingOnlyFilter
    ) {
        val q = searchQuery.trim().lowercase()
        marketSnapshot.extensions.filter { ext ->
            val matchQuery = q.isBlank() ||
                ext.name.lowercase().contains(q) ||
                ext.description.lowercase().contains(q) ||
                ext.repoName.lowercase().contains(q) ||
                ext.engine.label.lowercase().contains(q) ||
                ext.categories.any { it.lowercase().contains(q) }
            val matchEngine = selectedEngineFilter == null || ext.engine == selectedEngineFilter
            val matchCat = selectedCategoryFilter == null ||
                ext.categories.any { it.equals(selectedCategoryFilter, ignoreCase = true) }
            val matchLang = selectedLanguageFilter == null ||
                ext.languageCode.equals(selectedLanguageFilter, ignoreCase = true)
            val matchWorking = !workingOnlyFilter || ext.statusLabel == "Working"
            matchQuery && matchEngine && matchCat && matchLang && matchWorking
        }
    }

    val filteredInstalled = remember(installedEntries, searchQuery) {
        val q = searchQuery.trim().lowercase()
        if (q.isBlank()) installedEntries
        else installedEntries.filter {
            it.name.lowercase().contains(q) || it.description.lowercase().contains(q)
        }
    }

    val totalExtCount = marketSnapshot.extensions.size
    val totalRepoCount = displayedRepos.size + 1 // +1 for built-in Official/Open directory

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        // 1. Top Header matching reference: Back | CORINTV / Extension market / stats | Search / Filter / +
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier.testTag("extensions_back_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }

            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp)
            ) {
                Text(
                    text = "CORINTV",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MarketGold,
                    letterSpacing = 1.4.sp
                )
                Text(
                    text = "Extension market",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "$totalExtCount extensions · $totalRepoCount ${if (totalRepoCount == 1) "repository" else "repositories"}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box {
                IconButton(
                    onClick = { showFilterDialog = true },
                    modifier = Modifier.testTag("market_filter_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Filter extensions",
                        tint = if (hasActiveFilter) MarketGold else MaterialTheme.colorScheme.onBackground
                    )
                }
                if (hasActiveFilter) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(top = 10.dp, end = 10.dp)
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(MarketGold)
                    )
                }
            }

            IconButton(
                onClick = { showAddDialog = true },
                modifier = Modifier.testTag("market_add_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "Add repository or extension",
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
        }

        // Always-visible clean Search Pill
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
                .height(44.dp)
                .clip(RoundedCornerShape(50))
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.16f), RoundedCornerShape(50))
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Box(modifier = Modifier.weight(1f)) {
                    if (searchQuery.isEmpty()) {
                        Text(
                            text = "Search providers, repos, or languages…",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        singleLine = true,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        cursorBrush = SolidColor(MarketGold),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("market_search_input")
                    )
                }
                if (searchQuery.isNotEmpty()) {
                    IconButton(
                        onClick = { searchQuery = "" },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear search",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(6.dp))

        // 2. Segmented 3-Tab Pill Bar: Discover | Repos | Installed
        Surface(
            shape = RoundedCornerShape(50),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(44.dp)
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.14f), RoundedCornerShape(50))
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                MarketSectionTab.entries.forEach { tab ->
                    val selected = activeSection == tab
                    val label = when (tab) {
                        MarketSectionTab.DISCOVER -> tab.label
                        MarketSectionTab.REPOS -> if (displayedRepos.isNotEmpty()) "Repos (${displayedRepos.size})" else tab.label
                        MarketSectionTab.INSTALLED -> if (installedEntries.isNotEmpty()) "Installed (${installedEntries.size})" else tab.label
                    }
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxSize()
                            .clip(RoundedCornerShape(50))
                            .background(if (selected) MarketGold else Color.Transparent)
                            .clickable { activeSection = tab }
                            .testTag("market_tab_${tab.name.lowercase()}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                            color = if (selected) MarketOnGold else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        // 3. Animated Section Content
        AnimatedContent(
            targetState = activeSection,
            transitionSpec = { fadeIn() togetherWith fadeOut() },
            label = "market_section_switch",
            modifier = Modifier.weight(1f)
        ) { section ->
            when (section) {
                MarketSectionTab.DISCOVER -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        // Quick Engine Filter Strip (All, CloudStream, Nuvio, Stremio)
                        item(key = "discover_engine_strip") {
                            val coreEngines = listOf(
                                MarketEngineType.CLOUDSTREAM,
                                MarketEngineType.NUVIO,
                                MarketEngineType.STREMIO
                            )
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                contentPadding = PaddingValues(vertical = 2.dp)
                            ) {
                                item {
                                    EngineFilterChip(
                                        label = "All",
                                        selected = selectedEngineFilter == null,
                                        onClick = { selectedEngineFilter = null }
                                    )
                                }
                                items(coreEngines) { eng ->
                                    EngineFilterChip(
                                        label = eng.label,
                                        selected = selectedEngineFilter == eng,
                                        onClick = {
                                            selectedEngineFilter = if (selectedEngineFilter == eng) null else eng
                                        }
                                    )
                                }
                            }
                        }

                        if (isLoadingMarket) {
                            item(key = "discover_loading") {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    CircularProgressIndicator(
                                        color = MarketGold,
                                        strokeWidth = 2.dp,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Refreshing extension directory…",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        val hasNuvioRepo = displayedRepos.any { it.engine == MarketEngineType.NUVIO }
                        val hasCloudStreamRepo = displayedRepos.any { it.engine == MarketEngineType.CLOUDSTREAM }
                        if (!hasNuvioRepo || !hasCloudStreamRepo) {
                            item(key = "discover_quick_nuvio_pack") {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .border(1.dp, MarketGold.copy(alpha = 0.24f), RoundedCornerShape(16.dp))
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 16.dp, vertical = 14.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Text(
                                            text = "Quick directories",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Add NuvioPlugin or CloudStreamRepo in one tap, or paste any custom link.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        FlowRow(
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                            verticalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            if (!hasNuvioRepo) {
                                                Button(
                                                    onClick = {
                                                        onImportSmartLink(
                                                            "https://nuvioplugin.com/",
                                                            "NuvioPlugin Directory"
                                                        )
                                                    },
                                                    shape = RoundedCornerShape(50),
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = MarketGold,
                                                        contentColor = MarketOnGold
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("nuvioplugin.com", fontWeight = FontWeight.ExtraBold)
                                                }
                                            }
                                            if (!hasCloudStreamRepo) {
                                                Button(
                                                    onClick = {
                                                        onImportSmartLink(
                                                            "https://cloudstreamrepo.com/",
                                                            "CloudStreamRepo Directory"
                                                        )
                                                    },
                                                    shape = RoundedCornerShape(50),
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                                                        contentColor = MaterialTheme.colorScheme.onSurface
                                                    ),
                                                    contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp)
                                                ) {
                                                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(15.dp))
                                                    Spacer(modifier = Modifier.width(4.dp))
                                                    Text("cloudstreamrepo.com", fontWeight = FontWeight.Bold)
                                                }
                                            }
                                            TextButton(onClick = { showAddDialog = true }) {
                                                Text("Paste link", fontWeight = FontWeight.Bold, color = MarketGold)
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        if (filteredDiscover.isEmpty()) {
                            item(key = "discover_empty") {
                                Surface(
                                    shape = RoundedCornerShape(18.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(22.dp),
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        verticalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Text(
                                            text = "No matching extensions",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Clear filters or add a CloudStream, Nuvio, or Stremio repository using the + button.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                        if (hasActiveFilter || searchQuery.isNotBlank()) {
                                            TextButton(
                                                onClick = {
                                                    selectedEngineFilter = null
                                                    selectedCategoryFilter = null
                                                    selectedLanguageFilter = null
                                                    workingOnlyFilter = false
                                                    searchQuery = ""
                                                }
                                            ) {
                                                Text("Reset filters", fontWeight = FontWeight.Bold)
                                            }
                                        }
                                    }
                                }
                            }
                        } else {
                            itemsIndexed(
                                items = filteredDiscover,
                                key = { _, ext -> ext.id }
                            ) { index, ext ->
                                val isInstalled = installedEntries.any {
                                    ExtensionMarketEngine.matchesMarketItem(it, ext)
                                }
                                RankedMarketExtensionCard(
                                    rank = index + 1,
                                    item = ext,
                                    isInstalled = isInstalled,
                                    onInstallClick = { onInstallMarketExtension(ext) },
                                    onUninstallClick = { onUninstallMarketExtension(ext) },
                                    onCardClick = { selectedDetailExt = ext }
                                )
                            }
                        }
                    }
                }

                MarketSectionTab.REPOS -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item(key = "repos_toolbar") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "Repositories",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(
                                        onClick = onCheckForUpdates,
                                        shape = RoundedCornerShape(50),
                                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        modifier = Modifier
                                            .height(38.dp)
                                            .testTag("extensions_check_updates_button")
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Refresh,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurface,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = "Refresh",
                                                style = MaterialTheme.typography.labelLarge,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                        }
                                    }
                                    Button(
                                        onClick = { showAddDialog = true },
                                        shape = RoundedCornerShape(50),
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = MarketGold,
                                            contentColor = MarketOnGold
                                        ),
                                        contentPadding = PaddingValues(horizontal = 14.dp),
                                        modifier = Modifier.height(38.dp)
                                    ) {
                                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Add repo", fontWeight = FontWeight.ExtraBold)
                                    }
                                }
                            }
                        }

                        if (displayedRepos.isEmpty()) {
                            item(key = "repos_empty") {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(22.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "No CloudStream or Nuvio repositories yet",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Tap Add repo to paste a CloudStream or Nuvio link. Its extensions will appear and rank in Discover.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            items(displayedRepos, key = { it.sourceId }) { repo ->
                                val src = repoSources.firstOrNull { it.id == repo.sourceId }
                                val installedFromRepo = installedEntries.count {
                                    it.url.startsWith("${repo.url}#", ignoreCase = true)
                                }
                                MarketRepoCard(
                                    repo = repo,
                                    installedCountFromRepo = installedFromRepo,
                                    health = sourceHealthMap[repo.sourceId],
                                    accent = accent,
                                    onInspect = { src?.let(onInspectRepo) },
                                    onProbe = { src?.let(onProbeSourceHealth) },
                                    onToggle = { onToggleSource(repo.sourceId, it) },
                                    onDelete = { onDeleteSource(repo.sourceId) }
                                )
                            }
                        }

                        item(key = "repos_auto_update") {
                            Surface(
                                onClick = { onSetAutoUpdateExtensions(!autoUpdateExtensions) },
                                shape = RoundedCornerShape(20.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("extensions_auto_update_card")
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 18.dp, vertical = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = "Update extensions automatically",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Refresh repository catalogs when the app starts",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Text(
                                        text = if (autoUpdateExtensions) "On" else "Off",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = if (autoUpdateExtensions) MarketGold else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }

                MarketSectionTab.INSTALLED -> {
                    val enabledCount = installedEntries.count { it.enabled }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 36.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        item(key = "installed_toolbar") {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(
                                        text = "Providers (${filteredInstalled.size})",
                                        style = MaterialTheme.typography.titleLarge,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.onBackground
                                    )
                                    Text(
                                        text = "$enabledCount active",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (installedEntries.isNotEmpty()) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        OutlinedButton(
                                            onClick = onEnableAllSources,
                                            enabled = enabledCount < installedEntries.size,
                                            shape = RoundedCornerShape(50),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("ext_enable_all_btn")
                                        ) {
                                            Text("Enable All", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        }
                                        OutlinedButton(
                                            onClick = onDisableAllSources,
                                            enabled = enabledCount > 0,
                                            shape = RoundedCornerShape(50),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                            modifier = Modifier
                                                .weight(1f)
                                                .testTag("ext_disable_all_btn")
                                        ) {
                                            Text("Disable All", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }

                        if (filteredInstalled.isEmpty()) {
                            item(key = "installed_empty") {
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        modifier = Modifier.padding(22.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = "No providers installed yet",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = "Turn on CorinTv Built-In in Discover, install from Repos, or tap + to add your own link.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        } else {
                            items(filteredInstalled, key = { it.id }) { src ->
                                InstalledSourceCard(
                                    source = src,
                                    health = sourceHealthMap[src.id],
                                    accent = accent,
                                    onInspect = { onInspectRepo(src) },
                                    onProbe = { onProbeSourceHealth(src) },
                                    onToggle = { onToggleSource(src.id, it) },
                                    onDelete = { onDeleteSource(src.id) }
                                )
                            }
                        }

                        // Optional expandable Advanced settings section separated from everyday switches
                        item(key = "installed_advanced_settings") {
                            Surface(
                                shape = RoundedCornerShape(16.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.12f), RoundedCornerShape(16.dp))
                            ) {
                                Column(modifier = Modifier.fillMaxWidth()) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { showAdvancedSettings = !showAdvancedSettings }
                                            .padding(horizontal = 14.dp, vertical = 12.dp)
                                            .testTag("ext_advanced_toggle"),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = "Advanced settings",
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Icon(
                                            imageVector = if (showAdvancedSettings) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                            contentDescription = if (showAdvancedSettings) "Collapse advanced settings" else "Expand advanced settings",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    AnimatedVisibility(visible = showAdvancedSettings) {
                                        Column(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(start = 14.dp, end = 14.dp, bottom = 14.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.12f))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                OutlinedButton(
                                                    onClick = onProbeAllHealth,
                                                    enabled = !isCheckingHealth,
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("ext_health_check_btn")
                                                ) {
                                                    Icon(Icons.Rounded.MonitorHeart, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text(if (isCheckingHealth) "Checking…" else "Health check", style = MaterialTheme.typography.labelMedium)
                                                }
                                                OutlinedButton(
                                                    onClick = onCheckForUpdates,
                                                    shape = RoundedCornerShape(12.dp),
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .testTag("ext_refresh_cache_btn")
                                                ) {
                                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                                    Spacer(modifier = Modifier.width(6.dp))
                                                    Text("Refresh cache", style = MaterialTheme.typography.labelMedium)
                                                }
                                            }
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                                    Text(
                                                        text = "Auto-refresh repositories",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        text = "Sync repository manifests on app launch",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Switch(
                                                    checked = autoUpdateExtensions,
                                                    onCheckedChange = onSetAutoUpdateExtensions
                                                )
                                            }
                                            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.10f))
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                                    Text(
                                                        text = "Allow legacy HTTP sources",
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        fontWeight = FontWeight.SemiBold,
                                                        color = MaterialTheme.colorScheme.onSurface
                                                    )
                                                    Text(
                                                        text = "HTTPS is used by default. Turn on only for older HTTP streams or playlists.",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                                Switch(
                                                    checked = allowLegacyHttpSources,
                                                    onCheckedChange = onSetAllowLegacyHttpSources,
                                                    modifier = Modifier.testTag("ext_legacy_http_switch")
                                                )
                                            }
                                            if (pausedProviders.isNotEmpty()) {
                                                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.10f))
                                                Column(
                                                    modifier = Modifier.fillMaxWidth(),
                                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                                ) {
                                                    Text(
                                                        text = "Paused after repeated failures: ${pausedProviders.joinToString(", ") { it.providerName }}",
                                                        style = MaterialTheme.typography.labelSmall,
                                                        color = MaterialTheme.colorScheme.error
                                                    )
                                                    OutlinedButton(
                                                        onClick = onResetPausedProviders,
                                                        shape = RoundedCornerShape(12.dp),
                                                        modifier = Modifier
                                                            .fillMaxWidth()
                                                            .testTag("ext_reset_paused_btn")
                                                    ) {
                                                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                        Text("Retry paused providers", style = MaterialTheme.typography.labelMedium)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // Add Repository / Extension Modal (+ button)
    if (showAddDialog) {
        var inputUrl by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddDialog = false },
            title = { Text("Add repository or link", fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = "Paste a CloudStream, Nuvio, or Stremio link, a live TV channel list, or a short name like cinemeta.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = inputUrl,
                        onValueChange = { inputUrl = it },
                        singleLine = true,
                        label = { Text("Link or short name") },
                        placeholder = { Text("Paste link here…") },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("extensions_url_input")
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        QuickPresetChip(
                            label = "+ nuvioplugin.com",
                            icon = Icons.Rounded.Extension,
                            accent = MarketGold,
                            onClick = {
                                onImportSmartLink("https://nuvioplugin.com/", "NuvioPlugin Directory")
                                showAddDialog = false
                            }
                        )
                        QuickPresetChip(
                            label = "+ cloudstreamrepo.com",
                            icon = Icons.Rounded.Extension,
                            accent = MarketGold,
                            onClick = {
                                onImportSmartLink("https://cloudstreamrepo.com/", "CloudStreamRepo Directory")
                                showAddDialog = false
                            }
                        )
                        QuickPresetChip(
                            label = "+ Cinemeta",
                            icon = Icons.Rounded.Extension,
                            accent = MarketGold,
                            onClick = {
                                onImportSmartLink("cinemeta", "Cinemeta Catalog")
                                showAddDialog = false
                            }
                        )
                        QuickPresetChip(
                            label = "+ OpenSubtitles v3",
                            icon = Icons.Rounded.Extension,
                            accent = MarketGold,
                            onClick = {
                                onImportSmartLink("opensubtitles", "OpenSubtitles v3")
                                showAddDialog = false
                            }
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (inputUrl.isNotBlank()) {
                            onImportSmartLink(inputUrl, "")
                            showAddDialog = false
                        }
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MarketGold,
                        contentColor = MarketOnGold
                    ),
                    modifier = Modifier.testTag("extensions_add_button")
                ) {
                    Text("Add", fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddDialog = false }) { Text("Cancel") }
            }
        )
    }

    // Filter Dialog (Tune icon)
    if (showFilterDialog) {
        AlertDialog(
            onDismissRequest = { showFilterDialog = false },
            title = { Text("Filter market", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier
                        .heightIn(max = 380.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Text("Engine", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        EngineFilterChip("All", selectedEngineFilter == null) { selectedEngineFilter = null }
                        listOf(
                            MarketEngineType.CLOUDSTREAM,
                            MarketEngineType.NUVIO,
                            MarketEngineType.STREMIO
                        ).forEach { eng ->
                            EngineFilterChip(eng.label, selectedEngineFilter == eng) {
                                selectedEngineFilter = if (selectedEngineFilter == eng) null else eng
                            }
                        }
                    }

                    Text("Category", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        EngineFilterChip("All", selectedCategoryFilter == null) { selectedCategoryFilter = null }
                        listOf("Movies", "TV", "Anime", "Asian drama", "Subtitles").forEach { cat ->
                            EngineFilterChip(cat, selectedCategoryFilter == cat) {
                                selectedCategoryFilter = if (selectedCategoryFilter == cat) null else cat
                            }
                        }
                    }

                    Text("Language", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        EngineFilterChip("All", selectedLanguageFilter == null) { selectedLanguageFilter = null }
                        listOf("EN", "HI", "MULTI", "JA", "KO").forEach { lang ->
                            EngineFilterChip(lang, selectedLanguageFilter == lang) {
                                selectedLanguageFilter = if (selectedLanguageFilter == lang) null else lang
                            }
                        }
                    }

                    Text("Status", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        EngineFilterChip("All", !workingOnlyFilter) { workingOnlyFilter = false }
                        EngineFilterChip("Working only", workingOnlyFilter) { workingOnlyFilter = true }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showFilterDialog = false }) { Text("Apply", fontWeight = FontWeight.Bold) }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        selectedEngineFilter = null
                        selectedCategoryFilter = null
                        selectedLanguageFilter = null
                        workingOnlyFilter = false
                        showFilterDialog = false
                    }
                ) {
                    Text("Reset")
                }
            }
        )
    }

    // Extension Detail Sheet / Dialog on tapping a Discover card
    selectedDetailExt?.let { ext ->
        val isInstalled = installedEntries.any {
            ExtensionMarketEngine.matchesMarketItem(it, ext)
        }
        AlertDialog(
            onDismissRequest = { selectedDetailExt = null },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    MarketExtensionIconBadge(ext.name, ext.iconUrl, ext.engine)
                    Column {
                        Text(ext.name, fontWeight = FontWeight.Bold)
                        Text(
                            text = "${ext.engine.label} · ${ext.repoName} · ${ext.languageCode}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (ext.description.isNotBlank()) {
                        Text(
                            text = ext.description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (!ext.isPlayableNative) {
                        val isCloudStreamBinary = ext.engine == MarketEngineType.CLOUDSTREAM &&
                            !ext.installUrl.contains("script=", ignoreCase = true)
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = if (isCloudStreamBinary) {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            } else {
                                MarketWorkingBg
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            val note = when {
                                ext.engine == MarketEngineType.NUVIO ->
                                    "Ready for streaming & offline downloads once installed."
                                isCloudStreamBinary ->
                                    "CloudStream binary plugin (.cs3) — catalog entry only; binary plugins are not executed."
                                else ->
                                    "JavaScript-compatible provider — ready for streaming once installed."
                            }
                            Text(
                                text = note,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (isCloudStreamBinary) {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                } else {
                                    MarketWorkingText
                                },
                                modifier = Modifier.padding(12.dp)
                            )
                        }
                    }
                    Text(
                        text = "Status: ${ext.statusLabel} · Version ${ext.version} · Listed in ${ext.repoCount} ${if (ext.repoCount == 1) "repo" else "repos"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (isInstalled) onUninstallMarketExtension(ext)
                        else onInstallMarketExtension(ext)
                        selectedDetailExt = null
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isInstalled) MaterialTheme.colorScheme.error else MarketGold,
                        contentColor = if (isInstalled) MaterialTheme.colorScheme.onError else MarketOnGold
                    )
                ) {
                    Text(if (isInstalled) "Uninstall" else "Install", fontWeight = FontWeight.ExtraBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { selectedDetailExt = null }) { Text("Close") }
            }
        )
    }

    // Repository Sub-Providers Manager Dialog (install/uninstall every single sub-provider)
    if (inspectedRepo != null) {
        val (repoSource, repoSummary) = inspectedRepo
        val matchedRepoInfo = remember(marketSnapshot.repos, repoSource.id) {
            marketSnapshot.repos.firstOrNull { it.sourceId == repoSource.id }
        }
        val cleanRepoUrl = remember(repoSource.url) { SmartLinkClassifier.sanitizeUrl(repoSource.url) }
        val repoEngine = remember(matchedRepoInfo, repoSource) {
            matchedRepoInfo?.engine ?: if (
                repoSource.url.contains("nuvio", true) || repoSource.name.contains("nuvio", true)
            ) MarketEngineType.NUVIO else MarketEngineType.CLOUDSTREAM
        }
        val repoSubProviders = remember(matchedRepoInfo, repoSummary, cleanRepoUrl, repoEngine, repoSource.name) {
            val fromMarket = matchedRepoInfo?.subProviders.orEmpty()
            if (fromMarket.isNotEmpty()) {
                fromMarket
            } else {
                val repoTitle = repoSummary?.name ?: repoSource.name
                repoSummary?.entryNames.orEmpty().mapIndexed { idx, entryName ->
                    val slug = entryName.lowercase().replace(Regex("[^a-z0-9]+"), "_").ifBlank { "item_$idx" }
                    MarketExtensionItem(
                        id = "${repoEngine.name.lowercase()}_${repoSource.id}_$slug",
                        name = entryName,
                        engine = repoEngine,
                        repoName = repoTitle,
                        repoUrl = cleanRepoUrl,
                        installUrl = "$cleanRepoUrl#$slug",
                        sourceType = SourceType.REPO_PREVIEW,
                        languageCode = if (repoTitle.contains("hindi", true)) "HI" else "EN",
                        description = "From $repoTitle",
                        categories = listOf("Movies", "TV"),
                        statusLabel = "Working",
                        isPlayableNative = false
                    )
                }
            }
        }

        var subSearchQuery by remember(repoSource.id) { mutableStateOf("") }
        val filteredSubProviders = remember(repoSubProviders, subSearchQuery) {
            val q = subSearchQuery.trim().lowercase()
            if (q.isBlank()) repoSubProviders
            else repoSubProviders.filter {
                it.name.lowercase().contains(q) ||
                    it.languageCode.lowercase().contains(q) ||
                    it.categories.any { cat -> cat.lowercase().contains(q) }
            }
        }
        val installedSubCount = remember(repoSubProviders, installedEntries) {
            repoSubProviders.count { sub ->
                installedEntries.any { ExtensionMarketEngine.matchesExactSubProvider(it, sub) }
            }
        }

        AlertDialog(
            onDismissRequest = onDismissInspectedRepo,
            title = {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = matchedRepoInfo?.name ?: repoSummary?.name ?: repoSource.name,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${repoEngine.label} · $installedSubCount of ${repoSubProviders.size} installed",
                        style = MaterialTheme.typography.labelSmall,
                        color = MarketGold,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (isInspectingRepo && repoSubProviders.isEmpty()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            CircularProgressIndicator(
                                color = MarketGold,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Loading sub-providers…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (repoSubProviders.isNotEmpty()) {
                        // Bulk Install All / Uninstall All controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Button(
                                onClick = { onInstallAllSubProviders(repoSubProviders) },
                                enabled = installedSubCount < repoSubProviders.size,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MarketGold,
                                    contentColor = MarketOnGold
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("repo_install_all_btn")
                            ) {
                                Text("Install all", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.ExtraBold)
                            }
                            TextButton(
                                onClick = { onUninstallAllSubProviders(repoSubProviders) },
                                enabled = installedSubCount > 0,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("repo_uninstall_all_btn")
                            ) {
                                Text(
                                    text = "Uninstall all",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (installedSubCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (repoSubProviders.size > 5) {
                            OutlinedTextField(
                                value = subSearchQuery,
                                onValueChange = { subSearchQuery = it },
                                singleLine = true,
                                placeholder = { Text("Search sub-providers…") },
                                leadingIcon = {
                                    Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("repo_sub_search_input")
                            )
                        }

                        LazyColumn(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.heightIn(max = 310.dp)
                        ) {
                            items(
                                items = filteredSubProviders,
                                key = { it.installUrl }
                            ) { subItem ->
                                val subInstalled = installedEntries.any {
                                    ExtensionMarketEngine.matchesExactSubProvider(it, subItem)
                                }
                                RepoSubProviderRow(
                                    item = subItem,
                                    isInstalled = subInstalled,
                                    onInstallClick = { onInstallMarketExtension(subItem) },
                                    onUninstallClick = { onUninstallMarketExtension(subItem) }
                                )
                            }
                        }
                    } else {
                        Text(
                            text = repoSummary?.description ?: repoSource.description.ifBlank { "No sub-providers found in this repository." },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissInspectedRepo) {
                    Text("Done", fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        onDeleteSource(repoSource.id)
                        onDismissInspectedRepo()
                    }
                ) {
                    Text("Remove repo", color = MaterialTheme.colorScheme.error, fontWeight = FontWeight.Bold)
                }
            }
        )
    }
}

@Composable
private fun EngineFilterChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(50),
        color = if (selected) MarketGold else MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.height(34.dp)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.ExtraBold else FontWeight.SemiBold,
                color = if (selected) MarketOnGold else MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
