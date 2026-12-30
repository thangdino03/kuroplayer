package app.kuroaudio.player.ui.theme

/** True only on the Windows desktop build (custom undecorated title bar). */
expect val isWindowsPlatform: Boolean

/** True on desktop (JVM) builds, false on Android. */
expect val isDesktopPlatform: Boolean

/** Platform UI hooks filled in by Main.kt (desktop) or MainActivity.kt (Android). */
object KuroWindowBridge {
    var minimize: (() -> Unit)? = null
    var toggleMaximize: (() -> Unit)? = null
    var close: (() -> Unit)? = null
    var dragBy: ((Float, Float) -> Unit)? = null
    var setFullscreen: ((Boolean) -> Unit)? = null
    var setKeepScreenOn: ((Boolean) -> Unit)? = null
    var applyCustomControls: ((Boolean) -> Unit)? = null
    var pickFolder: ((String?) -> Unit) -> Unit = { callback -> callback(null) }
}
