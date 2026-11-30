package com.fcitx5sensevoice

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.math.max

class PcmAudioRecorder(
    private val onStateChanged: (AudioRecorderState) -> Unit,
    private val onError: (Throwable) -> Unit,
) : AudioRecorder {
    @Volatile
    override var state: AudioRecorderState = AudioRecorderState.IDLE
        private set

    private val stopRequested = AtomicBoolean(false)

    @Volatile
    private var activeRecorder: AudioRecord? = null

    @Synchronized
    override fun start(onAudio: (ShortArray) -> Unit) {
        if (state !in setOf(AudioRecorderState.IDLE, AudioRecorderState.ERROR)) return
        stopRequested.set(false)
        updateState(AudioRecorderState.STARTING)
        thread(name = "fcitx5-sensevoice-audio") {
            record(onAudio)
        }
    }

    @Synchronized
    override fun stop() {
        if (state !in setOf(AudioRecorderState.STARTING, AudioRecorderState.RECORDING)) return
        stopRequested.set(true)
        updateState(AudioRecorderState.STOPPING)
        runCatching { activeRecorder?.stop() }
    }

    override fun release() {
        stopRequested.set(true)
        runCatching { activeRecorder?.stop() }
    }

    @SuppressLint("MissingPermission")
    private fun record(onAudio: (ShortArray) -> Unit) {
        var recorder: AudioRecord? = null
        var failure: Throwable? = null
        try {
            val minBufferBytes = AudioRecord.getMinBufferSize(
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            )
            if (minBufferBytes <= 0) {
                throw IOException("AudioRecord configuration failed: ${diagnostics(minBufferBytes = minBufferBytes)}")
            }

            val bufferSamples = max(minBufferBytes / Short.SIZE_BYTES, SAMPLES_PER_CHUNK)
            recorder = AudioRecord(
                MediaRecorder.AudioSource.VOICE_RECOGNITION,
                SAMPLE_RATE,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                bufferSamples * Short.SIZE_BYTES,
            )
            activeRecorder = recorder
            if (recorder.state != AudioRecord.STATE_INITIALIZED) {
                throw IOException("AudioRecord initialization failed: ${diagnostics(recorder, minBufferBytes)}")
            }

            if (!stopRequested.get()) {
                recorder.startRecording()
                if (recorder.recordingState != AudioRecord.RECORDSTATE_RECORDING) {
                    throw IOException("AudioRecord did not start: ${diagnostics(recorder, minBufferBytes)}")
                }
                synchronized(this) {
                    if (!stopRequested.get()) updateState(AudioRecorderState.RECORDING)
                }
            }

            val buffer = ShortArray(SAMPLES_PER_CHUNK)
            while (!stopRequested.get()) {
                val read = recorder.read(buffer, 0, buffer.size, AudioRecord.READ_BLOCKING)
                when {
                    read > 0 -> onAudio(buffer.copyOf(read))

                    read < 0 && !stopRequested.get() -> {
                        throw IOException("AudioRecord.read failed: code=$read ${diagnostics(recorder, minBufferBytes)}")
                    }
                }
            }
        } catch (error: Throwable) {
            if (!stopRequested.get()) failure = error
        } finally {
            activeRecorder = null
            runCatching {
                if (recorder?.recordingState == AudioRecord.RECORDSTATE_RECORDING) recorder.stop()
            }
            runCatching { recorder?.release() }
        }
        synchronized(this) {
            if (failure == null || stopRequested.get()) {
                updateState(AudioRecorderState.IDLE)
            } else {
                updateState(AudioRecorderState.ERROR)
                onError(failure)
            }
        }
    }

    private fun updateState(newState: AudioRecorderState) {
        state = newState
        onStateChanged(newState)
    }

    private fun diagnostics(recorder: AudioRecord? = null, minBufferBytes: Int? = null): String =
        "sampleRate=$SAMPLE_RATE channel=mono encoding=pcm16 " +
            "minBufferBytes=${minBufferBytes ?: "unknown"} " +
            "audioRecordState=${recorder?.state ?: "unavailable"} " +
            "recordingState=${recorder?.recordingState ?: "unavailable"}"

    private companion object {
        const val SAMPLE_RATE = ASR_SAMPLE_RATE
        const val SAMPLES_PER_CHUNK = SAMPLE_RATE / 10
    }
}
