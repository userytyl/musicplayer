package com.example.musicplayer.playback.effects.presets

import com.example.musicplayer.playback.effects.AudioEffectPreset
import com.example.musicplayer.playback.effects.dsp.StereoBiquad
import com.example.musicplayer.playback.effects.dsp.StereoEffect
import com.example.musicplayer.playback.effects.dsp.StereoEffectChain
import com.example.musicplayer.playback.effects.dsp.StereoFrame
import com.example.musicplayer.playback.effects.dsp.stereoGainDb
import kotlin.math.abs

internal val SuperBassPreset = AudioEffectPreset(
    id = "super_bass",
    name = "超重低音",
    description = "同时增强贝斯深低频和底鼓的冲击，小扬声器上也能保留更多低音轮廓。"
) { sampleRate ->
    StereoEffectChain(
        BassHarmonics(sampleRate),
        StereoBiquad.lowShelf(sampleRate, frequencyHz = 112.0, gainDb = 8.5),
        StereoBiquad.peak(sampleRate, frequencyHz = 145.0, gainDb = 2.0, q = 0.9),
        stereoGainDb(-2.3)
    )
}

private class BassHarmonics(sampleRate: Int) : StereoEffect {
    private val signal = StereoFrame()
    private val bassLowCut = StereoBiquad.highPass(sampleRate, 28.0)
    private val bassHighCut = StereoBiquad.lowPass(sampleRate, 100.0)
    private val harmonicLowCut = StereoBiquad.highPass(sampleRate, 95.0)
    private val harmonicHighCut = StereoBiquad.lowPass(sampleRate, 270.0)

    override fun process(frame: StereoFrame) {
        signal.set(frame.left, frame.right)
        bassLowCut.process(signal)
        bassHighCut.process(signal)
        // Rectification adds even harmonics of the bass. Filter the added signal before mixing it back.
        signal.set(abs(signal.left), abs(signal.right))
        harmonicLowCut.process(signal)
        harmonicHighCut.process(signal)
        frame.left += signal.left * 0.85f
        frame.right += signal.right * 0.85f
    }
}
