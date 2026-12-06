package com.example.ui.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.AppContainer
import com.example.LiquidDropApp
import com.example.data.local.DownloadEntity
import com.example.data.local.SearchHistoryEntity
import com.example.data.local.UserDownloadPreferences
import com.example.model.AudioFormatOption
import com.example.model.DownloadConfig
import com.example.model.DownloadMode
import com.example.model.DownloadStatus
import com.example.model.EngineInitState
import com.example.model.MediaItem
import com.example.model.RecommendationCategory
import com.example.model.VideoFormatOption
import com.example.player.PlayerState
import com.example.player.PlayerTrack
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class DiscoverUiState(
    val query: String = "",
    val isSearching: Boolean = false,
    val isAnalyzingLink: Boolean = false,
    val searchResults: List<MediaItem> = emptyList(),
    val hasSearched: Boolean = false,
    val searchError: String? = null,
    val selectedCategory: RecommendationCategory = RecommendationCategory.FOR_YOU,
    val recommendations: List<MediaItem> = emptyList(),
    val isLoadingRecommendations: Boolean = true,
    val recommendationsError: String? = null,
    val selectedMediaForMenu: MediaItem? = null,
    val isLoadingMenuMetadata: Boolean = false,
    val previewingId: String? = null
)

class MainViewModel(private val container: AppContainer) : ViewModel() {

    private val _discoverState = MutableStateFlow(DiscoverUiState())
    val discoverState: StateFlow<DiscoverUiState> = _discoverState.asStateFlow()

    val engineState: StateFlow<EngineInitState> = LiquidDropApp.engineState

    val downloads: StateFlow<List<DownloadEntity>> = container.downloadManager.allDownloads
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeDownloadCount: StateFlow<Int> = container.downloadManager.activeDownloads
        .combine(MutableStateFlow(Unit)) { list, _ -> list.size }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    val recentQueries: StateFlow<List<SearchHistoryEntity>> =
        container.database.searchHistoryDao().observeRecentQueries()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val userPreferences: StateFlow<UserDownloadPreferences> =
        container.preferencesRepository.preferencesFlow
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserDownloadPreferences())

    val playerState: StateFlow<PlayerState> = container.playerManager.state

    val player: ExoPlayer
        get() = container.playerManager.player

    private val _isPlayerExpanded = MutableStateFlow(false)
    val isPlayerExpanded: StateFlow<Boolean> = _isPlayerExpanded.asStateFlow()

    fun togglePlay() = container.playerManager.togglePlay()

    fun seekTo(ms: Long) = container.playerManager.seekTo(ms)

    fun playNext() = container.playerManager.next()

    fun playPrevious() = container.playerManager.previous()

    fun expandPlayer() {
        _isPlayerExpanded.update { true }
    }

    fun collapsePlayer() {
        _isPlayerExpanded.update { false }
    }

    fun stopPlayback() {
        container.playerManager.stop()
        collapsePlayer()
    }

    fun playDownload(entity: DownloadEntity) {
        val playable = downloads.value.filter { record ->
            DownloadStatus.fromValue(record.status) == DownloadStatus.COMPLETED &&
                (!record.fileUri.isNullOrBlank() || !record.filePath.isNullOrBlank())
        }
        val index = playable.indexOfFirst { it.id == entity.id }
        if (index < 0) return
        val tracks = playable.map { record ->
            val uri = record.fileUri?.takeIf { it.startsWith("content://") }
                ?: record.filePath.orEmpty()
            PlayerTrack(
                title = record.title,
                channel = record.channel,
                thumbnailUrl = record.thumbnailUrl,
                uri = uri,
                isVideo = record.mode == DownloadMode.VIDEO.name
            )
        }
        container.playerManager.playQueue(tracks, index)
    }

    fun previewMedia(item: MediaItem) {
        viewModelScope.launch {
            _discoverState.update { it.copy(previewingId = item.id, searchError = null) }
            val result = container.youtubeDlRepository.fetchStreamUrls(item.webpageUrl)
            result.fold(
                onSuccess = { streams ->
                    _discoverState.update { it.copy(previewingId = null) }
                    val url = streams.videoUrl ?: streams.audioUrl ?: return@fold
                    container.playerManager.playStream(
                        url = url,
                        title = item.title,
                        channel = item.channel,
                        thumbnail = item.thumbnailUrl,
                        isVideo = streams.videoUrl != null
                    )
                    expandPlayer()
                },
                onFailure = { error ->
                    _discoverState.update {
                        it.copy(
                            previewingId = null,
                            searchError = error.message ?: "No se pudo cargar la vista previa."
                        )
                    }
                }
            )
        }
    }

    private var recommendationJob: Job? = null
    private var menuMetadataJob: Job? = null

    init {
        loadRecommendations(RecommendationCategory.FOR_YOU)
    }

    fun onQueryChange(newQuery: String) {
        _discoverState.update { it.copy(query = newQuery, searchError = null) }
    }

    fun clearSearch() {
        _discoverState.update {
            it.copy(
                query = "",
                hasSearched = false,
                searchResults = emptyList(),
                searchError = null
            )
        }
    }

    fun submitQuery(explicitQuery: String? = null) {
        val raw = (explicitQuery ?: _discoverState.value.query).trim()
        if (raw.isEmpty()) return

        _discoverState.update { it.copy(query = raw, searchError = null) }

        if (container.youtubeDlRepository.isYoutubeOrDirectUrl(raw)) {
            analyzeLinkAndOpenMenu(raw)
        } else {
            executeSearch(raw)
        }
    }

    private fun analyzeLinkAndOpenMenu(url: String) {
        viewModelScope.launch {
            _discoverState.update { it.copy(isAnalyzingLink = true, searchError = null) }
            val result = container.youtubeDlRepository.fetchVideoDetails(url)
            result.fold(
                onSuccess = { media ->
                    _discoverState.update {
                        it.copy(
                            isAnalyzingLink = false,
                            selectedMediaForMenu = media,
                            isLoadingMenuMetadata = false
                        )
                    }
                },
                onFailure = { error ->
                    _discoverState.update {
                        it.copy(
                            isAnalyzingLink = false,
                            searchError = error.message ?: "No se pudo analizar ese enlace con yt-dlp."
                        )
                    }
                }
            )
        }
    }

    private fun executeSearch(query: String) {
        viewModelScope.launch {
            _discoverState.update {
                it.copy(isSearching = true, hasSearched = true, searchError = null)
            }
            container.database.searchHistoryDao().upsert(SearchHistoryEntity(query = query))
            val result = container.youtubeDlRepository.searchYouTube(query)
            result.fold(
                onSuccess = { items ->
                    _discoverState.update {
                        it.copy(
                            isSearching = false,
                            searchResults = items,
                            searchError = if (items.isEmpty()) "No se encontraron resultados." else null
                        )
                    }
                },
                onFailure = { error ->
                    _discoverState.update {
                        it.copy(
                            isSearching = false,
                            searchError = error.message ?: "Error al buscar en YouTube con yt-dlp."
                        )
                    }
                }
            )
        }
    }

    fun selectCategory(category: RecommendationCategory) {
        _discoverState.update { it.copy(selectedCategory = category) }
        loadRecommendations(category)
    }

    fun loadRecommendations(category: RecommendationCategory = _discoverState.value.selectedCategory) {
        recommendationJob?.cancel()
        recommendationJob = viewModelScope.launch {
            _discoverState.update {
                it.copy(isLoadingRecommendations = true, recommendationsError = null)
            }
            val topHistory = container.database.searchHistoryDao().getTopQueries().map { it.query }
            val result = container.youtubeDlRepository.fetchRecommendations(category, topHistory)
            result.fold(
                onSuccess = { items ->
                    _discoverState.update {
                        it.copy(
                            isLoadingRecommendations = false,
                            recommendations = items,
                            recommendationsError = null
                        )
                    }
                },
                onFailure = { error ->
                    _discoverState.update {
                        it.copy(
                            isLoadingRecommendations = false,
                            recommendationsError = error.message ?: "No se pudieron cargar recomendaciones."
                        )
                    }
                }
            )
        }
    }

    fun openFormatMenu(item: MediaItem) {
        menuMetadataJob?.cancel()
        _discoverState.update {
            it.copy(
                selectedMediaForMenu = item,
                isLoadingMenuMetadata = !item.hasExactFormatMetadata
            )
        }
        if (!item.hasExactFormatMetadata) {
            menuMetadataJob = viewModelScope.launch {
                val detailed = container.youtubeDlRepository.fetchVideoDetails(item.webpageUrl)
                detailed.onSuccess { fullMedia ->
                    _discoverState.update { current ->
                        if (current.selectedMediaForMenu?.id == item.id) {
                            current.copy(
                                selectedMediaForMenu = fullMedia,
                                isLoadingMenuMetadata = false
                            )
                        } else {
                            current
                        }
                    }
                }.onFailure {
                    _discoverState.update { it.copy(isLoadingMenuMetadata = false) }
                }
            }
        }
    }

    fun dismissFormatMenu() {
        menuMetadataJob?.cancel()
        _discoverState.update {
            it.copy(selectedMediaForMenu = null, isLoadingMenuMetadata = false)
        }
    }

    fun startDownload(config: DownloadConfig) {
        container.downloadManager.enqueueDownload(config)
        dismissFormatMenu()
    }

    fun cancelDownload(downloadId: String) {
        container.downloadManager.cancelDownload(downloadId)
    }

    fun deleteDownload(downloadId: String) {
        container.downloadManager.deleteRecord(downloadId)
    }

    fun clearFinishedDownloads() {
        container.downloadManager.clearFinished()
    }

    fun retryDownload(entity: DownloadEntity) {
        analyzeLinkAndOpenMenu(entity.sourceUrl)
    }

    fun removeSearchHistory(query: String) {
        viewModelScope.launch {
            container.database.searchHistoryDao().delete(query)
        }
    }

    fun updateDefaultMode(mode: DownloadMode) = viewModelScope.launch {
        container.preferencesRepository.setDefaultMode(mode)
    }

    fun updateDefaultVideoFormat(format: VideoFormatOption) = viewModelScope.launch {
        container.preferencesRepository.setDefaultVideoFormat(format)
    }

    fun updateDefaultAudioFormat(format: AudioFormatOption) = viewModelScope.launch {
        container.preferencesRepository.setDefaultAudioFormat(format)
    }

    fun updateDefaultVideoHeight(height: Int) = viewModelScope.launch {
        container.preferencesRepository.setDefaultVideoHeight(height)
    }

    fun updateDefaultAudioBitrate(bitrate: String) = viewModelScope.launch {
        container.preferencesRepository.setDefaultAudioBitrate(bitrate)
    }

    fun updateEmbedMetadata(enabled: Boolean) = viewModelScope.launch {
        container.preferencesRepository.setEmbedMetadata(enabled)
    }

    fun updateIncludeSubtitles(enabled: Boolean) = viewModelScope.launch {
        container.preferencesRepository.setIncludeSubtitles(enabled)
    }

    class Factory(private val container: AppContainer) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return MainViewModel(container) as T
        }
    }
}
