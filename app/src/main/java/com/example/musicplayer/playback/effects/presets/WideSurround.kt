package com.example.musicplayer.playback.effects.presets

import com.example.musicplayer.playback.effects.AudioEffectPreset
import com.example.musicplayer.playback.effects.dsp.StereoEffect
import com.example.musicplayer.playback.effects.dsp.StereoFrame
import com.example.musicplayer.playback.effects.dsp.lowPassCoefficient

internal val WideSurroundPreset = AudioEffectPreset(
    id = "wide_surround",
    name = "宽广环绕",
    description = "拉开立体声两侧的乐器，中央人声依然集中，像舞台向两边展开。"
) { sampleRate -> StereoWidth(sampleRate) }

private class StereoWidth(sampleRate: Int) : StereoEffect {
    private val lowPass = lowPassCoefficient(sampleRate, cutoffHz = 240.0)
    private var lowSide = 0f

    override fun process(frame: StereoFrame) {
        val side = (frame.left - frame.right) * 0.5f
        lowSide += (side - lowSide) * lowPass
        // Expand the difference above the bass range while preserving the mono sum.
        val spread = (side - lowSide) * 1.15f
        frame.left += spread
        frame.right -= spread
    }
}
