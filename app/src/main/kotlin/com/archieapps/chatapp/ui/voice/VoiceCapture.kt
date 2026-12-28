package com.archieapps.chatapp.ui.voice

import android.os.SystemClock
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val MIN_RECORDING = 1_000L

@Stable
class VoiceCapture(
    private val recorder: VoiceRecorder,
    private val scope: CoroutineScope,
    private val vibrate: () -> Unit,
    private val onFailure: () -> Unit,
    private val onRecorded: suspend (Recording) -> Unit,
) {
    private class Hold {
        @Volatile
        var released = false
    }

    private val turn = Mutex()
    private var hold: Hold? = null

    var startedAt by mutableStateOf<Long?>(null)
        private set

    fun press() {
        if (hold != null) return
        val current = Hold()
        hold = current
        scope.launch {
            turn.withLock {
                if (current.released) return@withLock
                if (recorder.start()) {
                    if (!current.released) startedAt = SystemClock.elapsedRealtime()
                    vibrate()
                } else {
                    onFailure()
                }
            }
        }
    }

    fun release(discard: Boolean = false) {
        val current = hold ?: return
        hold = null
        current.released = true
        scope.launch {
            val recording = turn.withLock {
                startedAt = null
                recorder.finish()
            } ?: return@launch
            vibrate()
            if (discard || recording.millis < MIN_RECORDING) recording.file.delete() else onRecorded(recording)
        }
    }
}
