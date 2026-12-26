package app.kuroaudio.player

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.kuroaudio.player.ui.KuroApp
import java.io.File

class MainActivity : ComponentActivity() {
    private var usbDacManager: UsbDacManager? = null
    private var mediaSession: PlaybackMediaSession? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.rgb(0x0E, 0x0E, 0x10)),
            navigationBarStyle = SystemBarStyle.dark(Color.rgb(0x0E, 0x0E, 0x10)),
        )

        usbDacManager = UsbDacManager(this).also { it.start() }
        mediaSession = PlaybackMediaSession(this)

        val dbPath = File(filesDir, "kuroaudio_library.db").absolutePath
        setContent {
            KuroApp(dbPath = dbPath)
        }
    }

    override fun onDestroy() {
        usbDacManager?.stop()
        mediaSession?.release()
        super.onDestroy()
    }
}
