package app.kuroaudio.player.bridge

import app.kuroaudio.player.uniffi.AudioQualityTier
import app.kuroaudio.player.uniffi.BitPerfectLevel as UniBitPerfectLevel
import app.kuroaudio.player.uniffi.LyricLine
import app.kuroaudio.player.uniffi.PlaybackStatus
import app.kuroaudio.player.uniffi.TrackInfo
import app.kuroaudio.player.uniffi.addToPlaylist
import app.kuroaudio.player.uniffi.addToQueue
import app.kuroaudio.player.uniffi.adjustLyricsOffset
import app.kuroaudio.player.uniffi.clearAndroidUsbDac
import app.kuroaudio.player.uniffi.clearLyricsCache
import app.kuroaudio.player.uniffi.createPlaylist
import app.kuroaudio.player.uniffi.deletePlaylist
import app.kuroaudio.player.uniffi.getEngineStatus
import app.kuroaudio.player.uniffi.getEqState
import app.kuroaudio.player.uniffi.getFolders
import app.kuroaudio.player.uniffi.getLibraryTracks
import app.kuroaudio.player.uniffi.getLyrics
import app.kuroaudio.player.uniffi.getLyricsForSource
import app.kuroaudio.player.uniffi.getLyricsSources
import app.kuroaudio.player.uniffi.getOutputDevices
import app.kuroaudio.player.uniffi.getOutputSettings
import app.kuroaudio.player.uniffi.getPlaybackState
import app.kuroaudio.player.uniffi.getPlaylistTracks
import app.kuroaudio.player.uniffi.getPlaylists
import app.kuroaudio.player.uniffi.getQueue
import app.kuroaudio.player.uniffi.getSetting
import app.kuroaudio.player.uniffi.getTrackCoverArt
import app.kuroaudio.player.uniffi.getVuLevels
import app.kuroaudio.player.uniffi.initLibrary
import app.kuroaudio.player.uniffi.pausePlayback
import app.kuroaudio.player.uniffi.pickFolder
import app.kuroaudio.player.uniffi.playTrack
import app.kuroaudio.player.uniffi.removeFolder
import app.kuroaudio.player.uniffi.removeFromQueue
import app.kuroaudio.player.uniffi.resumePlayback
import app.kuroaudio.player.uniffi.scanFolder
import app.kuroaudio.player.uniffi.seekTo
import app.kuroaudio.player.uniffi.setAndroidUsbDac
import app.kuroaudio.player.uniffi.setDspBypass
import app.kuroaudio.player.uniffi.setEqBandGains
import app.kuroaudio.player.uniffi.setEqEnabled
import app.kuroaudio.player.uniffi.setEqPreset
import app.kuroaudio.player.uniffi.setOutputDevice
import app.kuroaudio.player.uniffi.setOutputSettings
import app.kuroaudio.player.uniffi.setQueue
import app.kuroaudio.player.uniffi.setSetting
import app.kuroaudio.player.uniffi.stopPlayback
import app.kuroaudio.player.uniffi.togglePlayPause
import app.kuroaudio.player.uniffi.translateExistingLyrics
import java.io.File

private fun AudioQualityTier.toModel(): QualityTier = when (this) {
    AudioQualityTier.LOSSLESS -> QualityTier.LOSSLESS
    AudioQualityTier.HI_RES_LOSSLESS -> QualityTier.HI_RES_LOSSLESS
    AudioQualityTier.DSD -> QualityTier.DSD
    AudioQualityTier.LOSSY -> QualityTier.LOSSY
    AudioQualityTier.UNKNOWN -> QualityTier.UNKNOWN
    else -> QualityTier.UNKNOWN
}

private fun UniBitPerfectLevel.toModel(): BitPerfectLevel = when (this) {
    UniBitPerfectLevel.MAX -> BitPerfectLevel.MAX
    UniBitPerfectLevel.NORMAL -> BitPerfectLevel.NORMAL
    UniBitPerfectLevel.LOW -> BitPerfectLevel.LOW
    UniBitPerfectLevel.NONE -> BitPerfectLevel.NONE
    else -> BitPerfectLevel.NONE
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
    dateAddedMs = runCatching { dateAddedMs.toLong() }.getOrDefault(0L),
)

private fun LyricLine.toModel(): LyricLineModel = LyricLineModel(
    timestampMs = timestampMs.toLong(),
    original = original,
    transliteration = transliteration,
    translation = translation,
)

private fun LyricLineModel.toUni(): LyricLine = LyricLine(
    timestampMs = timestampMs.coerceAtLeast(0L).toULong(),
    original = original,
    transliteration = transliteration,
    translation = translation,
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
        bitPerfectLevel = s.bitPerfectLevel.toModel(),
        signalPath = s.signalPath,
        ended = s.ended,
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
    targetLang: String,
    autoTranslate: Boolean,
): LyricsSnapshot {
    val res = getLyrics(
        trackPath,
        title,
        artist,
        album,
        durationMs.coerceAtLeast(0L).toULong(),
        targetLang,
        autoTranslate,
    )
    return LyricsSnapshot(
        lines = res.lines.map { it.toModel() },
        offsetMs = res.offsetMs,
        source = res.source,
        detectedLanguage = res.detectedLanguage,
        targetLanguage = res.targetLanguage,
        hasTranslation = res.hasTranslation,
    )
}

internal actual fun nativeGetLyricsSources(): List<LyricsSourceModel> =
    getLyricsSources().map { LyricsSourceModel(id = it.id, label = it.label) }

internal actual fun nativeGetLyricsForSource(
    trackPath: String,
    title: String,
    artist: String,
    album: String,
    durationMs: Long,
    targetLang: String,
    autoTranslate: Boolean,
    sourceId: String,
): LyricsSnapshot {
    val res = getLyricsForSource(
        trackPath,
        title,
        artist,
        album,
        durationMs.coerceAtLeast(0L).toULong(),
        targetLang,
        autoTranslate,
        sourceId,
    )
    return LyricsSnapshot(
        lines = res.lines.map { it.toModel() },
        offsetMs = res.offsetMs,
        source = res.source,
        detectedLanguage = res.detectedLanguage,
        targetLanguage = res.targetLanguage,
        hasTranslation = res.hasTranslation,
    )
}

internal actual fun nativeTranslateExistingLyrics(
    trackPath: String,
    lines: List<LyricLineModel>,
    offsetMs: Long,
    targetLang: String,
): List<LyricLineModel> =
    translateExistingLyrics(trackPath, lines.map { it.toUni() }, offsetMs, targetLang).map { it.toModel() }

internal actual fun nativeAdjustLyricsOffset(trackPath: String, deltaMs: Long): Long =
    adjustLyricsOffset(trackPath, deltaMs)

internal actual fun nativeClearLyricsCache(trackPath: String) = clearLyricsCache(trackPath)

internal actual fun nativeGetSetting(key: String): String? =
    runCatching { getSetting(key) }.getOrNull()

internal actual fun nativeSetSetting(key: String, value: String) {
    runCatching { setSetting(key, value) }
}

internal actual fun nativeGetQueue(): List<TrackModel> =
    runCatching { getQueue().map { it.toModel() } }.getOrDefault(emptyList())

internal actual fun nativeSetQueue(trackPaths: List<String>) = setQueue(trackPaths)
internal actual fun nativeAddToQueue(trackPath: String) = addToQueue(trackPath)
internal actual fun nativeRemoveFromQueue(trackPath: String) = removeFromQueue(trackPath)

internal actual fun nativeGetPlaylists(): List<PlaylistModel> =
    runCatching {
        getPlaylists().map {
            PlaylistModel(
                id = it.id,
                name = it.name,
                trackCount = it.trackCount.toLong(),
                createdAtMs = it.createdAtMs.toLong(),
            )
        }
    }.getOrDefault(emptyList())

internal actual fun nativeCreatePlaylist(name: String): PlaylistModel {
    val p = createPlaylist(name)
    return PlaylistModel(p.id, p.name, p.trackCount.toLong(), p.createdAtMs.toLong())
}

internal actual fun nativeDeletePlaylist(playlistId: Long) = deletePlaylist(playlistId)
internal actual fun nativeAddToPlaylist(playlistId: Long, trackPath: String) =
    addToPlaylist(playlistId, trackPath)
internal actual fun nativeGetPlaylistTracks(playlistId: Long): List<TrackModel> =
    runCatching { getPlaylistTracks(playlistId).map { it.toModel() } }.getOrDefault(emptyList())

internal actual fun nativeGetOutputDevices(): List<OutputDeviceModel> =
    runCatching {
        getOutputDevices().map {
            OutputDeviceModel(
                id = it.id,
                name = it.name,
                isDefault = it.isDefault,
                isUsbDac = it.isUsbDac,
                isExclusiveCapable = it.isExclusiveCapable,
            )
        }
    }.getOrDefault(emptyList())

internal actual fun nativeGetOutputSettings(): OutputSettingsModel {
    val s = getOutputSettings()
    return OutputSettingsModel(
        deviceId = s.deviceId,
        exclusive = s.exclusive,
        bufferPreset = s.bufferPreset,
        dsdMode = s.dsdMode,
        lockVolume100 = s.lockVolume100,
    )
}

internal actual fun nativeSetOutputDevice(deviceId: String) = setOutputDevice(deviceId)

internal actual fun nativeSetOutputSettings(
    deviceId: String,
    exclusive: Boolean,
    bufferPreset: String,
    dsdMode: String,
    lockVolume100: Boolean,
) = setOutputSettings(deviceId, exclusive, bufferPreset, dsdMode, lockVolume100)

internal actual fun nativePickFolder(): String? = runCatching { pickFolder() }.getOrNull()

internal actual fun nativeGetEqState(): EqStateModel {
    val s = getEqState()
    return EqStateModel(
        enabled = s.enabled,
        preset = s.preset,
        gains = s.gains,
        presets = s.presets,
        bandFreqs = s.bandFreqs,
    )
}

internal actual fun nativeSetEqEnabled(enabled: Boolean) = setEqEnabled(enabled)
internal actual fun nativeSetEqPreset(preset: String) = setEqPreset(preset)
internal actual fun nativeSetEqBandGains(gains: List<Float>) = setEqBandGains(gains)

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
