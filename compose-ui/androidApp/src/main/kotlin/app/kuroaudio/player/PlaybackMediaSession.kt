package app.kuroaudio.player

import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import app.kuroaudio.player.bridge.KuroEngine
import app.kuroaudio.player.bridge.PlayState
import app.kuroaudio.player.bridge.PlaybackSnapshot

/**
 * Integrates Android `MediaSession` for lock-screen and notification playback controls.
 */
class PlaybackMediaSession(context: Context) {

    private val session = MediaSession(context, "KuroAudioMediaSession").apply {
        setCallback(object : MediaSession.Callback() {
            override fun onPlay() {
                KuroEngine.resume()
            }

            override fun onPause() {
                KuroEngine.pause()
            }

            override fun onStop() {
                KuroEngine.stop()
            }

            override fun onSeekTo(pos: Long) {
                KuroEngine.seekTo(pos)
            }
        })
        isActive = true
    }

    fun update(snapshot: PlaybackSnapshot) {
        val stateCode = when (snapshot.status) {
            PlayState.PLAYING -> PlaybackState.STATE_PLAYING
            PlayState.PAUSED -> PlaybackState.STATE_PAUSED
            PlayState.STOPPED -> PlaybackState.STATE_STOPPED
        }
        val actions = PlaybackState.ACTION_PLAY or
            PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or
            PlaybackState.ACTION_STOP or
            PlaybackState.ACTION_SEEK_TO

        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(actions)
                .setState(stateCode, snapshot.positionMs, 1.0f)
                .build(),
        )

        snapshot.currentTrack?.let { track ->
            session.setMetadata(
                MediaMetadata.Builder()
                    .putString(MediaMetadata.METADATA_KEY_TITLE, track.title)
                    .putString(MediaMetadata.METADATA_KEY_ARTIST, track.artist)
                    .putString(MediaMetadata.METADATA_KEY_ALBUM, track.album)
                    .putLong(MediaMetadata.METADATA_KEY_DURATION, track.durationMs)
                    .build(),
            )
        }
    }

    fun release() {
        session.isActive = false
        session.release()
    }
}
