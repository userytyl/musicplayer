package com.example.musicplayer.playback.effects

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.example.musicplayer.playback.effects.dsp.StereoFrame
import com.example.musicplayer.playback.effects.dsp.StereoPeakLimiter
import java.nio.ByteBuffer
import kotlin.math.roundToInt

@UnstableApi
internal class AudioEffectsRenderersFactory(
    context: Context,
    private val activePreset: () -> AudioEffectPreset?
) : DefaultRenderersFactory(context) {
    override fun buildAudioSink(
        context: Context,
        enableFloatOutput: Boolean,
        enableAudioOutputPlaybackParams: Boolean
    ): AudioSink = DefaultAudioSink.Builder(context)
        // Media3's 16-bit PCM path runs the configured audio processors.
        .setEnableFloatOutput(false)
        .setEnableAudioOutputPlaybackParameters(enableAudioOutputPlaybackParams)
        .setAudioProcessors(arrayOf(AudioEffectsProcessor(activePreset)))
        .build()
}

@UnstableApi
internal class AudioEffectsProcessor(
    private val activePreset: () -> AudioEffectPreset?
) : BaseAudioProcessor() {
    private val frame = StereoFrame()
    private val incomingFrame = StereoFrame()
    private var current: RunningPreset? = null
    private var incoming: RunningPreset? = null
    private var fadeFrames = 1
    private var fadeRemaining = 0

    override fun onConfigure(inputAudioFormat: AudioFormat): AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT ||
            inputAudioFormat.sampleRate <= 0 || inputAudioFormat.channelCount !in 1..8
        ) return AudioFormat.NOT_SET

        // Keep stereo output ready for spatial effects that can be enabled mid-track.
        return if (inputAudioFormat.channelCount == 1) {
            AudioFormat(inputAudioFormat.sampleRate, 2, inputAudioFormat.encoding)
        } else inputAudioFormat
    }

    override fun onFlush(streamMetadata: StreamMetadata) {
        clearEffects()
        fadeFrames = (inputAudioFormat.sampleRate * 25 / 1000).coerceAtLeast(1)
    }

    override fun onReset() = clearEffects()

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (!inputBuffer.hasRemaining()) return
        val channelCount = inputAudioFormat.channelCount
        val monoInput = channelCount == 1
        val requested = activePreset()
        if (fadeRemaining == 0 && current?.preset !== requested) {
            incoming = requested?.let { RunningPreset(it, inputAudioFormat.sampleRate, monoInput) }
            fadeRemaining = fadeFrames
        }
        val outputBytes = inputBuffer.remaining() * (if (monoInput) 2 else 1)
        val output = replaceOutputBuffer(outputBytes)
        val extraChannels = (channelCount - 2).coerceAtLeast(0)
        val frameSize = inputAudioFormat.bytesPerFrame
        while ((current != null || fadeRemaining > 0) && inputBuffer.remaining() >= frameSize) {
            val left = inputBuffer.short / 32768f
            val right = if (monoInput) left else inputBuffer.short / 32768f
            frame.set(left, right)
            current?.process(frame)
            if (fadeRemaining > 0) mixTransition(left, right)

            output.putShort(frame.left.toPcm16())
            output.putShort(frame.right.toPcm16())
            // Android's standard multichannel PCM layouts put front left/right first.
            repeat(extraChannels) { output.putShort(inputBuffer.short) }
        }
        if (monoInput) {
            while (inputBuffer.remaining() >= frameSize) {
                val sample = inputBuffer.short
                output.putShort(sample).putShort(sample)
            }
        } else {
            // Keep the bypass bit-exact once the fade back to dry audio is complete.
            output.put(inputBuffer)
        }
        output.flip()
    }

    private fun mixTransition(left: Float, right: Float) {
        incomingFrame.set(left, right)
        incoming?.process(incomingFrame)
        fadeRemaining--
        val mix = 1f - fadeRemaining.toFloat() / fadeFrames
        frame.left += (incomingFrame.left - frame.left) * mix
        frame.right += (incomingFrame.right - frame.right) * mix
        if (fadeRemaining == 0) {
            current = incoming
            incoming = null
        }
    }

    private fun clearEffects() {
        current = null
        incoming = null
        fadeRemaining = 0
    }

    private class RunningPreset(val preset: AudioEffectPreset, sampleRate: Int, monoInput: Boolean) {
        private val effect = preset.create(sampleRate)
        private val limiter = StereoPeakLimiter(sampleRate)
        private val foldToMono = monoInput && !preset.spatializesMono

        fun process(frame: StereoFrame) {
            effect.process(frame)
            limiter.process(frame)
            if (foldToMono) {
                val mono = (frame.left + frame.right) * 0.5f
                frame.set(mono, mono)
            }
        }
    }
}

private fun Float.toPcm16(): Short = (this * 32768f)
    .roundToInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
