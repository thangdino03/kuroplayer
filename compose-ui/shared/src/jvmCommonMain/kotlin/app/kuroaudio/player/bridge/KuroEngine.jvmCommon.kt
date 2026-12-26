package app.kuroaudio.player.bridge

import app.kuroaudio.player.uniffi.AudioQualityTier
import app.kuroaudio.player.uniffi.PlaybackStatus
import app.kuroaudio.player.uniffi.TrackInfo
import app.kuroaudio.player.uniffi.adjustLyricsOffset
import app.kuroaudio.player.uniffi.clearAndroidUsbDac
import app.kuroaudio.player.uniffi.getEngineStatus
import app.kuroaudio.player.uniffi.getFolders
import app.kuroaudio.player.uniffi.getLibraryTracks
import app.kuroaudio.player.uniffi.getLyrics
import app.kuroaudio.player.uniffi.getPlaybackState
import app.kuroaudio.player.uniffi.getTrackCoverArt
import app.kuroaudio.player.uniffi.getVuLevels
import app.kuroaudio.player.uniffi.initLibrary
import app.kuroaudio.player.uniffi.pausePlayback
import app.kuroaudio.player.uniffi.playTrack
import app.kuroaudio.player.uniffi.removeFolder
import app.kuroaudio.player.uniffi.resumePlayback
import app.kuroaudio.player.uniffi.scanFolder
import app.kuroaudio.player.uniffi.seekTo
import app.kuroaudio.player.uniffi.setAndroidUsbDac
import app.kuroaudio.player.uniffi.setDspBypass
import app.kuroaudio.player.uniffi.stopPlayback
import app.kuroaudio.player.uniffi.togglePlayPause
import java.io.File

private fun AudioQualityTier.toModel(): QualityTier = when (this) {
    AudioQualityTier.LOSSLESS -> QualityTier.LOSSLESS
    AudioQualityTier.HI_RES_LOSSLESS -> QualityTier.HI_RES_LOSSLESS
    AudioQualityTier.DSD -> QualityTier.DSD
    AudioQualityTier.LOSSY -> QualityTier.LOSSY
    AudioQualityTier.UNKNOWN -> QualityTier.UNKNOWN
}

private fun TrackInfo.toModel(): TrackModel = TrackModel(
    id = id,
    path = path,
    title = title,
    artist = artist,
    album = album,
    durationMs = durationMs.toLong(),
    bitDepth = bitDepth.toInt(),
    sampleRateHz = sampleRateHz.toInt(),
    bitrateKbps = bitrateKbps.toInt(),
    channels = channels.toInt(),
    format = format,
    qualityTier = qualityTier.toModel(),
    hasCover = hasCover,
)

internal actual fun nativeGetEngineStatus(): String = getEngineStatus()
internal actual fun nativeInitLibrary(dbPath: String) = initLibrary(dbPath)
internal actual fun nativeScanFolder(folderPath: String): List<TrackModel> =
    scanFolder(folderPath).map { it.toModel() }
internal actual fun nativeRemoveFolder(folderPath: String) = removeFolder(folderPath)
internal actual fun nativeGetFolders(): List<FolderModel> =
    getFolders().map { FolderModel(id = it.id, path = it.path, trackCount = it.trackCount.toLong()) }
internal actual fun nativeGetLibraryTracks(): List<TrackModel> =
    getLibraryTracks().map { it.toModel() }
internal actual fun nativeGetTrackCoverArt(trackPath: String): ByteArray? =
    getTrackCoverArt(trackPath)
internal actual fun nativePlayTrack(trackPath: String): TrackModel =
    playTrack(trackPath).toModel()
internal actual fun nativePause() = pausePlayback()
internal actual fun nativeResume() = resumePlayback()
internal actual fun nativeTogglePlayPause() = togglePlayPause()
internal actual fun nativeStop() = stopPlayback()
internal actual fun nativeSeekTo(positionMs: Long) = seekTo(positionMs.coerceAtLeast(0L).toULong())

internal actual fun nativeGetPlaybackState(): PlaybackSnapshot {
    val s = getPlaybackState()
    val st = when (s.status) {
        PlaybackStatus.STOPPED -> PlayState.STOPPED
        PlaybackStatus.PLAYING -> PlayState.PLAYING
        PlaybackStatus.PAUSED -> PlayState.PAUSED
    }
    return PlaybackSnapshot(
        status = st,
        currentTrack = s.currentTrack?.toModel(),
        positionMs = s.positionMs.toLong(),
        durationMs = s.durationMs.toLong(),
        decoderBackend = s.decoderBackend,
        bitPerfect = s.bitPerfect,
        signalPath = s.signalPath,
    )
}

internal actual fun nativeGetVuLevels(): VuSnapshot {
    val v = getVuLevels()
    return VuSnapshot(
        leftRmsDb = v.leftRmsDb,
        rightRmsDb = v.rightRmsDb,
        leftPeakDb = v.leftPeakDb,
        rightPeakDb = v.rightPeakDb,
    )
}

internal actual fun nativeSetDspBypass(
    eqEnabled: Boolean,
    replayGainEnabled: Boolean,
    digitalVolumePercent: Int,
) = setDspBypass(eqEnabled, replayGainEnabled, digitalVolumePercent.coerceIn(0, 100).toUByte())

internal actual fun nativeSetAndroidUsbDac(
    fd: Int,
    endpointOut: Int,
    maxPacketSize: Int,
    deviceName: String,
    sampleRateHz: Int,
    bitDepth: Int,
) = setAndroidUsbDac(
    fd = fd,
    endpointOut = endpointOut.toUByte(),
    maxPacketSize = maxPacketSize.toUInt(),
    deviceName = deviceName,
    sampleRateHz = sampleRateHz.toUInt(),
    bitDepth = bitDepth.toUInt(),
)

internal actual fun nativeClearAndroidUsbDac() = clearAndroidUsbDac()

internal actual fun nativeGetLyrics(
    trackPath: String,
    title: String,
    artist: String,
    album: String,
    durationMs: Long,
): LyricsSnapshot {
    val res = getLyrics(trackPath, title, artist, album, durationMs.coerceAtLeast(0L).toULong())
    return LyricsSnapshot(
        lines = res.lines.map {
            LyricLineModel(
                timestampMs = it.timestampMs.toLong(),
                original = it.original,
                transliteration = it.transliteration,
                translation = it.translation,
            )
        },
        offsetMs = res.offsetMs,
        source = res.source,
    )
}

internal actual fun nativeAdjustLyricsOffset(trackPath: String, deltaMs: Long): Long =
    adjustLyricsOffset(trackPath, deltaMs)

actual fun defaultLibraryDbPath(): String {
    val home = System.getProperty("user.home") ?: "."
    val dir = File(home, ".kuroaudio")
    if (!dir.exists()) dir.mkdirs()
    return File(dir, "kuroaudio_library.db").absolutePath
}

actual fun loadVuMeterEnabled(dbPath: String): Boolean = runCatching {
    val prefFile = File(File(dbPath).parentFile ?: File("."), "vu_enabled.txt")
    if (prefFile.isFile) prefFile.readText().trim().toBooleanStrictOrNull() ?: true else true
}.getOrDefault(true)

actual fun saveVuMeterEnabled(dbPath: String, enabled: Boolean) {
    runCatching {
        val prefFile = File(File(dbPath).parentFile ?: File("."), "vu_enabled.txt")
        prefFile.parentFile?.mkdirs()
        prefFile.writeText(enabled.toString())
    }
}
