package com.example.musicplayer.playback.effects.dsp

import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.pow

internal class StereoFrame(var left: Float = 0f, var right: Float = 0f) {
    fun set(left: Float, right: Float) {
        this.left = left
        this.right = right
    }
}

/** Processes one normalized PCM frame in place on the playback thread. */
internal fun interface StereoEffect {
    fun process(frame: StereoFrame)
}

internal class StereoEffectChain(private vararg val stages: StereoEffect) : StereoEffect {
    override fun process(frame: StereoFrame) {
        for (stage in stages) stage.process(frame)
    }
}

internal fun stereoGainDb(gainDb: Double): StereoEffect {
    val gain = 10.0.pow(gainDb / 20.0).toFloat()
    return StereoEffect { frame ->
        frame.left *= gain
        frame.right *= gain
    }
}

internal fun lowPassCoefficient(sampleRate: Int, cutoffHz: Double): Float =
    (1.0 - exp(-2.0 * PI * cutoffHz / sampleRate)).toFloat()
