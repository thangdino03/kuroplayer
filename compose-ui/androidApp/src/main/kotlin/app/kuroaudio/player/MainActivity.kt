package app.kuroaudio.player

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.provider.DocumentsContract
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import app.kuroaudio.player.ui.KuroApp
import app.kuroaudio.player.ui.theme.KuroWindowBridge
import java.io.File

class MainActivity : ComponentActivity() {
    private var usbDacManager: UsbDacManager? = null
    private var mediaSession: PlaybackMediaSession? = null
    private var folderPickerCallback: ((String?) -> Unit)? = null
    private var immersive = false

    private val folderPickerLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        val cb = folderPickerCallback
        folderPickerCallback = null
        cb?.invoke(uri?.let { uriToFolderPath(it) })
    }

    private val storagePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { _ ->
        folderPickerLauncher.launch(null)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.rgb(0x0E, 0x0E, 0x10)),
            navigationBarStyle = SystemBarStyle.dark(Color.rgb(0x0E, 0x0E, 0x10)),
        )

        usbDacManager = UsbDacManager(this).also { it.start() }
        mediaSession = PlaybackMediaSession(this)

        KuroWindowBridge.pickFolder = { callback ->
            folderPickerCallback = callback
            val permission = if (Build.VERSION.SDK_INT >= 33) {
                Manifest.permission.READ_MEDIA_AUDIO
            } else {
                Manifest.permission.READ_EXTERNAL_STORAGE
            }
            if (ContextCompat.checkSelfPermission(this, permission) == PackageManager.PERMISSION_GRANTED) {
                folderPickerLauncher.launch(null)
            } else {
                storagePermissionLauncher.launch(arrayOf(permission))
            }
        }
        KuroWindowBridge.setFullscreen = { enabled ->
            runOnUiThread { applyImmersive(enabled) }
        }
        KuroWindowBridge.setKeepScreenOn = { keepOn ->
            runOnUiThread {
                if (keepOn) {
                    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                } else {
                    window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                }
            }
        }

        val dbPath = File(filesDir, "kuroaudio_library.db").absolutePath
        setContent {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(ComposeColor(0xFF0E0E10))
                    .navigationBarsPadding(),
            ) {
                KuroApp(dbPath = dbPath)
            }
        }
    }

    /** Converts a SAF tree URI into a filesystem path the Rust library scanner can walk. */
    private fun uriToFolderPath(uri: Uri): String? {
        return try {
            val docId = DocumentsContract.getTreeDocumentId(uri)
            val parts = docId.split(':', limit = 2)
            if (parts.size < 2) return null
            val volume = parts[0]
            val rel = parts[1].trim('/')
            val base = when {
                volume.equals("primary", ignoreCase = true) ->
                    Environment.getExternalStorageDirectory().absolutePath
                volume.equals("home", ignoreCase = true) ->
                    "${Environment.getExternalStorageDirectory().absolutePath}/Documents"
                else -> "/storage/$volume"
            }
            if (rel.isEmpty()) base else "$base/$rel"
        } catch (t: Throwable) {
            null
        }
    }

    private fun applyImmersive(enabled: Boolean) {
        immersive = enabled
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (enabled) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    override fun onDestroy() {
        KuroWindowBridge.setFullscreen = null
        KuroWindowBridge.setKeepScreenOn = null
        KuroWindowBridge.pickFolder = { callback -> callback(null) }
        usbDacManager?.stop()
        mediaSession?.release()
        super.onDestroy()
    }
}
