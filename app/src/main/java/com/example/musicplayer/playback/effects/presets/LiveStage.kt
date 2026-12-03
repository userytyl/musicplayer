package com.example.musicplayer.playback.effects.presets

import com.example.musicplayer.playback.effects.AudioEffectPreset
import com.example.musicplayer.playback.effects.dsp.StereoRoomReverb

internal val LiveStagePreset = AudioEffectPreset(
    id = "live_stage",
    name = "Live 超现场",
    description = "人声和鼓点带上舞台反射，停顿时能听到短混响尾音。"
) { sampleRate ->
    StereoRoomReverb(
        sampleRate = sampleRate,
        decaySeconds = 0.78,
        dryGain = 0.92f,
        earlyGain = 0.16f,
        tailGain = 0.27f,
        lowCutHz = 150.0,
        highCutHz = 7200.0
    )
}
