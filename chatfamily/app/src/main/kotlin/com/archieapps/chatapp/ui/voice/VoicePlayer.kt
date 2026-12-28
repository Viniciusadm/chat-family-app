package com.archieapps.chatapp.ui.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException

private const val TICK = 200L
private const val LOAD_TIMEOUT = 8_000L
private const val NEARLY_OVER = 50

val VoiceRates = listOf(1f, 1.5f, 2f)

@Stable
class VoicePlayer(
    context: Context,
    private val scope: CoroutineScope,
    private val find: suspend (messageId: String) -> String?,
    private val next: (messageId: String) -> String?,
    private val onUnavailable: () -> Unit,
) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val attributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
        .setAudioAttributes(attributes)
        .setOnAudioFocusChangeListener({ if (it < 0) pause() }, Handler(Looper.getMainLooper()))
        .build()
    private val positions = mutableStateMapOf<String, Int>()
    private val durations = mutableStateMapOf<String, Int>()
    private var player: MediaPlayer? = null
    private var loadedId: String? = null
    private var starting: Job? = null
    private var ticking: Job? = null

    var loadingId by mutableStateOf<String?>(null)
        private set
    var playingId by mutableStateOf<String?>(null)
        private set
    var rate by mutableFloatStateOf(VoiceRates.first())
        private set

    fun position(messageId: String): Int = positions[messageId] ?: 0

    fun duration(messageId: String): Int? = durations[messageId]

    fun toggle(messageId: String) {
        if (playingId == messageId) pause() else play(messageId)
    }

    fun changeRate() {
        rate = VoiceRates[(VoiceRates.indexOf(rate) + 1) % VoiceRates.size]
        if (playingId != null) player?.applyRate()
    }

    fun seek(messageId: String, millis: Int) {
        positions[messageId] = millis
        if (loadedId == messageId) player?.seekTo(millis.toLong(), MediaPlayer.SEEK_CLOSEST)
    }

    fun pause() {
        starting?.cancel()
        loadingId = null
        ticking?.cancel()
        val id = playingId ?: return
        playingId = null
        player?.run {
            pause()
            positions[id] = currentPosition
        }
        audio.abandonAudioFocusRequest(focus)
    }

    fun release() {
        pause()
        unload()
    }

    private fun play(messageId: String) {
        pause()
        if (loadedId == messageId) return resume(messageId)
        unload()
        loadingId = messageId
        starting = scope.launch {
            val path = withTimeoutOrNull(LOAD_TIMEOUT) { find(messageId) }
            if (path == null || !load(messageId, path)) {
                audio.abandonAudioFocusRequest(focus)
                loadingId = null
                return@launch onUnavailable()
            }
            loadingId = null
            resume(messageId)
        }
    }

    private suspend fun load(messageId: String, path: String): Boolean {
        val created = MediaPlayer()
        try {
            created.setAudioAttributes(attributes)
            withContext(Dispatchers.IO) {
                created.setDataSource(path)
                created.prepare()
            }
        } catch (error: Exception) {
            created.release()
            if (error is CancellationException) throw error
            if (error is IOException || error is IllegalStateException) return false
            throw error
        }
        created.setOnCompletionListener { finished(messageId) }
        created.setOnErrorListener { _, _, _ ->
            pause()
            unload()
            onUnavailable()
            true
        }
        if (created.duration > 0) durations[messageId] = created.duration
        player = created
        loadedId = messageId
        return true
    }

    private fun resume(messageId: String) {
        val current = player ?: return
        val start = position(messageId).takeIf { it < current.duration - NEARLY_OVER } ?: 0
        positions[messageId] = start
        if (audio.requestAudioFocus(focus) != AudioManager.AUDIOFOCUS_REQUEST_GRANTED) return
        current.seekTo(start.toLong(), MediaPlayer.SEEK_CLOSEST)
        current.start()
        current.applyRate()
        playingId = messageId
        ticking = scope.launch {
            while (true) {
                delay(TICK)
                positions[messageId] = current.currentPosition
            }
        }
    }

    private fun finished(messageId: String) {
        if (playingId != messageId) return
        ticking?.cancel()
        playingId = null
        positions[messageId] = durations[messageId] ?: 0
        val following = next(messageId)
        if (following != null) play(following) else audio.abandonAudioFocusRequest(focus)
    }

    private fun MediaPlayer.applyRate() {
        playbackParams = playbackParams.setSpeed(rate)
    }

    private fun unload() {
        player?.release()
        player = null
        loadedId = null
    }
}
