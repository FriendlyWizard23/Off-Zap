package io.github.friendlywizard23.offzap.ui.chat

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

/**
 * Plays one voice message or audio file at a time, inline in the chat like WhatsApp does.
 * All methods must be called on the main thread.
 */
class AudioPlayback(private val context: Context, private val scope: CoroutineScope) {
    var currentId by mutableStateOf<Long?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set

    /** The message whose file could not be played. */
    var failedId by mutableStateOf<Long?>(null)
        private set

    private var player: ExoPlayer? = null
    private var ticker: Job? = null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(playing: Boolean) {
            isPlaying = playing
            if (playing) {
                startTicker()
            } else {
                ticker?.cancel()
                update()
            }
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_READY -> update()
                Player.STATE_ENDED -> {
                    // Back to the start, paused, ready to be played again.
                    player?.pause()
                    player?.seekTo(0)
                    positionMs = 0
                }
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            failedId = currentId
            player?.stop()
            currentId = null
            isPlaying = false
            positionMs = 0
        }
    }

    fun toggle(messageId: Long, file: File, knownDurationMs: Long) {
        val p = player ?: createPlayer()
        if (currentId == messageId) {
            if (p.isPlaying) {
                p.pause()
            } else {
                if (p.playbackState == Player.STATE_IDLE) p.prepare()
                p.play()
            }
            return
        }
        currentId = messageId
        failedId = null
        positionMs = 0
        durationMs = knownDurationMs
        p.setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
        p.prepare()
        p.play()
    }

    /** Moves the playing message to [fraction] of its length. */
    fun seek(messageId: Long, fraction: Float) {
        val p = player ?: return
        if (currentId != messageId) return
        val length = p.duration.takeIf { it > 0 } ?: durationMs
        if (length <= 0) return
        p.seekTo((length * fraction.coerceIn(0f, 1f)).toLong())
        positionMs = p.currentPosition
    }

    fun pause() {
        player?.pause()
    }

    fun release() {
        ticker?.cancel()
        player?.let {
            it.removeListener(listener)
            it.release()
        }
        player = null
        currentId = null
        isPlaying = false
    }

    private fun createPlayer(): ExoPlayer =
        ExoPlayer.Builder(context)
            .setAudioAttributes(AudioAttributes.DEFAULT, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
            .also {
                it.addListener(listener)
                player = it
            }

    private fun startTicker() {
        ticker?.cancel()
        ticker = scope.launch {
            while (isActive) {
                update()
                delay(TICK_MS)
            }
        }
    }

    private fun update() {
        val p = player ?: return
        positionMs = p.currentPosition.coerceAtLeast(0)
        val length = p.duration
        if (length > 0) durationMs = length
    }

    private companion object {
        const val TICK_MS = 200L
    }
}
