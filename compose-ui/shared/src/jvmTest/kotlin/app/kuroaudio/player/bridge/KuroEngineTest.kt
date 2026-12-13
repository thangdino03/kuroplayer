package app.kuroaudio.player.bridge

import kotlin.test.Test
import kotlin.test.assertEquals

class KuroEngineTest {
    @Test
    fun rustEngineReturnsReadyStatus() {
        assertEquals("KuroAudio Engine Ready", KuroEngine.getStatus())
    }
}
