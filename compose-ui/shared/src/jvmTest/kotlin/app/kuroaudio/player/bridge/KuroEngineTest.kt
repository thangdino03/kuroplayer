package app.kuroaudio.player.bridge

import app.kuroaudio.player.uniffi.AudioQualityTier
import app.kuroaudio.player.uniffi.PlaybackStatus
import app.kuroaudio.player.uniffi.getLibraryTracks
import app.kuroaudio.player.uniffi.getPlaybackState
import app.kuroaudio.player.uniffi.getVuLevels
import app.kuroaudio.player.uniffi.initLibrary
import app.kuroaudio.player.uniffi.pausePlayback
import app.kuroaudio.player.uniffi.playTrack
import app.kuroaudio.player.uniffi.resumePlayback
import app.kuroaudio.player.uniffi.scanFolder
import app.kuroaudio.player.uniffi.seekTo
import app.kuroaudio.player.uniffi.stopPlayback
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.io.path.createTempDirectory
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class KuroEngineTest {
    @Test
    fun rustEngineReturnsReadyStatus() {
        assertEquals("KuroAudio Engine Ready", KuroEngine.getStatus())
    }

    @Test
    fun uniffiLibraryScanPlaybackAndVuBridgeWork() {
        val root = createTempDirectory("kuro_kotlin_bridge_test").toFile()
        try {
            val musicDir = File(root, "music").apply { mkdirs() }
            val wavFile = File(musicDir, "bridge_test.wav")
            writeTestWav(wavFile, sampleRate = 48_000, frames = 24_000)

            val dbPath = File(root, "library.db")
            initLibrary(dbPath.absolutePath)

            val scanned = scanFolder(musicDir.absolutePath)
            assertEquals(1, scanned.size)
            assertEquals("WAV", scanned[0].format)
            assertEquals(AudioQualityTier.LOSSLESS, scanned[0].qualityTier)
            assertEquals(48_000u, scanned[0].sampleRateHz)

            val cached = getLibraryTracks()
            assertEquals(1, cached.size)

            val track = playTrack(scanned[0].path)
            assertEquals("bridge_test", track.title)
            Thread.sleep(60)

            val state = getPlaybackState()
            assertEquals(PlaybackStatus.PLAYING, state.status)
            assertTrue(state.decoderBackend.isNotEmpty())

            val vu = getVuLevels()
            assertTrue(vu.leftPeakDb > -20.0f)

            pausePlayback()
            assertEquals(PlaybackStatus.PAUSED, getPlaybackState().status)
            resumePlayback()
            assertEquals(PlaybackStatus.PLAYING, getPlaybackState().status)
            seekTo(200u)
            stopPlayback()
            assertEquals(PlaybackStatus.STOPPED, getPlaybackState().status)
        } finally {
            root.deleteRecursively()
        }
    }

    private fun writeTestWav(file: File, sampleRate: Int, frames: Int) {
        val channels = 2
        val bitsPerSample = 16
        val dataBytes = frames * channels * (bitsPerSample / 8)
        val buf = ByteBuffer.allocate(44 + dataBytes).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataBytes)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16)
        buf.putShort(1)
        buf.putShort(channels.toShort())
        buf.putInt(sampleRate)
        buf.putInt(sampleRate * channels * (bitsPerSample / 8))
        buf.putShort((channels * (bitsPerSample / 8)).toShort())
        buf.putShort(bitsPerSample.toShort())
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataBytes)
        for (i in 0 until frames) {
            val s = (sin(2.0 * Math.PI * 440.0 * i / sampleRate) * 16_000.0).toInt().toShort()
            buf.putShort(s)
            buf.putShort(s)
        }
        FileOutputStream(file).use { it.write(buf.array()) }
    }
}
