package app.kuroaudio.player.bridge

enum class QualityTier(val label: String) {
    LOSSLESS("Lossless"),
    HI_RES_LOSSLESS("Hi-Res Lossless"),
    DSD("DSD"),
    LOSSY("Lossy"),
    UNKNOWN("Unknown"),
}

enum class PlayState {
    STOPPED,
    PLAYING,
    PAUSED,
}

enum class BitPerfectLevel {
    MAX,
    NORMAL,
    LOW,
    NONE,
}

data class TrackModel(
    val id: Long,
    val path: String,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long,
    val bitDepth: Int,
    val sampleRateHz: Int,
    val bitrateKbps: Int,
    val channels: Int,
    val format: String,
    val qualityTier: QualityTier,
    val hasCover: Boolean,
    val dateAddedMs: Long = 0L,
)

data class FolderModel(
    val id: Long,
    val path: String,
    val trackCount: Long,
)

data class PlaylistModel(
    val id: Long,
    val name: String,
    val trackCount: Long,
    val createdAtMs: Long,
)

data class PlaybackSnapshot(
    val status: PlayState,
    val currentTrack: TrackModel?,
    val positionMs: Long,
    val durationMs: Long,
    val decoderBackend: String,
    val bitPerfect: Boolean,
    val bitPerfectLevel: BitPerfectLevel = BitPerfectLevel.NONE,
    val signalPath: String,
    val ended: Boolean = false,
)

data class VuSnapshot(
    val leftRmsDb: Float,
    val rightRmsDb: Float,
    val leftPeakDb: Float,
    val rightPeakDb: Float,
)

data class LyricLineModel(
    val timestampMs: Long,
    val original: String,
    val transliteration: String,
    val translation: String,
)

data class LyricsSnapshot(
    val lines: List<LyricLineModel>,
    val offsetMs: Long,
    val source: String,
    val detectedLanguage: String = "und",
    val targetLanguage: String = "vi",
    val hasTranslation: Boolean = false,
)

data class OutputDeviceModel(
    val id: String,
    val name: String,
    val isDefault: Boolean,
    val isUsbDac: Boolean,
    val isExclusiveCapable: Boolean,
)

data class OutputSettingsModel(
    val deviceId: String,
    val exclusive: Boolean,
    val bufferPreset: String,
    val dsdMode: String,
    val lockVolume100: Boolean,
)

data class EqStateModel(
    val enabled: Boolean,
    val preset: String,
    val gains: List<Float>,
    val presets: List<String>,
    val bandFreqs: List<Float>,
)

internal expect fun nativeGetEngineStatus(): String
internal expect fun nativeInitLibrary(dbPath: String)
internal expect fun nativeScanFolder(folderPath: String): List<TrackModel>
internal expect fun nativeRemoveFolder(folderPath: String)
internal expect fun nativeGetFolders(): List<FolderModel>
internal expect fun nativeGetLibraryTracks(): List<TrackModel>
internal expect fun nativeGetTrackCoverArt(trackPath: String): ByteArray?
internal expect fun nativePlayTrack(trackPath: String): TrackModel
internal expect fun nativePause()
internal expect fun nativeResume()
internal expect fun nativeTogglePlayPause()
internal expect fun nativeStop()
internal expect fun nativeSeekTo(positionMs: Long)
internal expect fun nativeGetPlaybackState(): PlaybackSnapshot
internal expect fun nativeGetVuLevels(): VuSnapshot
internal expect fun nativeSetDspBypass(eqEnabled: Boolean, replayGainEnabled: Boolean, digitalVolumePercent: Int)
internal expect fun nativeSetAndroidUsbDac(
    fd: Int,
    endpointOut: Int,
    maxPacketSize: Int,
    deviceName: String,
    sampleRateHz: Int,
    bitDepth: Int,
)
internal expect fun nativeClearAndroidUsbDac()
data class LyricsSourceModel(
    val id: String,
    val label: String,
)

internal expect fun nativeGetLyrics(
    trackPath: String,
    title: String,
    artist: String,
    album: String,
    durationMs: Long,
    targetLang: String,
    autoTranslate: Boolean,
): LyricsSnapshot
internal expect fun nativeGetLyricsSources(): List<LyricsSourceModel>
internal expect fun nativeGetLyricsForSource(
    trackPath: String,
    title: String,
    artist: String,
    album: String,
    durationMs: Long,
    targetLang: String,
    autoTranslate: Boolean,
    sourceId: String,
): LyricsSnapshot
internal expect fun nativeTranslateExistingLyrics(
    trackPath: String,
    lines: List<LyricLineModel>,
    offsetMs: Long,
    targetLang: String,
): List<LyricLineModel>
internal expect fun nativeAdjustLyricsOffset(trackPath: String, deltaMs: Long): Long
internal expect fun nativeClearLyricsCache(trackPath: String)

internal expect fun nativeGetSetting(key: String): String?
internal expect fun nativeSetSetting(key: String, value: String)

internal expect fun nativeGetQueue(): List<TrackModel>
internal expect fun nativeSetQueue(trackPaths: List<String>)
internal expect fun nativeAddToQueue(trackPath: String)
internal expect fun nativeRemoveFromQueue(trackPath: String)

internal expect fun nativeGetPlaylists(): List<PlaylistModel>
internal expect fun nativeCreatePlaylist(name: String): PlaylistModel
internal expect fun nativeDeletePlaylist(playlistId: Long)
internal expect fun nativeAddToPlaylist(playlistId: Long, trackPath: String)
internal expect fun nativeGetPlaylistTracks(playlistId: Long): List<TrackModel>

internal expect fun nativeGetOutputDevices(): List<OutputDeviceModel>
internal expect fun nativeGetOutputSettings(): OutputSettingsModel
internal expect fun nativeSetOutputDevice(deviceId: String)
internal expect fun nativeSetOutputSettings(
    deviceId: String,
    exclusive: Boolean,
    bufferPreset: String,
    dsdMode: String,
    lockVolume100: Boolean,
)
internal expect fun nativePickFolder(): String?

internal expect fun nativeGetEqState(): EqStateModel
internal expect fun nativeSetEqEnabled(enabled: Boolean)
internal expect fun nativeSetEqPreset(preset: String)
internal expect fun nativeSetEqBandGains(gains: List<Float>)

expect fun defaultLibraryDbPath(): String
expect fun loadVuMeterEnabled(dbPath: String): Boolean
expect fun saveVuMeterEnabled(dbPath: String, enabled: Boolean)

/**
 * Multiplatform bridge to the Rust `audio-core` engine via UniFFI.
 */
object KuroEngine {
    fun getStatus(): String = nativeGetEngineStatus()
    fun initLibrary(dbPath: String) = nativeInitLibrary(dbPath)
    fun scanFolder(folderPath: String): List<TrackModel> = nativeScanFolder(folderPath)
    fun removeFolder(folderPath: String) = nativeRemoveFolder(folderPath)
    fun getFolders(): List<FolderModel> = nativeGetFolders()
    fun getLibraryTracks(): List<TrackModel> = nativeGetLibraryTracks()
    fun getTrackCoverArt(trackPath: String): ByteArray? = nativeGetTrackCoverArt(trackPath)
    fun playTrack(trackPath: String): TrackModel = nativePlayTrack(trackPath)
    fun pause() = nativePause()
    fun resume() = nativeResume()
    fun togglePlayPause() = nativeTogglePlayPause()
    fun stop() = nativeStop()
    fun seekTo(positionMs: Long) = nativeSeekTo(positionMs)
    fun getPlaybackState(): PlaybackSnapshot = nativeGetPlaybackState()
    fun getVuLevels(): VuSnapshot = nativeGetVuLevels()
    fun setDspBypass(eqEnabled: Boolean, replayGainEnabled: Boolean, digitalVolumePercent: Int) =
        nativeSetDspBypass(eqEnabled, replayGainEnabled, digitalVolumePercent)
    fun setAndroidUsbDac(
        fd: Int,
        endpointOut: Int,
        maxPacketSize: Int,
        deviceName: String,
        sampleRateHz: Int,
        bitDepth: Int,
    ) = nativeSetAndroidUsbDac(fd, endpointOut, maxPacketSize, deviceName, sampleRateHz, bitDepth)
    fun clearAndroidUsbDac() = nativeClearAndroidUsbDac()
    fun getLyrics(
        trackPath: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        targetLang: String,
        autoTranslate: Boolean,
    ): LyricsSnapshot = nativeGetLyrics(trackPath, title, artist, album, durationMs, targetLang, autoTranslate)
    fun getLyricsSources(): List<LyricsSourceModel> = nativeGetLyricsSources()
    fun getLyricsForSource(
        trackPath: String,
        title: String,
        artist: String,
        album: String,
        durationMs: Long,
        targetLang: String,
        autoTranslate: Boolean,
        sourceId: String,
    ): LyricsSnapshot = nativeGetLyricsForSource(
        trackPath,
        title,
        artist,
        album,
        durationMs,
        targetLang,
        autoTranslate,
        sourceId,
    )
    fun translateExistingLyrics(
        trackPath: String,
        lines: List<LyricLineModel>,
        offsetMs: Long,
        targetLang: String,
    ): List<LyricLineModel> = nativeTranslateExistingLyrics(trackPath, lines, offsetMs, targetLang)
    fun adjustLyricsOffset(trackPath: String, deltaMs: Long): Long =
        nativeAdjustLyricsOffset(trackPath, deltaMs)
    fun clearLyricsCache(trackPath: String) = nativeClearLyricsCache(trackPath)

    fun getSetting(key: String, default: String? = null): String? =
        nativeGetSetting(key) ?: default
    fun setSetting(key: String, value: String) = nativeSetSetting(key, value)

    fun getQueue(): List<TrackModel> = nativeGetQueue()
    fun setQueue(trackPaths: List<String>) = nativeSetQueue(trackPaths)
    fun addToQueue(trackPath: String) = nativeAddToQueue(trackPath)
    fun removeFromQueue(trackPath: String) = nativeRemoveFromQueue(trackPath)

    fun getPlaylists(): List<PlaylistModel> = nativeGetPlaylists()
    fun createPlaylist(name: String): PlaylistModel = nativeCreatePlaylist(name)
    fun deletePlaylist(playlistId: Long) = nativeDeletePlaylist(playlistId)
    fun addToPlaylist(playlistId: Long, trackPath: String) = nativeAddToPlaylist(playlistId, trackPath)
    fun getPlaylistTracks(playlistId: Long): List<TrackModel> = nativeGetPlaylistTracks(playlistId)

    fun getOutputDevices(): List<OutputDeviceModel> = nativeGetOutputDevices()
    fun getOutputSettings(): OutputSettingsModel = nativeGetOutputSettings()
    fun setOutputDevice(deviceId: String) = nativeSetOutputDevice(deviceId)
    fun setOutputSettings(
        deviceId: String,
        exclusive: Boolean,
        bufferPreset: String,
        dsdMode: String,
        lockVolume100: Boolean,
    ) = nativeSetOutputSettings(deviceId, exclusive, bufferPreset, dsdMode, lockVolume100)
    fun pickFolder(): String? = nativePickFolder()

    fun getEqState(): EqStateModel = nativeGetEqState()
    fun setEqEnabled(enabled: Boolean) = nativeSetEqEnabled(enabled)
    fun setEqPreset(preset: String) = nativeSetEqPreset(preset)
    fun setEqBandGains(gains: List<Float>) = nativeSetEqBandGains(gains)
}
