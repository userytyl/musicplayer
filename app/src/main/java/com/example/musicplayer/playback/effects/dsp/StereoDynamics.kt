package com.example.musicplayer.playback.effects.dsp

import kotlin.math.abs
import kotlin.math.exp

/** Applies the same gain to both channels to preserve the stereo image at peaks. */
internal class StereoPeakLimiter(sampleRate: Int) : StereoEffect {
    private val release = envelopeCoefficient(sampleRate, 75)
    private var gain = 1f

    override fun process(frame: StereoFrame) {
        val peak = peak(frame)
        val allowedGain = if (peak > EffectSampleCeiling) EffectSampleCeiling / peak else 1f
        gain = minOf(allowedGain, gain + (1f - gain) * release)
        frame.left *= gain
        frame.right *= gain
    }
}

// Leave headroom for peaks between PCM samples when a preset boosts transients.
internal const val EffectSampleCeiling = 0.82f

private fun peak(frame: StereoFrame) = maxOf(abs(frame.left), abs(frame.right))

internal fun envelopeCoefficient(sampleRate: Int, timeMs: Int): Float =
    (1.0 - exp(-1000.0 / (sampleRate.toDouble() * timeMs))).toFloat()
