package com.archieapps.chatapp.ui.voice

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaRecorder
import android.os.Build
import android.os.SystemClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

private const val SAMPLE_RATE = 44_100
private const val BIT_RATE = 128_000
private const val CHANNELS = 2

class Recording(val file: File, val millis: Long)

class VoiceRecorder(private val context: Context) {
    private val audio = context.getSystemService(AudioManager::class.java)
    private val focus = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION).build())
        .build()
    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private var startedAt = 0L

    suspend fun start(): Boolean = withContext(Dispatchers.IO) {
        discard()
        val target = File.createTempFile("voice", ".m4a", context.cacheDir)
        val created = newRecorder()
        file = target
        recorder = created
        try {
            created.setAudioSource(MediaRecorder.AudioSource.MIC)
            created.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            created.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            created.setAudioSamplingRate(SAMPLE_RATE)
            created.setAudioEncodingBitRate(BIT_RATE)
            created.setAudioChannels(CHANNELS)
            created.setOutputFile(target.path)
            created.prepare()
            audio.requestAudioFocus(focus)
            created.start()
            startedAt = SystemClock.elapsedRealtime()
            true
        } catch (error: Exception) {
            discard()
            if (error is CancellationException) throw error
            if (error !is IOException && error !is RuntimeException) throw error
            false
        }
    }

    suspend fun finish(): Recording? = withContext(Dispatchers.IO) {
        val current = recorder ?: return@withContext null
        val target = file ?: return@withContext null
        val millis = SystemClock.elapsedRealtime() - startedAt
        val complete = try {
            current.stop()
            true
        } catch (_: RuntimeException) {
            false
        }
        release()
        file = null
        if (complete && target.length() > 0) return@withContext Recording(target, millis)
        target.delete()
        null
    }

    suspend fun discard() = withContext(Dispatchers.IO) {
        release()
        file?.delete()
        file = null
    }

    private fun release() {
        recorder?.release()
        recorder = null
        audio.abandonAudioFocusRequest(focus)
    }

    @Suppress("DEPRECATION")
    private fun newRecorder() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) MediaRecorder(context) else MediaRecorder()
}
