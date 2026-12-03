package com.shtv.player.ui

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.shtv.player.data.AppConfig
import com.shtv.player.data.PlaylistRepository
import com.shtv.player.model.MainSection
import com.shtv.player.model.MediaItem
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class TvViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = PlaylistRepository(application.applicationContext)

    var allItems by mutableStateOf<List<MediaItem>>(emptyList())
        private set

    var selectedSection by mutableStateOf(MainSection.LIVE_TV)
        private set

    var selectedGroup by mutableStateOf("Tümü")
        private set

    var searchQuery by mutableStateOf("")
        private set

    var isLoading by mutableStateOf(true)
        private set

    var errorMessage by mutableStateOf<String?>(null)
        private set

    var activePlaylistUrl by mutableStateOf(AppConfig.DEFAULT_PLAYLIST_URL)
        private set

    var favoriteTitles by mutableStateOf<Set<String>>(emptySet())
        private set

    var historyTitles by mutableStateOf<List<String>>(emptyList())
        private set

    var currentPlayingItem by mutableStateOf<MediaItem?>(null)
        private set

    var lastWatchedUrl by mutableStateOf<String?>(null)
        private set

    init {
        viewModelScope.launch {
            repository.favoritesFlow.collect { favoriteTitles = it }
        }
        viewModelScope.launch {
            repository.historyFlow.collect { historyTitles = it }
        }
        viewModelScope.launch {
            repository.lastWatchedUrlFlow.collect { lastWatchedUrl = it }
        }
        viewModelScope.launch {
            val savedUrl = repository.playlistUrlFlow.first()
            activePlaylistUrl = savedUrl
            val cached = repository.getCachedPlaylist()
            if (cached.isNotEmpty()) {
                allItems = cached
                isLoading = false
            }
            refreshPlaylist(savedUrl)
        }
    }

    fun refreshPlaylist(url: String = activePlaylistUrl) {
        val targetUrl = url.trim().ifEmpty { AppConfig.DEFAULT_PLAYLIST_URL }
        activePlaylistUrl = targetUrl
        viewModelScope.launch {
            repository.savePlaylistUrl(targetUrl)
            if (allItems.isEmpty()) isLoading = true
            errorMessage = null

            repository.fetchPlaylist(targetUrl)
                .onSuccess { items ->
                    if (items.isNotEmpty()) {
                        allItems = items
                        if (selectedGroup != "Tümü" && availableGroups().none { it == selectedGroup }) {
                            selectedGroup = "Tümü"
                        }
                    } else if (allItems.isEmpty()) {
                        errorMessage = "Listede oynatılabilir kanal bulunamadı."
                    }
                }
                .onFailure { err ->
                    if (allItems.isEmpty()) {
                        errorMessage = err.message ?: "Liste yüklenemedi"
                    }
                }
            isLoading = false
        }
    }

    fun selectSection(section: MainSection) {
        selectedSection = section
        selectedGroup = "Tümü"
    }

    fun selectGroup(group: String) {
        selectedGroup = group
    }

    fun updateSearch(query: String) {
        searchQuery = query
    }

    fun toggleFavorite(item: MediaItem) {
        viewModelScope.launch {
            repository.toggleFavorite(item.title)
        }
    }

    fun playItem(item: MediaItem) {
        currentPlayingItem = item
        viewModelScope.launch {
            repository.recordWatched(item)
        }
    }

    fun closePlayer() {
        currentPlayingItem = null
    }

    fun playNextChannel() {
        val list = currentPlayableList()
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.id == currentPlayingItem?.id }
        val next = if (idx == -1 || idx + 1 >= list.size) list.first() else list[idx + 1]
        playItem(next)
    }

    fun playPreviousChannel() {
        val list = currentPlayableList()
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.id == currentPlayingItem?.id }
        val prev = if (idx <= 0) list.last() else list[idx - 1]
        playItem(prev)
    }

    fun playByNumber(number: Int): Boolean {
        val match = allItems.firstOrNull { it.number == number } ?: return false
        playItem(match)
        return true
    }

    fun resumeLastWatched() {
        val url = lastWatchedUrl ?: return
        val match = allItems.firstOrNull { it.streamUrl == url }
        if (match != null) {
            playItem(match)
        }
    }

    fun availableGroups(): List<String> {
        val sectionItems = itemsForSection(selectedSection)
        val groups = sectionItems.map { it.group }.distinct()
        return listOf("Tümü") + groups
    }

    fun filteredItems(): List<MediaItem> {
        return itemsForSection(selectedSection).filter { item ->
            val matchesGroup = selectedGroup == "Tümü" || item.group.equals(selectedGroup, ignoreCase = true)
            val matchesSearch = searchQuery.isBlank() ||
                item.title.contains(searchQuery, ignoreCase = true) ||
                item.number.toString() == searchQuery.trim()
            matchesGroup && matchesSearch
        }
    }

    fun currentPlayableList(): List<MediaItem> {
        val filtered = filteredItems()
        return filtered.ifEmpty { allItems }
    }

    fun sectionCount(section: MainSection): Int = itemsForSection(section).size

    private fun itemsForSection(section: MainSection): List<MediaItem> {
        return when (section) {
            MainSection.FAVORITES -> allItems.filter { favoriteTitles.contains(it.title) }
            MainSection.HISTORY -> historyTitles.mapNotNull { title ->
                allItems.firstOrNull { it.title == title }
            }
            else -> allItems.filter { it.section == section }
        }
    }
}
