package app.kuroaudio.player.bridge

internal expect fun fetchEngineStatus(): String

/**
 * Multiplatform bridge to the Rust `audio-core` engine via UniFFI.
 */
object KuroEngine {
    fun getStatus(): String = fetchEngineStatus()
}
