package com.example.musicplayer.playback.effects.presets

import com.example.musicplayer.playback.effects.AudioEffectPreset
import com.example.musicplayer.playback.effects.dsp.StereoEffect
import com.example.musicplayer.playback.effects.dsp.StereoFrame
import com.example.musicplayer.playback.effects.dsp.lowPassCoefficient
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

private const val RotationSeconds = 8

internal val OrbitSurroundPreset = AudioEffectPreset(
    id = "orbit_surround",
    name = "360° 环绕",
    description = "声像在双耳之间平滑游走，约 $RotationSeconds 秒一圈。",
    spatializesMono = true
) { sampleRate -> OrbitSurround(sampleRate) }

private class OrbitSurround(sampleRate: Int) : StereoEffect {
    private val angleStep = 2.0 * PI / (sampleRate.toDouble() * RotationSeconds)
    private val sinStep = sin(angleStep)
    private val cosStep = cos(angleStep)
    private var lateral = 0.0
    private var forward = 1.0

    private val maxDelaySamples = sampleRate * 0.00065f
    private val leftDelay = FractionalDelay(maxDelaySamples)
    private val rightDelay = FractionalDelay(maxDelaySamples)
    private val lowPass = lowPassCoefficient(sampleRate, cutoffHz = 2200.0)
    private var lowLeft = 0f
    private var lowRight = 0f

    override fun process(frame: StereoFrame) {
        val pan = lateral.toFloat().coerceIn(-1f, 1f)
        val farLeft = maxOf(pan, 0f)
        val farRight = maxOf(-pan, 0f)
        val rearSoftening = (1f - forward.toFloat()) * 0.19f

        // Crossfeed lets sounds from either input channel travel to both ears.
        val spread = (frame.right - frame.left) * 0.32f
        val left = leftDelay.process(frame.left + spread, maxDelaySamples * farLeft)
        val right = rightDelay.process(frame.right - spread, maxDelaySamples * farRight)
        lowLeft += (left - lowLeft) * lowPass
        lowRight += (right - lowRight) * lowPass

        val shadedLeft = left + (lowLeft - left) * (rearSoftening + farLeft * 0.46f)
        val shadedRight = right + (lowRight - right) * (rearSoftening + farRight * 0.46f)
        val balance = pan * 0.96f
        frame.set(
            shadedLeft * sqrt((1f - balance) * 0.5f) * 1.1f,
            shadedRight * sqrt((1f + balance) * 0.5f) * 1.1f
        )

        // Rotate once per PCM frame so buffer boundaries never reset the motion.
        val nextLateral = lateral * cosStep + forward * sinStep
        forward = forward * cosStep - lateral * sinStep
        lateral = nextLateral
    }

    private class FractionalDelay(maxDelaySamples: Float) {
        private val samples = FloatArray(ceil(maxDelaySamples).toInt() + 2)
        private var writeIndex = 0

        fun process(sample: Float, delaySamples: Float): Float {
            samples[writeIndex] = sample
            val wholeSamples = delaySamples.toInt()
            val fraction = delaySamples - wholeSamples
            val readIndex = writeIndex - wholeSamples
            val recent = if (readIndex < 0) readIndex + samples.size else readIndex
            val previous = if (recent == 0) samples.lastIndex else recent - 1
            val delayed = samples[recent] + (samples[previous] - samples[recent]) * fraction
            writeIndex++
            if (writeIndex == samples.size) writeIndex = 0
            return delayed
        }
    }
}
