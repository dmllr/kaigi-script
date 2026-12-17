package com.eillance.kaigiscript.audio

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Process
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Captures 16 kHz mono float PCM from the device microphone in 100 ms chunks on a dedicated
 * high-priority audio thread.
 */
class MicCapture(
    private val sampleRate: Int = 16000,
    private val chunkSamples: Int = 1600,
    private val onChunk: (FloatArray) -> Unit,
    private val onError: (Throwable) -> Unit,
) {
    private val running = AtomicBoolean(false)
    private var thread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start() {
        if (!running.compareAndSet(false, true)) return
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
        )
        val bufferBytes = maxOf(minBuf, chunkSamples * 4 * 8)
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION,
            sampleRate,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_FLOAT,
            bufferBytes,
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            running.set(false)
            onError(IllegalStateException("Failed to initialize AudioRecord"))
            return
        }
        val t = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            try {
                record.startRecording()
                val buf = FloatArray(chunkSamples)
                while (running.get()) {
                    val read = record.read(buf, 0, chunkSamples, AudioRecord.READ_BLOCKING)
                    if (read > 0) {
                        onChunk(buf.copyOf(read))
                    } else if (read < 0) {
                        throw IllegalStateException("AudioRecord.read failed with code $read")
                    }
                }
            } catch (t: Throwable) {
                if (running.get()) onError(t)
            } finally {
                runCatching { record.stop() }
                record.release()
            }
        }, "kaigi-mic-capture")
        thread = t
        t.start()
    }

    fun stop() {
        running.set(false)
        thread?.join(2000L)
        thread = null
    }
}
