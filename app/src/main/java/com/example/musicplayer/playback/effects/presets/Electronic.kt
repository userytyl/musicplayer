package com.example.musicplayer.playback.effects.presets

import com.example.musicplayer.playback.effects.AudioEffectPreset
import com.example.musicplayer.playback.effects.dsp.EffectSampleCeiling
import com.example.musicplayer.playback.effects.dsp.StereoBiquad
import com.example.musicplayer.playback.effects.dsp.StereoEffect
import com.example.musicplayer.playback.effects.dsp.StereoFrame
import com.example.musicplayer.playback.effects.dsp.envelopeCoefficient
import com.example.musicplayer.playback.effects.dsp.stereoGainDb
import kotlin.math.abs

internal val ElectronicPreset = AudioEffectPreset(
    id = "electronic",
    name = "电音音效",
    description = "突出底鼓起音，保留人声厚度，让旋律和高频更清晰。",
    create = ::ElectronicEffect
)

private class ElectronicEffect(sampleRate: Int) : StereoEffect {
    private val inputGain = stereoGainDb(-1.35)
    private val kick = StereoBiquad.peak(sampleRate, frequencyHz = 100.0, gainDb = 4.0, q = 0.9)
    private val presence = StereoBiquad.peak(sampleRate, minOf(2300.0, sampleRate * 0.15), gainDb = 2.6, q = 0.8)
    private val treble = StereoBiquad.peak(sampleRate, minOf(7000.0, sampleRate * 0.30), gainDb = 7.1, q = 0.6)
    // Taper the top octave where bright, mastered tracks can have large inter-sample peaks.
    private val topEnd = if (sampleRate >= 32000) {
        StereoBiquad.highShelf(sampleRate, maxOf(14500.0, sampleRate * 0.32), gainDb = -5.5)
    } else null
    private val kickFrame = StereoFrame()

    private val attack = envelopeCoefficient(sampleRate, 4)
    private val release = envelopeCoefficient(sampleRate, 22)
    private val sustain = envelopeCoefficient(sampleRate, 45)
    private val mixRecovery = envelopeCoefficient(sampleRate, 1)
    private var fastEnvelope = 0f
    private var slowEnvelope = 0f
    private var mix = 1f

    override fun process(frame: StereoFrame) {
        inputGain.process(frame)
        val left = frame.left
        val right = frame.right

        // Subtracting the bell's input isolates the bass that the bell would add.
        kickFrame.set(left, right)
        kick.process(kickFrame)
        val kickLeft = kickFrame.left - left
        val kickRight = kickFrame.right - right
        val level = maxOf(abs(kickLeft), abs(kickRight))
        fastEnvelope += (level - fastEnvelope) * (if (level > fastEnvelope) attack else release)
        slowEnvelope += (fastEnvelope - slowEnvelope) * sustain
        val onset = (fastEnvelope - slowEnvelope).coerceAtLeast(0f) / maxOf(fastEnvelope, 0.003f)

        presence.process(frame)
        treble.process(frame)
        val extraLeft = frame.left - left + onset * kickLeft
        val extraRight = frame.right - right + onset * kickRight
        // Pull back only the added signal at a peak, using one wet mix for both channels.
        val available = minOf(availableMix(left, extraLeft), availableMix(right, extraRight))
        mix = minOf(available, mix + (1f - mix) * mixRecovery)
        frame.set(left + mix * extraLeft, right + mix * extraRight)
        topEnd?.process(frame)
    }

    private fun availableMix(input: Float, extra: Float): Float = when {
        extra > 0f && input + extra > EffectSampleCeiling -> ((EffectSampleCeiling - input) / extra).coerceAtLeast(0f)
        extra < 0f && input + extra < -EffectSampleCeiling -> ((-EffectSampleCeiling - input) / extra).coerceAtLeast(0f)
        else -> 1f
    }
}
