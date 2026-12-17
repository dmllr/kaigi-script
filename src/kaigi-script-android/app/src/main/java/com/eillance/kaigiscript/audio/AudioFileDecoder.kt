package com.eillance.kaigiscript.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Decodes any Android-supported audio URI into 16 kHz mono float chunks. */
object AudioFileDecoder {

    private const val TARGET_RATE = 16000
    private const val CHUNK_SAMPLES = 1600

    fun decode(context: Context, uri: Uri, onChunk: (FloatArray) -> Unit) {
        val extractor = MediaExtractor()
        try {
            extractor.setDataSource(context, uri, null)
            val trackIndex = (0 until extractor.trackCount).firstOrNull { i ->
                extractor.getTrackFormat(i).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: throw IllegalArgumentException("No audio track found in $uri")

            extractor.selectTrack(trackIndex)
            val format = extractor.getTrackFormat(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME)
                ?: throw IllegalArgumentException("Audio track lacks MIME type")
            var sourceRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT

            val codec = MediaCodec.createDecoderByType(mime)
            try {
                codec.configure(format, null, null, 0)
                codec.start()

                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                val allMono = FloatBufferBuilder()

                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(10_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = codec.outputFormat
                            sourceRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                pcmEncoding = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val slice = outBuf.slice().order(ByteOrder.LITTLE_ENDIAN)
                                appendMono(slice, channels, pcmEncoding, allMono)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
                val resampled = if (sourceRate == TARGET_RATE) {
                    allMono.toFloatArray()
                } else {
                    resampleSinc(allMono.toFloatArray(), sourceRate, TARGET_RATE)
                }
                var offset = 0
                while (offset < resampled.size) {
                    val end = minOf(offset + CHUNK_SAMPLES, resampled.size)
                    onChunk(resampled.copyOfRange(offset, end))
                    offset = end
                }
            } finally {
                runCatching { codec.stop() }
                codec.release()
            }
        } finally {
            extractor.release()
        }
    }

    private fun appendMono(
        buf: java.nio.ByteBuffer,
        channels: Int,
        pcmEncoding: Int,
        out: FloatBufferBuilder,
    ) {
        if (pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT) {
            val floats = buf.asFloatBuffer()
            val frames = floats.remaining() / channels
            for (f in 0 until frames) {
                var sum = 0f
                for (c in 0 until channels) sum += floats.get()
                out.add(sum / channels)
            }
        } else {
            val shorts = buf.asShortBuffer()
            val frames = shorts.remaining() / channels
            for (f in 0 until frames) {
                var sum = 0f
                for (c in 0 until channels) sum += shorts.get() / 32768f
                out.add(sum / channels)
            }
        }
    }

    private fun resampleSinc(input: FloatArray, srcRate: Int, dstRate: Int): FloatArray {
        if (input.isEmpty()) return FloatArray(0)
        val ratio = dstRate.toDouble() / srcRate.toDouble()
        val outLen = (input.size * ratio).toInt().coerceAtLeast(1)
        val out = FloatArray(outLen)
        val cutoff = minOf(1.0, ratio)
        val halfWidth = 12
        for (i in 0 until outLen) {
            val center = i / ratio
            val lo = maxOf(0, (center - halfWidth).toInt())
            val hi = minOf(input.size - 1, (center + halfWidth).toInt())
            var acc = 0.0
            var weightSum = 0.0
            for (j in lo..hi) {
                val x = (j - center) * cutoff
                val sinc = if (kotlin.math.abs(x) < 1e-9) 1.0 else sin(PI * x) / (PI * x)
                val win = 0.5 * (1.0 + cos(PI * (j - center) / halfWidth))
                val w = sinc * win * cutoff
                acc += input[j] * w
                weightSum += w
            }
            out[i] = if (weightSum > 1e-9) (acc / weightSum).toFloat() else 0f
        }
        return out
    }

    private class FloatBufferBuilder {
        private var data = FloatArray(16000)
        private var size = 0

        fun add(v: Float) {
            if (size == data.size) data = data.copyOf(data.size * 2)
            data[size++] = v
        }

        fun toFloatArray(): FloatArray = data.copyOf(size)
    }
}
