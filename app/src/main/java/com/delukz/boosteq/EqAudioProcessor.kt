package com.delukz.boosteq

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Media3 AudioProcessor that runs the full 15-band EqChain (biquad peaking
 * filters + preamp boost + soft clipper) on the player's PCM output.
 * Handles PCM 16-bit and PCM float; other encodings are passed through untouched.
 */
@UnstableApi
class EqAudioProcessor : AudioProcessor {
    val chain = EqChain()

    private var inputFormat = AudioProcessor.AudioFormat.NOT_SET
    private var outputBuffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var buffer: ByteBuffer = AudioProcessor.EMPTY_BUFFER
    private var inputEnded = false
    private var sampleRate = 0
    private var channelCount = 0
    private var encoding = C.ENCODING_INVALID
    private var scratch = FloatArray(0)

    override fun configure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        inputFormat = inputAudioFormat
        sampleRate = inputAudioFormat.sampleRate
        channelCount = inputAudioFormat.channelCount
        encoding = inputAudioFormat.encoding
        chain.configure(sampleRate)
        chain.resetState()
        return inputAudioFormat
    }

    override fun isActive(): Boolean {
        return inputFormat != AudioProcessor.AudioFormat.NOT_SET &&
            (encoding == C.ENCODING_PCM_16BIT || encoding == C.ENCODING_PCM_FLOAT)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val size = inputBuffer.remaining()
        if (size == 0) return
        if (buffer.capacity() < size) {
            buffer = ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder())
        } else {
            buffer.clear()
        }
        if (!EqState.eqEnabled || EqState.isFlat()) {
            buffer.put(inputBuffer)
            buffer.flip()
            outputBuffer = buffer
            return
        }
        // Coefficients follow live UI changes.
        chain.configure(sampleRate)
        when (encoding) {
            C.ENCODING_PCM_16BIT -> {
                val samples = size / 2
                val work = decode16(inputBuffer, samples)
                chain.processInterleaved(work, channelCount)
                for (v in work) {
                    val s = (v * 32768f).toInt().coerceIn(-32768, 32767)
                    buffer.putShort(s.toShort())
                }
            }
            C.ENCODING_PCM_FLOAT -> {
                val samples = size / 4
                val work = decodeFloat(inputBuffer, samples)
                chain.processInterleaved(work, channelCount)
                for (v in work) buffer.putFloat(v)
            }
            else -> buffer.put(inputBuffer)
        }
        buffer.flip()
        outputBuffer = buffer
    }

    private fun decode16(inputBuffer: ByteBuffer, samples: Int): FloatArray {
        if (scratch.size < samples) scratch = FloatArray(samples)
        var i = 0
        while (inputBuffer.hasRemaining()) {
            scratch[i++] = inputBuffer.short / 32768f
        }
        return scratch.copyOf(samples)
    }

    private fun decodeFloat(inputBuffer: ByteBuffer, samples: Int): FloatArray {
        if (scratch.size < samples) scratch = FloatArray(samples)
        var i = 0
        while (inputBuffer.hasRemaining()) {
            scratch[i++] = inputBuffer.float
        }
        return scratch.copyOf(samples)
    }

    override fun queueEndOfStream() {
        inputEnded = true
    }

    override fun getOutput(): ByteBuffer {
        val out = outputBuffer
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        return out
    }

    override fun isEnded(): Boolean = inputEnded && outputBuffer === AudioProcessor.EMPTY_BUFFER

    override fun flush() {
        outputBuffer = AudioProcessor.EMPTY_BUFFER
        buffer = AudioProcessor.EMPTY_BUFFER
        inputEnded = false
        chain.resetState()
    }

    override fun reset() {
        flush()
        inputFormat = AudioProcessor.AudioFormat.NOT_SET
        sampleRate = 0
        channelCount = 0
        encoding = C.ENCODING_INVALID
    }
}
