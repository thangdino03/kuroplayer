package app.kuroaudio.player.viewmodel

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import app.kuroaudio.player.bridge.BitPerfectLevel
import app.kuroaudio.player.bridge.EqStateModel
import app.kuroaudio.player.bridge.FolderModel
import app.kuroaudio.player.bridge.KuroEngine
import app.kuroaudio.player.bridge.LyricLineModel
import app.kuroaudio.player.bridge.LyricsSnapshot
import app.kuroaudio.player.bridge.OutputDeviceModel
import app.kuroaudio.player.bridge.OutputSettingsModel
import app.kuroaudio.player.bridge.PlayState
import app.kuroaudio.player.bridge.PlaybackSnapshot
import app.kuroaudio.player.bridge.PlaylistModel
import app.kuroaudio.player.bridge.QualityTier
import app.kuroaudio.player.bridge.TrackModel
import app.kuroaudio.player.bridge.VuSnapshot
import app.kuroaudio.player.bridge.defaultLibraryDbPath
import app.kuroaudio.player.bridge.loadVuMeterEnabled
import app.kuroaudio.player.bridge.saveVuMeterEnabled
import app.kuroaudio.player.bridge.systemLanguageCode
import app.kuroaudio.player.ui.components.extractAccentFromGradient
import app.kuroaudio.player.ui.theme.KuroColors
import app.kuroaudio.player.ui.theme.KuroWindowBridge
import app.kuroaudio.player.ui.theme.decodeCoverImageBitmap
import app.kuroaudio.player.ui.theme.extractCoverGradient
import app.kuroaudio.player.ui.theme.isWindowsPlatform
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.random.Random

enum class LibrarySubTab(val title: String) {
    ALL_TRACKS("Bài hát"),
    ALBUMS("Album"),
    ARTISTS("Nghệ sĩ"),
    PLAYLISTS("Playlist"),
}

enum class RepeatMode(val label: String) {
    OFF("Tắt"),
    ALL("Lặp danh sách"),
    ONE("Lặp 1 bài"),
}

class KuroPlayerViewModel(
    private val dbPath: String = defaultLibraryDbPath(),
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var pollingJob: Job? = null
    private var lyricsJob: Job? = null
    private var lastLoadedTrackPath: String? = null
    private var endedHandledFor: String? = null
    private var initialized = false

    // ---------------- Navigation / overlays ----------------
    var librarySubTab by mutableStateOf(LibrarySubTab.ALL_TRACKS)
        private set
    var searchQuery by mutableStateOf("")
        private set
    var showNowPlaying by mutableStateOf(false)
        private set
    var showFullLyrics by mutableStateOf(false)
        private set
    var showSettings by mutableStateOf(false)
        private set
    var showEq by mutableStateOf(false)
        private set
    var showFolders by mutableStateOf(false)
        private set
    var showQueueTab by mutableStateOf(false)
        private set
    var playlistDialogTrack by mutableStateOf<TrackModel?>(null)
        private set
    var expandedPlaylistId by mutableStateOf<Long?>(null)
        private set
    var isTranslatingLyrics by mutableStateOf(false)
        private set
    var lyricsLoading by mutableStateOf(false)
        private set
    var statusMessage by mutableStateOf<String?>(null)
        private set
    var isScanning by mutableStateOf(false)
        private set

    // ---------------- Library ----------------
    var tracks by mutableStateOf<List<TrackModel>>(emptyList())
        private set
    var folders by mutableStateOf<List<FolderModel>>(emptyList())
        private set
    var selectedFolderPath by mutableStateOf<String?>(null)
        private set

    // ---------------- Queue / playlists ----------------
    var queue by mutableStateOf<List<TrackModel>>(emptyList())
        private set
    var playlists by mutableStateOf<List<PlaylistModel>>(emptyList())
        private set
    var playlistTracks by mutableStateOf<List<TrackModel>>(emptyList())
        private set

    // ---------------- Playback / output ----------------
    var playbackState by mutableStateOf(
        PlaybackSnapshot(
            status = PlayState.STOPPED,
            currentTrack = null,
            positionMs = 0L,
            durationMs = 0L,
            decoderBackend = "Idle",
            bitPerfect = false,
            bitPerfectLevel = BitPerfectLevel.NONE,
            signalPath = "Idle",
            ended = false,
        ),
    )
        private set

    var coverBitmap by mutableStateOf<ImageBitmap?>(null)
        private set
    var coverGradient by mutableStateOf<List<Color>>(emptyList())
        private set
    var accentColor by mutableStateOf(KuroColors.Accent)
        private set

    var vuLevels by mutableStateOf(VuSnapshot(-60f, -60f, -60f, -60f))
        private set

    var outputDevices by mutableStateOf<List<OutputDeviceModel>>(emptyList())
        private set
    var outputSettings by mutableStateOf(
        OutputSettingsModel(
            deviceId = "",
            exclusive = true,
            bufferPreset = "Medium",
            dsdMode = "PCM",
            lockVolume100 = false,
        ),
    )
        private set
    var eqState by mutableStateOf(
        EqStateModel(
            enabled = false,
            preset = "Flat",
            gains = List(10) { 0f },
            presets = listOf("Flat", "Bass Boost", "Vocal", "Harman Target (JBL-inspired)"),
            bandFreqs = listOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f),
        ),
    )
        private set

    // ---------------- Persisted settings ----------------
    private var _vuMeterEnabled by mutableStateOf(true)
    val vuMeterEnabled: Boolean get() = _vuMeterEnabled
    private var _blurredBackground by mutableStateOf(true)
    val blurredBackground: Boolean get() = _blurredBackground
    private var _startFullscreen by mutableStateOf(false)
    val startFullscreen: Boolean get() = _startFullscreen
    /** Custom title bar actually applied to the window at launch (read-only during runtime). */
    private var _customWindowControls by mutableStateOf(isWindowsPlatform)
    val customWindowControls: Boolean get() = _customWindowControls
    /** Persisted preference shown in Settings; takes effect after an app restart. */
    var preferredCustomWindowControls by mutableStateOf(isWindowsPlatform)
        private set
    private var _autoFetchLyrics by mutableStateOf(true)
    val autoFetchLyrics: Boolean get() = _autoFetchLyrics
    private var _showLyricsOffsetControls by mutableStateOf(false)
    val showLyricsOffsetControls: Boolean get() = _showLyricsOffsetControls
    private var _keepScreenOnLyrics by mutableStateOf(true)
    val keepScreenOnLyrics: Boolean get() = _keepScreenOnLyrics
    private var _lyricsTargetLang by mutableStateOf(systemLanguageCode())
    val lyricsTargetLang: String get() = _lyricsTargetLang
    var shuffleEnabled by mutableStateOf(false)
        private set
    var repeatMode by mutableStateOf(RepeatMode.OFF)
        private set
    private var _isFullscreen by mutableStateOf(false)
    val isFullscreen: Boolean get() = _isFullscreen
    private var _lyricsFontScale by mutableStateOf(1.0f)
    val lyricsFontScale: Float get() = _lyricsFontScale
    private var _uiFontScale by mutableStateOf(1.0f)
    val uiFontScale: Float get() = _uiFontScale
    private var _replayGainEnabled by mutableStateOf(false)
    val replayGainEnabled: Boolean get() = _replayGainEnabled
    private var trackSwitchJob: Job? = null

    // ---------------- Lyrics ----------------
    var lyrics by mutableStateOf(
        LyricsSnapshot(
            lines = emptyList(),
            offsetMs = 0L,
            source = "None",
            detectedLanguage = "",
            targetLanguage = systemLanguageCode(),
            hasTranslation = false,
        ),
    )
        private set
    var showOriginal by mutableStateOf(true)
        private set
    var showTransliteration by mutableStateOf(false)
        private set
    var showTranslation by mutableStateOf(false)
        private set

    val canShowTranslation: Boolean
        get() = lyrics.lines.isNotEmpty() &&
            lyrics.detectedLanguage.isNotBlank() &&
            lyrics.detectedLanguage != lyrics.targetLanguage

    val translationAvailable: Boolean
        get() = canShowTranslation && (lyrics.hasTranslation || lyrics.lines.any { it.translation.isNotBlank() })

    init {
        scope.launch {
            runCatching {
                KuroEngine.initLibrary(dbPath)
                loadSettings()
                reloadLibrary()
                reloadQueue()
                reloadPlaylists()
                outputDevices = KuroEngine.getOutputDevices()
                outputSettings = KuroEngine.getOutputSettings()
                eqState = KuroEngine.getEqState()
                initialized = true
            }.onFailure {
                statusMessage = "Không thể khởi tạo thư viện: ${it.message}"
            }
            if (initialized) autoRescanOnStartup()
        }
        startPolling()
    }

    // ---------------- Settings load / persist ----------------

    private fun loadSettings() {
        _lyricsTargetLang = KuroEngine.getSetting(KEY_TARGET_LANG, systemLanguageCode()) ?: systemLanguageCode()
        _autoFetchLyrics = KuroEngine.getSetting(KEY_AUTO_LYRICS, "true") != "false"
        _showLyricsOffsetControls = KuroEngine.getSetting("show_lyrics_offset_controls", "false") == "true"
        _keepScreenOnLyrics = KuroEngine.getSetting("keep_screen_on_lyrics", "true") != "false"
        _vuMeterEnabled = KuroEngine.getSetting(KEY_VU, "true") != "false"
        _blurredBackground = KuroEngine.getSetting(KEY_BLUR, "true") != "false"
        _startFullscreen = KuroEngine.getSetting(KEY_FULLSCREEN, "false") == "true"
        val customControls = isWindowsPlatform &&
            KuroEngine.getSetting(KEY_CUSTOM_WINDOW, "false") == "true"
        _customWindowControls = customControls
        preferredCustomWindowControls = customControls
        _lyricsFontScale = (KuroEngine.getSetting("lyrics_font_scale", "1.0")?.toFloatOrNull() ?: 1.0f).coerceIn(0.75f, 1.6f)
        _uiFontScale = (KuroEngine.getSetting("ui_font_scale", "1.0")?.toFloatOrNull() ?: 1.0f).coerceIn(0.85f, 1.35f)
        shuffleEnabled = KuroEngine.getSetting(KEY_SHUFFLE, "false") == "true"
        repeatMode = when (KuroEngine.getSetting(KEY_REPEAT, "OFF")) {
            "ALL" -> RepeatMode.ALL
            "ONE" -> RepeatMode.ONE
            else -> RepeatMode.OFF
        }

        val device = KuroEngine.getSetting(KEY_OUTPUT_DEVICE, "") ?: ""
        val exclusive = KuroEngine.getSetting(KEY_EXCLUSIVE, "true") != "false"
        val buffer = KuroEngine.getSetting(KEY_BUFFER, "Medium") ?: "Medium"
        val dsdMode = KuroEngine.getSetting(KEY_DSD_MODE, "PCM") ?: "PCM"
        val lock = KuroEngine.getSetting(KEY_LOCK_VOLUME, "false") == "true"
        KuroEngine.setOutputSettings(device, exclusive, buffer, dsdMode, lock)
        outputSettings = OutputSettingsModel(device, exclusive, buffer, dsdMode, lock)

        // ReplayGain: mặc định tắt (false), đồng bộ ngay lập tức cho播放器 Rust
        val replayGainFromDb = KuroEngine.getSetting(KEY_REPLAYGAIN, "false") == "true"
        _replayGainEnabled = replayGainFromDb

        val eqEnabled = KuroEngine.getSetting(KEY_EQ_ENABLED, "false") == "true"
        val eqPreset = KuroEngine.getSetting(KEY_EQ_PRESET, "Flat") ?: "Flat"
        val gainsStr = KuroEngine.getSetting(KEY_EQ_GAINS, "") ?: ""
        KuroEngine.setEqPreset(eqPreset)
        val gains = gainsStr.split(",").mapNotNull { it.trim().toFloatOrNull() }
        if (gains.size == 10) {
            KuroEngine.setEqBandGains(gains)
        }
        KuroEngine.setEqEnabled(eqEnabled)

        lyrics = lyrics.copy(targetLanguage = lyricsTargetLang)
        _isFullscreen = startFullscreen
        if (startFullscreen) {
            KuroWindowBridge.setFullscreen?.invoke(true)
        }
    }

    private fun putSetting(key: String, value: String) {
        runCatching { KuroEngine.setSetting(key, value) }
    }

    // ---------------- Library operations ----------------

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

    fun selectLibrarySubTab(subTab: LibrarySubTab) {
        librarySubTab = subTab
    }

    fun updateSearchQuery(query: String) {
        searchQuery = query
    }

    fun selectFolder(path: String?) {
        selectedFolderPath = path
    }

    private fun reloadLibrary() {
        folders = runCatching { KuroEngine.getFolders() }.getOrDefault(emptyList())
        tracks = runCatching { KuroEngine.getLibraryTracks() }.getOrDefault(emptyList())
    }

    private fun autoRescanOnStartup() {
        if (folders.isEmpty()) return
        scope.launch {
            val snapshot = folders.map { it.path }
            if (snapshot.isEmpty()) return@launch
            isScanning = true
            for (folder in snapshot) {
                runCatching { KuroEngine.scanFolder(folder) }
            }
            reloadLibrary()
            isScanning = false
        }
    }

    /** Opens the native folder picker (Windows rfd dialog / Android SAF tree picker). */
    fun pickAndScanFolder() {
        KuroWindowBridge.pickFolder { path ->
            if (!path.isNullOrBlank()) {
                scanFolder(path)
            }
        }
    }

    fun scanFolder(path: String) {
        val trimmed = path.trim()
        if (trimmed.isEmpty()) return
        scope.launch {
            isScanning = true
            statusMessage = null
            runCatching {
                val added = KuroEngine.scanFolder(trimmed)
                reloadLibrary()
                if (added.isEmpty()) {
                    statusMessage = "Không tìm thấy tệp nhạc trong thư mục này"
                }
            }.onFailure {
                statusMessage = "Lỗi quét thư mục: ${it.message}"
            }
            isScanning = false
        }
    }

    fun rescanFolder(path: String) = scanFolder(path)

    fun rescanAllFolders() {
        if (folders.isEmpty()) return
        scope.launch {
            isScanning = true
            for (f in folders.map { it.path }) {
                runCatching { KuroEngine.scanFolder(f) }
            }
            reloadLibrary()
            isScanning = false
            statusMessage = "Đã quét lại toàn bộ thư viện"
        }
    }

    fun removeFolder(path: String) {
        scope.launch {
            runCatching {
                KuroEngine.removeFolder(path)
                if (selectedFolderPath == path) selectedFolderPath = null
                reloadLibrary()
                statusMessage = "Đã xóa thư mục khỏi thư viện"
            }.onFailure {
                statusMessage = "Lỗi xóa thư mục: ${it.message}"
            }
        }
    }

    // ---------------- Queue / playlists ----------------

    private fun reloadQueue() {
        queue = runCatching { KuroEngine.getQueue() }.getOrDefault(emptyList())
    }

    private fun persistQueue(list: List<TrackModel>) {
        val unique = list.distinctBy { it.path }
        queue = unique
        runCatching { KuroEngine.setQueue(unique.map { it.path }) }
    }

    fun addToQueue(track: TrackModel) {
        scope.launch {
            runCatching {
                KuroEngine.addToQueue(track.path)
                reloadQueue()
                statusMessage = "Đã thêm vào hàng đợi: ${track.title}"
            }.onFailure { statusMessage = "Không thể thêm hàng đợi: ${it.message}" }
        }
    }

    fun removeFromQueue(track: TrackModel) {
        scope.launch {
            runCatching {
                KuroEngine.removeFromQueue(track.path)
                reloadQueue()
            }.onFailure { statusMessage = "Lỗi xóa khỏi hàng đợi: ${it.message}" }
        }
    }

    fun clearQueue() {
        scope.launch {
            runCatching {
                KuroEngine.setQueue(emptyList())
                queue = emptyList()
            }
        }
    }

    private fun reloadPlaylists() {
        playlists = runCatching { KuroEngine.getPlaylists() }.getOrDefault(emptyList())
    }

    private fun loadPlaylistTracks(playlistId: Long) {
        playlistTracks = runCatching { KuroEngine.getPlaylistTracks(playlistId) }.getOrDefault(emptyList())
    }

    fun togglePlaylistExpanded(playlistId: Long) {
        if (expandedPlaylistId == playlistId) {
            expandedPlaylistId = null
            playlistTracks = emptyList()
        } else {
            expandedPlaylistId = playlistId
            scope.launch { loadPlaylistTracks(playlistId) }
        }
    }

    fun createPlaylist(name: String, addTrack: TrackModel? = null) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        scope.launch {
            runCatching {
                val playlist = KuroEngine.createPlaylist(clean)
                if (addTrack != null) {
                    KuroEngine.addToPlaylist(playlist.id, addTrack.path)
                    statusMessage = "Đã tạo playlist \"$clean\" và thêm bài hát"
                } else {
                    statusMessage = "Đã tạo playlist \"$clean\""
                }
                reloadPlaylists()
                expandedPlaylistId = playlist.id
                loadPlaylistTracks(playlist.id)
                playlistDialogTrack = null
            }.onFailure {
                statusMessage = "Lỗi tạo playlist: ${it.message}"
            }
        }
    }

    fun deletePlaylist(playlistId: Long) {
        scope.launch {
            runCatching {
                KuroEngine.deletePlaylist(playlistId)
                if (expandedPlaylistId == playlistId) {
                    expandedPlaylistId = null
                    playlistTracks = emptyList()
                }
                reloadPlaylists()
                statusMessage = "Đã xóa playlist"
            }.onFailure { statusMessage = "Lỗi xóa playlist: ${it.message}" }
        }
    }

    fun addToPlaylist(playlistId: Long, track: TrackModel) {
        scope.launch {
            runCatching {
                KuroEngine.addToPlaylist(playlistId, track.path)
                reloadPlaylists()
                if (expandedPlaylistId == playlistId) loadPlaylistTracks(playlistId)
                statusMessage = "Đã thêm vào playlist"
                playlistDialogTrack = null
            }.onFailure { statusMessage = "Lỗi thêm vào playlist: ${it.message}" }
        }
    }

    fun playPlaylist(playlist: PlaylistModel) {
        scope.launch {
            val list = runCatching { KuroEngine.getPlaylistTracks(playlist.id) }.getOrDefault(emptyList())
            if (list.isEmpty()) {
                statusMessage = "Playlist \"${playlist.name}\" đang trống"
                return@launch
            }
            runCatching { startPlayback(list.first(), list) }
                .onFailure { statusMessage = "Không thể phát playlist: ${it.message}" }
        }
    }

    fun openAddToPlaylist(track: TrackModel) {
        playlistDialogTrack = track
    }

    fun closeAddToPlaylist() {
        playlistDialogTrack = null
    }

    // ---------------- Output settings ----------------

    private fun applyOutputSettings(newSettings: OutputSettingsModel, restart: Boolean = true) {
        outputSettings = newSettings
        runCatching {
            KuroEngine.setOutputSettings(
                newSettings.deviceId,
                newSettings.exclusive,
                newSettings.bufferPreset,
                newSettings.dsdMode,
                newSettings.lockVolume100,
            )
        }
        putSetting(KEY_OUTPUT_DEVICE, newSettings.deviceId)
        putSetting(KEY_EXCLUSIVE, newSettings.exclusive.toString())
        putSetting(KEY_BUFFER, newSettings.bufferPreset)
        putSetting(KEY_DSD_MODE, newSettings.dsdMode)
        putSetting(KEY_LOCK_VOLUME, newSettings.lockVolume100.toString())
        if (restart) restartCurrentTrackIfActive()
    }

    fun setExclusive(exclusive: Boolean) {
        applyOutputSettings(outputSettings.copy(exclusive = exclusive), restart = true)
    }

    fun selectOutputDevice(deviceId: String) {
        applyOutputSettings(outputSettings.copy(deviceId = deviceId), restart = true)
    }

    fun setBufferPreset(preset: String) {
        applyOutputSettings(outputSettings.copy(bufferPreset = preset), restart = true)
    }

    fun setDsdMode(mode: String) {
        applyOutputSettings(outputSettings.copy(dsdMode = mode), restart = true)
    }

    fun setLockVolume100(lock: Boolean) {
        applyOutputSettings(outputSettings.copy(lockVolume100 = lock), restart = false)
    }

    fun refreshOutputDevices() {
        scope.launch {
            outputDevices = runCatching { KuroEngine.getOutputDevices() }.getOrDefault(emptyList())
        }
    }

    private fun restartCurrentTrackIfActive() {
        val cur = playbackState.currentTrack ?: return
        if (playbackState.status == PlayState.STOPPED) return
        val pos = playbackState.positionMs
        val wasPlaying = playbackState.status == PlayState.PLAYING
        scope.launch {
            runCatching {
                KuroEngine.playTrack(cur.path)
                if (pos > 0) {
                    KuroEngine.seekTo(pos)
                }
                if (!wasPlaying) {
                    KuroEngine.pause()
                }
                playbackState = KuroEngine.getPlaybackState()
            }.onFailure { statusMessage = "Không thể áp dụng cấu hình đầu ra: ${it.message}" }
        }
    }

    // ---------------- EQ ----------------

    fun setEqEnabled(enabled: Boolean) {
        runCatching {
            KuroEngine.setEqEnabled(enabled)
            eqState = KuroEngine.getEqState()
        }
        putSetting(KEY_EQ_ENABLED, enabled.toString())
        if (isDsdTrack(playbackState.currentTrack)) {
            restartCurrentTrackIfActive()
        }
    }

    fun setEqPreset(preset: String) {
        runCatching {
            KuroEngine.setEqPreset(preset)
            eqState = KuroEngine.getEqState()
        }
        putSetting(KEY_EQ_PRESET, preset)
        putSetting(KEY_EQ_GAINS, "")
    }

    fun setEqBandGains(gains: List<Float>) {
        runCatching {
            KuroEngine.setEqBandGains(gains)
            eqState = KuroEngine.getEqState()
        }
        putSetting(KEY_EQ_PRESET, "Custom")
        putSetting(KEY_EQ_GAINS, gains.joinToString(","))
    }

    // ---------------- UI toggles ----------------

    fun openNowPlaying() {
        showNowPlaying = true
    }

    fun closeNowPlaying() {
        showFullLyrics = false
        showNowPlaying = false
    }

    fun openFullLyrics() {
        showFullLyrics = true
    }

    fun closeFullLyrics() {
        showFullLyrics = false
    }

    fun openSettings() {
        showSettings = true
        refreshOutputDevices()
    }

    fun closeSettings() {
        showSettings = false
    }

    fun openEq() {
        showEq = true
    }

    fun closeEq() {
        showEq = false
    }

    fun openFolders() {
        showFolders = true
    }

    fun closeFolders() {
        showFolders = false
    }

    fun openQueueTab() {
        showNowPlaying = true
        showQueueTab = true
        refreshOutputDevices()
    }

    fun setQueueTab(queueTab: Boolean) {
        showQueueTab = queueTab
    }

    fun toggleVuMeter() {
        setVuMeterEnabled(!vuMeterEnabled)
    }

    fun setVuMeterEnabled(enabled: Boolean) {
        _vuMeterEnabled = enabled
        putSetting(KEY_VU, enabled.toString())
        saveVuMeterEnabled(dbPath, enabled)
        if (!enabled) {
            vuLevels = VuSnapshot(-60f, -60f, -60f, -60f)
        }
    }

    fun setBlurredBackground(enabled: Boolean) {
        _blurredBackground = enabled
        putSetting(KEY_BLUR, enabled.toString())
    }

    fun setStartFullscreen(enabled: Boolean) {
        _startFullscreen = enabled
        putSetting(KEY_FULLSCREEN, enabled.toString())
    }

    fun setCustomWindowControls(enabled: Boolean) {
        if (!isWindowsPlatform) return
        preferredCustomWindowControls = enabled
        putSetting(KEY_CUSTOM_WINDOW, enabled.toString())
        if (enabled != customWindowControls) {
            statusMessage = "Đã lưu. Khởi động lại ứng dụng để áp dụng thanh tiêu đề."
        }
    }

    fun setShowLyricsOffsetControls(enabled: Boolean) {
        _showLyricsOffsetControls = enabled
        putSetting("show_lyrics_offset_controls", enabled.toString())
    }

    fun setKeepScreenOnLyrics(enabled: Boolean) {
        _keepScreenOnLyrics = enabled
        putSetting("keep_screen_on_lyrics", enabled.toString())
    }

    fun setAutoFetchLyrics(enabled: Boolean) {
        _autoFetchLyrics = enabled
        putSetting(KEY_AUTO_LYRICS, enabled.toString())
        if (!enabled) {
            lyricsJob?.cancel()
            isTranslatingLyrics = false
            lyrics = LyricsSnapshot(emptyList(), 0L, "Đã tắt tự tải lời", "", lyricsTargetLang, false)
        } else {
            playbackState.currentTrack?.let {
                lastLoadedTrackPath = null
                loadLyricsFor(it)
            }
        }
    }

    fun setLyricsTargetLang(lang: String) {
        _lyricsTargetLang = lang
        putSetting(KEY_TARGET_LANG, lang)
        lyrics = lyrics.copy(targetLanguage = lang)
        playbackState.currentTrack?.let { track ->
            lastLoadedTrackPath = null
            loadLyricsFor(track)
        }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _isFullscreen = fullscreen
        KuroWindowBridge.setFullscreen?.invoke(fullscreen)
    }

    fun toggleFullscreen() {
        setFullscreen(!isFullscreen)
    }

    fun toggleShuffle() {
        shuffleEnabled = !shuffleEnabled
        putSetting(KEY_SHUFFLE, shuffleEnabled.toString())
    }

    fun cycleRepeat() {
        repeatMode = when (repeatMode) {
            RepeatMode.OFF -> RepeatMode.ALL
            RepeatMode.ALL -> RepeatMode.ONE
            RepeatMode.ONE -> RepeatMode.OFF
        }
        putSetting(KEY_REPEAT, repeatMode.name)
    }

    fun toggleOriginal() {
        showOriginal = !showOriginal
    }

    fun toggleTransliteration() {
        showTransliteration = !showTransliteration
    }

    fun toggleTranslation() {
        showTranslation = !showTranslation
        if (showTranslation && canShowTranslation && !translationAvailable) {
            ensureTranslated()
        }
    }

    fun clearStatusMessage() {
        statusMessage = null
    }

    // ---------------- Lyrics ----------------

    private var _selectedLyricsSourceId by mutableStateOf(
        KuroEngine.getSetting("lyrics_source_id", "auto") ?: "auto"
    )
    val selectedLyricsSourceId: String get() = _selectedLyricsSourceId

    val lyricsSources: List<app.kuroaudio.player.bridge.LyricsSourceModel> = listOf(
        app.kuroaudio.player.bridge.LyricsSourceModel("auto", "Tự động"),
        app.kuroaudio.player.bridge.LyricsSourceModel("local_lrc", "Local .lrc"),
        app.kuroaudio.player.bridge.LyricsSourceModel("embedded", "Embedded"),
        app.kuroaudio.player.bridge.LyricsSourceModel("lrclib", "LRCLIB"),
        app.kuroaudio.player.bridge.LyricsSourceModel("netease", "NetEase"),
        app.kuroaudio.player.bridge.LyricsSourceModel("qq", "QQ Music"),
        app.kuroaudio.player.bridge.LyricsSourceModel("kugou", "KuGou"),
        app.kuroaudio.player.bridge.LyricsSourceModel("lyrics_ovh", "Lyrics.ovh"),
    )

    fun selectLyricsSource(sourceId: String) {
        _selectedLyricsSourceId = sourceId
        KuroEngine.setSetting("lyrics_source_id", sourceId)
        val track = playbackState.currentTrack ?: return
        loadLyricsFor(track, force = true)
    }

    private fun loadLyricsFor(track: TrackModel, force: Boolean = false) {
        lyricsJob?.cancel()
        isTranslatingLyrics = false
        lyricsLoading = false
        if (!autoFetchLyrics && !force) {
            lyrics = LyricsSnapshot(
                lines = emptyList(),
                offsetMs = 0L,
                source = "Tắt tải lời tự động",
                detectedLanguage = "",
                targetLanguage = lyricsTargetLang,
                hasTranslation = false,
            )
            return
        }
        lyrics = LyricsSnapshot(
            lines = emptyList(),
            offsetMs = 0L,
            source = "Đang tải...",
            detectedLanguage = "",
            targetLanguage = lyricsTargetLang,
            hasTranslation = false,
        )
        lyricsLoading = true
        val target = lyricsTargetLang
        val sourceId = _selectedLyricsSourceId
        lyricsJob = scope.launch {
            val res = runCatching {
                KuroEngine.getLyricsForSource(
                    trackPath = track.path,
                    title = track.title,
                    artist = track.artist,
                    album = track.album,
                    durationMs = track.durationMs,
                    targetLang = target,
                    autoTranslate = false,
                    sourceId = sourceId,
                )
            }.getOrNull()
            if (playbackState.currentTrack?.path != track.path) {
                lyricsLoading = false
                return@launch
            }
            lyricsLoading = false
            if (res == null) {
                lyrics = lyrics.copy(
                    lines = emptyList(),
                    source = "Lỗi tải lời",
                )
                return@launch
            }
            val cleaned = if (res.detectedLanguage == res.targetLanguage) {
                res.copy(
                    lines = res.lines.map { l -> l.copy(translation = "") },
                    hasTranslation = false,
                )
            } else {
                res
            }
            lyrics = cleaned
            if (showTranslation && canShowTranslation && !translationAvailable) {
                ensureTranslated()
            }
        }
    }

    private fun ensureTranslated() {
        val snapshot = lyrics
        val track = playbackState.currentTrack ?: return
        if (snapshot.lines.isEmpty() || isTranslatingLyrics) return
        if (snapshot.detectedLanguage.isNotBlank() && snapshot.detectedLanguage == snapshot.targetLanguage) return
        if (snapshot.lines.any { it.translation.isBlank() }) {
            isTranslatingLyrics = true
            val linesSnapshot: List<LyricLineModel> = snapshot.lines
            scope.launch {
                val translated = runCatching {
                    KuroEngine.translateExistingLyrics(
                        trackPath = track.path,
                        lines = linesSnapshot,
                        offsetMs = snapshot.offsetMs,
                        targetLang = snapshot.targetLanguage,
                    )
                }.getOrNull()
                if (playbackState.currentTrack?.path == track.path) {
                    if (translated != null) {
                        val hasTr = translated.any { it.translation.isNotBlank() }
                        lyrics = lyrics.copy(lines = translated, hasTranslation = hasTr)
                    } else {
                        statusMessage = "Không thể dịch lời bài hát"
                    }
                }
                isTranslatingLyrics = false
            }
        }
    }

    fun reloadLyricsForCurrent() {
        val track = playbackState.currentTrack ?: return
        loadLyricsFor(track, force = true)
    }

    fun clearLyricsCache() {
        scope.launch {
            runCatching {
                KuroEngine.clearLyricsCache("")
                statusMessage = "Đã xóa cache lời bài hát"
                if (playbackState.currentTrack != null) {
                    loadLyricsFor(playbackState.currentTrack!!, force = true)
                }
            }.onFailure { statusMessage = "Lỗi xóa cache lời: ${it.message}" }
        }
    }

    fun adjustLyricsOffset(deltaMs: Long) {
        val track = playbackState.currentTrack ?: return
        scope.launch {
            runCatching {
                val newOffset = KuroEngine.adjustLyricsOffset(track.path, deltaMs)
                lyrics = lyrics.copy(offsetMs = newOffset)
            }.onFailure {
                statusMessage = it.message ?: "Không thể điều chỉnh lời"
            }
        }
    }

    // ---------------- Playback ----------------

    private suspend fun startPlayback(track: TrackModel, context: List<TrackModel>?) {
        val ctx = context?.takeIf { it.isNotEmpty() } ?: queue.ifEmpty { listOf(track) }
        persistQueue(ctx)
        endedHandledFor = null
        KuroEngine.playTrack(track.path)
        // Đồng bộ trạng thái ReplayGain từ SQLite vào Rust engine
        val replayGainEnabled = KuroEngine.getSetting(KEY_REPLAYGAIN, "false") == "true"
        _replayGainEnabled = replayGainEnabled
        KuroEngine.setDspBypass(KuroEngine.getSetting(KEY_EQ_ENABLED, "false") == "true", replayGainEnabled, 100)
        playbackState = KuroEngine.getPlaybackState()
        onTrackChanged(track)
    }

    fun setLyricsFontScale(scale: Float) {
        val clamped = scale.coerceIn(0.75f, 1.6f)
        _lyricsFontScale = clamped
        putSetting("lyrics_font_scale", clamped.toString())
    }

    fun decreaseLyricsFontScale() {
        val newScale = (_lyricsFontScale - 0.1f).coerceIn(0.75f, 1.6f)
        _lyricsFontScale = newScale
        putSetting("lyrics_font_scale", newScale.toString())
    }

    fun increaseLyricsFontScale() {
        val newScale = (_lyricsFontScale + 0.1f).coerceIn(0.75f, 1.6f)
        _lyricsFontScale = newScale
        putSetting("lyrics_font_scale", newScale.toString())
    }

    fun setUiFontScale(scale: Float) {
        val clamped = scale.coerceIn(0.85f, 1.35f)
        _uiFontScale = clamped
        putSetting("ui_font_scale", clamped.toString())
    }

    fun playTrack(track: TrackModel, context: List<TrackModel>? = null) {
        trackSwitchJob?.cancel()
        trackSwitchJob = scope.launch {
            runCatching {
                startPlayback(track, context)
            }.onFailure {
                statusMessage = "Không thể phát \"${track.title}\": ${it.message}"
            }
        }
    }

    fun playQueueTrack(track: TrackModel) {
        playTrack(track, if (queue.isNotEmpty()) queue else null)
    }

    fun playAll() {
        val list = filteredTracks
        if (list.isEmpty()) return
        scope.launch {
            runCatching {
                persistQueue(list)
                startPlayback(list.first(), list)
            }.onFailure { statusMessage = "Không thể phát: ${it.message}" }
        }
    }

    fun shuffleAll() {
        val list = filteredTracks.shuffled()
        if (list.isEmpty()) return
        if (!shuffleEnabled) {
            shuffleEnabled = true
            putSetting(KEY_SHUFFLE, "true")
        }
        scope.launch {
            runCatching {
                persistQueue(list)
                startPlayback(list.first(), list)
            }.onFailure { statusMessage = "Không thể phát: ${it.message}" }
        }
    }

    fun togglePlayPause() {
        val status = playbackState.status
        if (status == PlayState.STOPPED) {
            val cur = playbackState.currentTrack
            if (cur != null) {
                playTrack(cur, queue.ifEmpty { filteredTracks })
            } else {
                playAll()
            }
            return
        }
        scope.launch {
            runCatching {
                KuroEngine.togglePlayPause()
                playbackState = KuroEngine.getPlaybackState()
            }
        }
    }

    fun seekTo(positionMs: Long) {
        scope.launch {
            runCatching {
                KuroEngine.seekTo(positionMs.coerceAtLeast(0L))
                playbackState = KuroEngine.getPlaybackState()
            }
        }
    }

    fun seekBy(deltaMs: Long) {
        val state = playbackState
        if (state.status == PlayState.STOPPED) return
        val target = (state.positionMs + deltaMs).coerceIn(0L, state.durationMs.coerceAtLeast(0L))
        seekTo(target)
    }

    private fun playbackList(): List<TrackModel> =
        queue.ifEmpty { filteredTracks }

    fun playNext() {
        val list = playbackList()
        if (list.isEmpty()) return
        val curPath = playbackState.currentTrack?.path
        val idx = list.indexOfFirst { it.path == curPath }
        val nextIdx = when {
            shuffleEnabled && list.size > 1 -> {
                var r = Random.nextInt(list.size)
                if (r == idx) r = (r + 1) % list.size
                r
            }
            idx < 0 -> 0
            else -> (idx + 1) % list.size
        }
        playTrack(list[nextIdx], list)
    }

    fun playPrevious() {
        val list = playbackList()
        if (list.isEmpty()) return
        val curPath = playbackState.currentTrack?.path
        val idx = list.indexOfFirst { it.path == curPath }
        val prevIdx = when {
            shuffleEnabled && list.size > 1 -> {
                var r = Random.nextInt(list.size)
                if (r == idx) r = (r - 1 + list.size) % list.size
                r
            }
            idx <= 0 -> list.lastIndex
            else -> idx - 1
        }
        playTrack(list[prevIdx], list)
    }

    private suspend fun handleTrackEnded(path: String?) {
        if (path == null || endedHandledFor == path) return
        endedHandledFor = path
        val list = queue.ifEmpty { tracks }
        if (list.isEmpty()) return
        val idx = list.indexOfFirst { it.path == path }
        when (repeatMode) {
            RepeatMode.ONE -> {
                val target = list.getOrNull(idx) ?: list.first()
                runCatching { startPlayback(target, list) }
            }
            else -> {
                val nextIdx = when {
                    shuffleEnabled && list.size > 1 -> {
                        var r = Random.nextInt(list.size)
                        if (r == idx) r = (r + 1) % list.size
                        r
                    }
                    idx in 0 until list.lastIndex -> idx + 1
                    repeatMode == RepeatMode.ALL -> 0
                    else -> -1
                }
                if (nextIdx >= 0) {
                    runCatching { startPlayback(list[nextIdx], list) }
                }
            }
        }
    }

    private fun isDsdTrack(track: TrackModel?): Boolean {
        if (track == null) return false
        return track.qualityTier == QualityTier.DSD ||
            track.format.equals("DSF", ignoreCase = true) ||
            track.format.equals("DFF", ignoreCase = true)
    }

    private fun onTrackChanged(track: TrackModel) {
        if (lastLoadedTrackPath == track.path) return
        lastLoadedTrackPath = track.path

        val coverBytes = runCatching { KuroEngine.getTrackCoverArt(track.path) }.getOrNull()
        if (coverBytes != null) {
            coverBitmap = decodeCoverImageBitmap(coverBytes)
            coverGradient = extractCoverGradient(coverBytes)
        } else {
            coverBitmap = null
            coverGradient = emptyList()
        }
        accentColor = extractAccentFromGradient(coverGradient, KuroColors.Accent)
        loadLyricsFor(track)
    }

    private fun startPolling() {
        pollingJob?.cancel()
        pollingJob = scope.launch {
            while (isActive) {
                val state = runCatching { KuroEngine.getPlaybackState() }.getOrNull()
                if (state != null) {
                    playbackState = state
                    if (state.currentTrack != null && state.currentTrack.path != lastLoadedTrackPath) {
                        onTrackChanged(state.currentTrack)
                    }
                    if (state.ended && state.status == PlayState.STOPPED) {
                        handleTrackEnded(state.currentTrack?.path)
                    }
                }

                // The LED VU meter reads its own levels once per display frame inside
                // LedVuMeter, so this poll only feeds the seekbar, lyrics highlight and mini
                // player. 80 ms keeps those smooth without recomposing the Now Playing tree
                // 60 times per second.
                when (playbackState.status) {
                    PlayState.PLAYING -> delay(80L)
                    PlayState.PAUSED -> delay(200L)
                    PlayState.STOPPED -> {
                        if (vuLevels != VuSnapshot(-60f, -60f, -60f, -60f)) {
                            vuLevels = VuSnapshot(-60f, -60f, -60f, -60f)
                        }
                        delay(300L)
                    }
                }
            }
        }
    }

    companion object {
        private const val KEY_OUTPUT_DEVICE = "output_device_id"
        private const val KEY_EXCLUSIVE = "output_exclusive"
        private const val KEY_BUFFER = "buffer_preset"
        private const val KEY_DSD_MODE = "dsd_mode"
        private const val KEY_LOCK_VOLUME = "lock_volume_100"
        private const val KEY_TARGET_LANG = "lyrics_target_lang"
        private const val KEY_AUTO_LYRICS = "auto_fetch_lyrics"
        private const val KEY_VU = "vu_enabled"
        private const val KEY_BLUR = "blurred_background"
        private const val KEY_FULLSCREEN = "start_fullscreen"
        private const val KEY_CUSTOM_WINDOW = "custom_window_controls"
        private const val KEY_SHUFFLE = "shuffle"
        private const val KEY_REPEAT = "repeat_mode"
        private const val KEY_EQ_ENABLED = "eq_enabled"
        private const val KEY_EQ_PRESET = "eq_preset"
        private const val KEY_EQ_GAINS = "eq_gains"
        private const val KEY_REPLAYGAIN = "replay_gain_enabled"
    }
}
