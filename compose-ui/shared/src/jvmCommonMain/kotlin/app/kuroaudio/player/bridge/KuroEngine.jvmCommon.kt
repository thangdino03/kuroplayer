package app.kuroaudio.player.bridge

import app.kuroaudio.player.uniffi.getEngineStatus

internal actual fun fetchEngineStatus(): String = getEngineStatus()
