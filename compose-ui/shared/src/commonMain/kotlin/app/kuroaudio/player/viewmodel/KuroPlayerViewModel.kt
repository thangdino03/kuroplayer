package app.kuroaudio.player.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import app.kuroaudio.player.bridge.FolderModel
import app.kuroaudio.player.bridge.KuroEngine
import app.kuroaudio.player.bridge.PlayState
import app.kuroaudio.player.bridge.PlaybackSnapshot
import app.kuroaudio.player.bridge.TrackModel
import app.kuroaudio.player.bridge.VuSnapshot
import app.kuroaudio.player.bridge.defaultLibraryDbPath
import app.kuroaudio.player.ui.theme.KuroColors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

enum class MainNavTab(val title: String) {
    LIBRARY("Thư viện"),
    FOLDERS("Thư mục"),
}

enum class LibrarySubTab(val title: String) {
    ALL_TRACKS("Tất cả bài hát"),
    ALBUMS("Album"),
    ARTISTS("Nghệ sĩ"),
}

class KuroPlayerViewModel(
    dbPath: String = defaultLibraryDbPath(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pollingJob: Job? = null

    var mainTab by mutableStateOf(MainNavTab.LIBRARY)
        private set
    var librarySubTab by mutableStateOf(LibrarySubTab.ALL_TRACKS)
        private set
    var searchQuery by mutableStateOf("")
        private set

    var tracks by mutableStateOf<List<TrackModel>>(emptyList())
        private set
    var folders by mutableStateOf<List<FolderModel>>(emptyList())
        private set
    var selectedFolderPath by mutableStateOf<String?>(null)
        private set

    var playbackState by mutableStateOf(
        PlaybackSnapshot(
            status = PlayState.STOPPED,
            currentTrack = null,
            positionMs = 0L,
            durationMs = 0L,
            decoderBackend = "Idle",
            bitPerfect = false,
            signalPath = "Idle",
        ),
    )
        private set

    var vuLevels by mutableStateOf(VuSnapshot(-60f, -60f, -60f, -60f))
        private set
    var vuMeterEnabled by mutableStateOf(true)
        private set

    var accentColor by mutableStateOf(KuroColors.Accent)
        private set
    var isScanning by mutableStateOf(false)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set

    init {
        scope.launch {
            runCatching {
                KuroEngine.initLibrary(dbPath)
                reloadLibrary()
            }.onFailure {
                statusMessage = it.message
            }
        }
        startPolling()
    }

    val filteredTracks: List<TrackModel>
        get() {
            val q = searchQuery.trim()
            if (q.isEmpty()) return tracks
            return tracks.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.artist.contains(q, ignoreCase = true) ||
                    it.album.contains(q, ignoreCase = true) ||
                    it.format.contains(q, ignoreCase = true)
            }
        }

    fun selectMainTab(tab: MainNavTab) {
        mainTab = tab
    }

    fun selectLibrarySubTab(subTab: LibrarySubTab) {
        librarySubTab = subTab
    }

    fun updateSearchQuery(query: String) {
        searchQuery = query
    }

    fun selectFolder(path: String?) {
        selectedFolderPath = path
    }

    fun toggleVuMeter() {
        vuMeterEnabled = !vuMeterEnabled
    }

    fun scanFolder(path: String) {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return
        scope.launch {
            isScanning = true
            statusMessage = null
            runCatching {
                KuroEngine.scanFolder(trimmed)
                reloadLibrary()
            }.onFailure {
                statusMessage = "Lỗi quét thư mục: ${it.message}"
            }
            isScanning = false
        }
    }

    fun removeFolder(path: String) {
        scope.launch {
            runCatching {
                KuroEngine.removeFolder(path)
                if (selectedFolderPath == path) selectedFolderPath = null
                reloadLibrary()
            }.onFailure {
                statusMessage = "Lỗi xóa thư mục: ${it.message}"
            }
        }
    }

    fun playTrack(track: TrackModel) {
        scope.launch {
            runCatching {
                KuroEngine.playTrack(track.path)
                playbackState = KuroEngine.getPlaybackState()
            }.onFailure {
                statusMessage = "Không thể phát: ${it.message}"
            }
        }
    }

    fun togglePlayPause() {
        scope.launch {
            KuroEngine.togglePlayPause()
            playbackState = KuroEngine.getPlaybackState()
        }
    }

    fun seekTo(positionMs: Long) {
        scope.launch {
            runCatching {
                KuroEngine.seekTo(positionMs)
                playbackState = KuroEngine.getPlaybackState()
            }
        }
    }

    fun playNext() {
        val list = filteredTracks
        if (list.isEmpty()) return
        val currentPath = playbackState.currentTrack?.path
        val idx = list.indexOfFirst { it.path == currentPath }
        val next = if (idx >= 0 && idx + 1 < list.size) list[idx + 1] else list.first()
        playTrack(next)
    }

    fun playPrevious() {
        val list = filteredTracks
        if (list.isEmpty()) return
        val currentPath = playbackState.currentTrack?.path
        val idx = list.indexOfFirst { it.path == currentPath }
        val prev = if (idx > 0) list[idx - 1] else list.last()
        playTrack(prev)
    }

    private fun reloadLibrary() {
        folders = KuroEngine.getFolders()
        tracks = KuroEngine.getLibraryTracks()
    }

    private fun startPolling() {
        pollingJob?.cancel()
        pollingJob = scope.launch {
            while (isActive) {
                val state = KuroEngine.getPlaybackState()
                playbackState = state
                if (vuMeterEnabled && state.status == PlayState.PLAYING) {
                    vuLevels = KuroEngine.getVuLevels()
                    delay(16L)
                } else {
                    delay(150L)
                }
            }
        }
    }
}
