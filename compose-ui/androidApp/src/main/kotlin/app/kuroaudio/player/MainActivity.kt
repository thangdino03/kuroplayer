package app.kuroaudio.player

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import app.kuroaudio.player.ui.KuroApp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.rgb(0x0E, 0x0E, 0x10)),
            navigationBarStyle = SystemBarStyle.dark(Color.rgb(0x0E, 0x0E, 0x10)),
        )
        setContent {
            KuroApp()
        }
    }
}
