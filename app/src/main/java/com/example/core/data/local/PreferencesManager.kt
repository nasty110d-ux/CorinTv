package com.example.core.data.local

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject

private val Context.corinDataStore by preferencesDataStore(name = "corintv_prefs")

data class CorinPreferences(
    val activeProfileId: String = "main_profile",
    val guestModeActive: Boolean = false,
    val darkTheme: Boolean = true,
    val accentPreset: String = "CRIMSON",
    val liveTvSpaceEnabled: Boolean = false,
    val airingCalendarEnabled: Boolean = false,
    val autoNextEpisode: Boolean = true,
    val autoSkipIntro: Boolean = false,
    val autoUpdateExtensions: Boolean = true,
    val defaultPlaybackSpeed: Float = 1.0f,
    val subtitleFontScale: Float = 1.0f,
    val preferredAspectMode: String = "FIT",
    val preferredAudioLanguage: String = "hi",
    val resolutionOrder: String = "HIGH_TO_LOW",
    val defaultSourcesSeeded: Boolean = false,
    val allowLegacyHttpSources: Boolean = false,
    val recentSearches: List<String> = emptyList(),
    val customCollections: Map<String, Set<String>> = emptyMap(),
    val localProfilePinHashes: Map<String, String> = emptyMap(),
    val localSourceUrlOverrides: Map<String, String> = emptyMap()
)

class PreferencesManager(private val context: Context) {

    private object Keys {
        val ACTIVE_PROFILE_ID = stringPreferencesKey("active_profile_id")
        val GUEST_MODE_ACTIVE = booleanPreferencesKey("guest_mode_active")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val ACCENT_PRESET = stringPreferencesKey("accent_preset_v2")
        val LIVETV_SPACE = booleanPreferencesKey("livetv_space_v2")
        val AIRING_CALENDAR = booleanPreferencesKey("airing_calendar")
        val AUTO_NEXT = booleanPreferencesKey("auto_next")
        val AUTO_SKIP_INTRO = booleanPreferencesKey("auto_skip_intro")
        val AUTO_UPDATE_EXTENSIONS = booleanPreferencesKey("auto_update_extensions")
        val PLAYBACK_SPEED = floatPreferencesKey("playback_speed")
        val SUBTITLE_SCALE = floatPreferencesKey("subtitle_scale")
        val ASPECT_MODE = stringPreferencesKey("aspect_mode")
        val PREFERRED_AUDIO_LANGUAGE = stringPreferencesKey("preferred_audio_language")
        val RESOLUTION_ORDER = stringPreferencesKey("resolution_order")
        val DEFAULT_SOURCES_SEEDED = booleanPreferencesKey("default_sources_seeded")
        val ALLOW_LEGACY_HTTP = booleanPreferencesKey("allow_legacy_http_sources")
        val RECENT_SEARCHES_JSON = stringPreferencesKey("recent_searches_json")
        val CUSTOM_COLLECTIONS_JSON = stringPreferencesKey("custom_collections_json")
        val LOCAL_PROFILE_PINS_JSON = stringPreferencesKey("local_profile_pins_v1")
        val LOCAL_SOURCE_OVERRIDES_JSON = stringPreferencesKey("local_source_overrides_v1")
    }

    val preferencesFlow: Flow<CorinPreferences> = context.corinDataStore.data.map { prefs ->
        CorinPreferences(
            activeProfileId = prefs[Keys.ACTIVE_PROFILE_ID] ?: "main_profile",
            guestModeActive = prefs[Keys.GUEST_MODE_ACTIVE] ?: false,
            darkTheme = prefs[Keys.DARK_THEME] ?: true,
            accentPreset = prefs[Keys.ACCENT_PRESET] ?: "CRIMSON",
            liveTvSpaceEnabled = prefs[Keys.LIVETV_SPACE] ?: false,
            airingCalendarEnabled = prefs[Keys.AIRING_CALENDAR] ?: false,
            autoNextEpisode = prefs[Keys.AUTO_NEXT] ?: true,
            autoSkipIntro = prefs[Keys.AUTO_SKIP_INTRO] ?: false,
            autoUpdateExtensions = prefs[Keys.AUTO_UPDATE_EXTENSIONS] ?: true,
            defaultPlaybackSpeed = prefs[Keys.PLAYBACK_SPEED] ?: 1.0f,
            subtitleFontScale = prefs[Keys.SUBTITLE_SCALE] ?: 1.0f,
            preferredAspectMode = prefs[Keys.ASPECT_MODE] ?: "FIT",
            preferredAudioLanguage = prefs[Keys.PREFERRED_AUDIO_LANGUAGE] ?: "hi",
            resolutionOrder = prefs[Keys.RESOLUTION_ORDER] ?: "HIGH_TO_LOW",
            defaultSourcesSeeded = prefs[Keys.DEFAULT_SOURCES_SEEDED] ?: false,
            allowLegacyHttpSources = prefs[Keys.ALLOW_LEGACY_HTTP] ?: false,
            recentSearches = decodeStringList(prefs[Keys.RECENT_SEARCHES_JSON]),
            customCollections = decodeCollections(prefs[Keys.CUSTOM_COLLECTIONS_JSON]),
            localProfilePinHashes = decodeStringMap(prefs[Keys.LOCAL_PROFILE_PINS_JSON]),
            localSourceUrlOverrides = decodeStringMap(prefs[Keys.LOCAL_SOURCE_OVERRIDES_JSON])
        )
    }

    suspend fun setActiveProfile(profileId: String) {
        context.corinDataStore.edit { it[Keys.ACTIVE_PROFILE_ID] = profileId }
    }

    suspend fun setGuestMode(active: Boolean) {
        context.corinDataStore.edit { it[Keys.GUEST_MODE_ACTIVE] = active }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.corinDataStore.edit { it[Keys.DARK_THEME] = enabled }
    }

    suspend fun setAccentPreset(preset: String) {
        context.corinDataStore.edit { it[Keys.ACCENT_PRESET] = preset.uppercase() }
    }

    suspend fun setLiveTvSpace(enabled: Boolean) {
        context.corinDataStore.edit { it[Keys.LIVETV_SPACE] = enabled }
    }

    suspend fun setAiringCalendar(enabled: Boolean) {
        context.corinDataStore.edit { it[Keys.AIRING_CALENDAR] = enabled }
    }

    suspend fun setAutoNext(enabled: Boolean) {
        context.corinDataStore.edit { it[Keys.AUTO_NEXT] = enabled }
    }

    suspend fun setAutoSkipIntro(enabled: Boolean) {
        context.corinDataStore.edit { it[Keys.AUTO_SKIP_INTRO] = enabled }
    }

    suspend fun setAutoUpdateExtensions(enabled: Boolean) {
        context.corinDataStore.edit { it[Keys.AUTO_UPDATE_EXTENSIONS] = enabled }
    }

    suspend fun setAllowLegacyHttpSources(enabled: Boolean) {
        context.corinDataStore.edit { it[Keys.ALLOW_LEGACY_HTTP] = enabled }
    }

    suspend fun setProfilePinHash(profileId: String, pinHash: String?) {
        if (profileId.isBlank()) return
        context.corinDataStore.edit { prefs ->
            val map = decodeStringMap(prefs[Keys.LOCAL_PROFILE_PINS_JSON]).toMutableMap()
            if (pinHash.isNullOrBlank()) map.remove(profileId) else map[profileId] = pinHash
            prefs[Keys.LOCAL_PROFILE_PINS_JSON] = encodeStringMap(map)
        }
    }

    suspend fun setLocalSourceUrlOverride(sourceKey: String, fullUrl: String?) {
        if (sourceKey.isBlank()) return
        context.corinDataStore.edit { prefs ->
            val map = decodeStringMap(prefs[Keys.LOCAL_SOURCE_OVERRIDES_JSON]).toMutableMap()
            if (fullUrl.isNullOrBlank()) map.remove(sourceKey) else map[sourceKey] = fullUrl
            prefs[Keys.LOCAL_SOURCE_OVERRIDES_JSON] = encodeStringMap(map)
        }
    }

    suspend fun setSubtitleScale(scale: Float) {
        context.corinDataStore.edit { it[Keys.SUBTITLE_SCALE] = scale.coerceIn(0.75f, 1.8f) }
    }

    suspend fun setAspectMode(mode: String) {
        context.corinDataStore.edit { it[Keys.ASPECT_MODE] = mode }
    }

    suspend fun setPreferredAudioLanguage(code: String) {
        context.corinDataStore.edit { it[Keys.PREFERRED_AUDIO_LANGUAGE] = code.trim().lowercase().ifBlank { "original" } }
    }

    suspend fun setResolutionOrder(order: String) {
        val clean = if (order.equals("LOW_TO_HIGH", ignoreCase = true)) "LOW_TO_HIGH" else "HIGH_TO_LOW"
        context.corinDataStore.edit { it[Keys.RESOLUTION_ORDER] = clean }
    }

    suspend fun markDefaultSourcesSeeded() {
        context.corinDataStore.edit { it[Keys.DEFAULT_SOURCES_SEEDED] = true }
    }

    suspend fun recordRecentSearch(query: String) {
        val clean = query.trim()
        if (clean.length < 2) return
        context.corinDataStore.edit { prefs ->
            val current = decodeStringList(prefs[Keys.RECENT_SEARCHES_JSON])
                .filterNot { it.equals(clean, ignoreCase = true) }
            val updated = (listOf(clean) + current).take(8)
            prefs[Keys.RECENT_SEARCHES_JSON] = JSONArray(updated).toString()
        }
    }

    suspend fun clearRecentSearches() {
        context.corinDataStore.edit { it[Keys.RECENT_SEARCHES_JSON] = "[]" }
    }

    suspend fun createCollection(name: String) {
        val clean = name.trim()
        if (clean.isBlank()) return
        context.corinDataStore.edit { prefs ->
            val map = decodeCollections(prefs[Keys.CUSTOM_COLLECTIONS_JSON]).toMutableMap()
            if (!map.containsKey(clean)) {
                map[clean] = emptySet()
            }
            prefs[Keys.CUSTOM_COLLECTIONS_JSON] = encodeCollections(map)
        }
    }

    suspend fun deleteCollection(name: String) {
        context.corinDataStore.edit { prefs ->
            val map = decodeCollections(prefs[Keys.CUSTOM_COLLECTIONS_JSON]).toMutableMap()
            map.remove(name)
            prefs[Keys.CUSTOM_COLLECTIONS_JSON] = encodeCollections(map)
        }
    }

    suspend fun toggleMediaInCollection(collectionName: String, mediaId: String) {
        context.corinDataStore.edit { prefs ->
            val map = decodeCollections(prefs[Keys.CUSTOM_COLLECTIONS_JSON]).toMutableMap()
            val set = map[collectionName]?.toMutableSet() ?: mutableSetOf()
            if (set.contains(mediaId)) set.remove(mediaId) else set.add(mediaId)
            map[collectionName] = set
            prefs[Keys.CUSTOM_COLLECTIONS_JSON] = encodeCollections(map)
        }
    }

    private fun decodeStringList(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank()) add(v)
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun decodeStringMap(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = linkedMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                val v = obj.optString(k)
                if (k.isNotBlank() && v.isNotBlank()) result[k] = v
            }
            result
        }.getOrDefault(emptyMap())
    }

    private fun encodeStringMap(map: Map<String, String>): String {
        val obj = JSONObject()
        map.forEach { (k, v) -> obj.put(k, v) }
        return obj.toString()
    }

    private fun decodeCollections(raw: String?): Map<String, Set<String>> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val result = linkedMapOf<String, Set<String>>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val arr = obj.optJSONArray(key)
                val set = linkedSetOf<String>()
                if (arr != null) {
                    for (i in 0 until arr.length()) {
                        val v = arr.optString(i)
                        if (v.isNotBlank()) set.add(v)
                    }
                }
                result[key] = set
            }
            result
        } catch (_: Exception) {
            emptyMap()
        }
    }

    private fun encodeCollections(map: Map<String, Set<String>>): String {
        val obj = JSONObject()
        map.forEach { (k, ids) ->
            val arr = JSONArray()
            ids.forEach { arr.put(it) }
            obj.put(k, arr)
        }
        return obj.toString()
    }
}
