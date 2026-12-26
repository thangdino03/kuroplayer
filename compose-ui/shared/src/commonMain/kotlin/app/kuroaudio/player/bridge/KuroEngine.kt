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
)

data class FolderModel(
    val id: Long,
    val path: String,
    val trackCount: Long,
)

data class PlaybackSnapshot(
    val status: PlayState,
    val currentTrack: TrackModel?,
    val positionMs: Long,
    val durationMs: Long,
    val decoderBackend: String,
    val bitPerfect: Boolean,
    val signalPath: String,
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
internal expect fun nativeGetLyrics(
    trackPath: String,
    title: String,
    artist: String,
    album: String,
    durationMs: Long,
): LyricsSnapshot
internal expect fun nativeAdjustLyricsOffset(trackPath: String, deltaMs: Long): Long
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
    ): LyricsSnapshot = nativeGetLyrics(trackPath, title, artist, album, durationMs)
    fun adjustLyricsOffset(trackPath: String, deltaMs: Long): Long =
        nativeAdjustLyricsOffset(trackPath, deltaMs)
}
