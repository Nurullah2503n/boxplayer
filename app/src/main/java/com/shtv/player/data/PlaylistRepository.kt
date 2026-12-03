package com.shtv.player.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.shtv.player.model.MediaItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

private val Context.dataStore by preferencesDataStore(name = "sh_tv_prefs")

object AppConfig {
    const val DEFAULT_PLAYLIST_URL = "https://tv-list.serlanhocamtekno2023.workers.dev/"
}

class PlaylistRepository(private val context: Context) {

    private val playlistUrlKey = stringPreferencesKey("playlist_url")
    private val favoritesKey = stringSetPreferencesKey("favorite_titles")
    private val historyKey = stringPreferencesKey("history_titles")
    private val lastWatchedUrlKey = stringPreferencesKey("last_watched_url")

    val playlistUrlFlow: Flow<String> = context.dataStore.data.map { prefs ->
        prefs[playlistUrlKey]?.takeIf { it.isNotBlank() } ?: AppConfig.DEFAULT_PLAYLIST_URL
    }

    val favoritesFlow: Flow<Set<String>> = context.dataStore.data.map { prefs ->
        prefs[favoritesKey] ?: emptySet()
    }

    val historyFlow: Flow<List<String>> = context.dataStore.data.map { prefs ->
        prefs[historyKey]?.split("||")?.filter { it.isNotBlank() } ?: emptyList()
    }

    val lastWatchedUrlFlow: Flow<String?> = context.dataStore.data.map { prefs ->
        prefs[lastWatchedUrlKey]
    }

    suspend fun savePlaylistUrl(url: String) {
        val clean = url.trim().ifEmpty { AppConfig.DEFAULT_PLAYLIST_URL }
        context.dataStore.edit { it[playlistUrlKey] = clean }
    }

    suspend fun toggleFavorite(title: String) {
        context.dataStore.edit { prefs ->
            val current = prefs[favoritesKey]?.toMutableSet() ?: mutableSetOf()
            if (!current.add(title)) {
                current.remove(title)
            }
            prefs[favoritesKey] = current
        }
    }

    suspend fun recordWatched(item: MediaItem) {
        context.dataStore.edit { prefs ->
            prefs[lastWatchedUrlKey] = item.streamUrl
            val existing = prefs[historyKey]?.split("||")?.filter { it.isNotBlank() }?.toMutableList() ?: mutableListOf()
            existing.remove(item.title)
            existing.add(0, item.title)
            prefs[historyKey] = existing.take(40).joinToString("||")
        }
    }

    fun getCachedPlaylist(): List<MediaItem> {
        return try {
            val file = File(context.filesDir, "cached_playlist.m3u")
            if (file.exists()) {
                M3uParser.parse(file.readText(Charsets.UTF_8))
            } else {
                emptyList()
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    suspend fun fetchPlaylist(playlistUrl: String): Result<List<MediaItem>> = withContext(Dispatchers.IO) {
        try {
            val connection = (URL(playlistUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 25_000
                setRequestProperty("User-Agent", "VLC/3.0.20 LibVLC/3.0.20")
                setRequestProperty("Accept", "*/*")
            }

            val code = connection.responseCode
            if (code !in 200..299) {
                return@withContext Result.failure(Exception("Sunucu yanıt vermedi (HTTP $code)"))
            }

            val rawM3u = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val items = M3uParser.parse(rawM3u)

            if (items.isNotEmpty()) {
                File(context.filesDir, "cached_playlist.m3u").writeText(rawM3u, Charsets.UTF_8)
            }

            Result.success(items)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
