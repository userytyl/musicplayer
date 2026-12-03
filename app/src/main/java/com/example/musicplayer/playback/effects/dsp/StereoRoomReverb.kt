package com.example.musicplayer.playback.effects.dsp

import kotlin.math.pow
import kotlin.math.roundToInt

/** Stereo room reverb with early reflections and a diffused four-line feedback delay network. */
internal class StereoRoomReverb(
    sampleRate: Int,
    decaySeconds: Double,
    private val dryGain: Float,
    private val earlyGain: Float,
    private val tailGain: Float,
    lowCutHz: Double,
    highCutHz: Double
) : StereoEffect {
    private val lowCut = StereoBiquad.highPass(sampleRate, lowCutHz)
    private val highCut = StereoBiquad.lowPass(sampleRate, highCutHz)
    private val leftReflection = SampleDelay(samplesAt(sampleRate, 12.8))
    private val rightReflection = SampleDelay(samplesAt(sampleRate, 19.4))
    private val leftDiffuser1 = AllPassDelay(samplesAt(sampleRate, 2.3))
    private val leftDiffuser2 = AllPassDelay(samplesAt(sampleRate, 5.1))
    private val rightDiffuser1 = AllPassDelay(samplesAt(sampleRate, 3.1))
    private val rightDiffuser2 = AllPassDelay(samplesAt(sampleRate, 6.7))
    private val frontLeft = FeedbackDelay(sampleRate, 13.7, decaySeconds)
    private val frontRight = FeedbackDelay(sampleRate, 17.3, decaySeconds)
    private val backLeft = FeedbackDelay(sampleRate, 23.9, decaySeconds)
    private val backRight = FeedbackDelay(sampleRate, 31.1, decaySeconds)

    override fun process(frame: StereoFrame) {
        val dryLeft = frame.left
        val dryRight = frame.right
        val earlyLeft = leftReflection.output
        val earlyRight = rightReflection.output
        leftReflection.advance(dryLeft * 0.75f + dryRight * 0.25f)
        rightReflection.advance(dryRight * 0.75f + dryLeft * 0.25f)
        val inputLeft = leftDiffuser2.process(leftDiffuser1.process(dryLeft)) * StereoPairGain
        val inputRight = rightDiffuser2.process(rightDiffuser1.process(dryRight)) * StereoPairGain

        val frontLeftSample = frontLeft.output
        val frontRightSample = frontRight.output
        val backLeftSample = backLeft.output
        val backRightSample = backRight.output

        // A four-line Householder matrix scatters energy between the delays.
        val shared = (frontLeftSample + frontRightSample + backLeftSample + backRightSample) * 0.5f
        frontLeft.advance(inputLeft, frontLeftSample - shared)
        frontRight.advance(inputRight, frontRightSample - shared)
        backLeft.advance(inputLeft, backLeftSample - shared)
        backRight.advance(inputRight, backRightSample - shared)

        frame.set(
            earlyLeft * earlyGain + (frontLeftSample + backLeftSample) * StereoPairGain * tailGain,
            earlyRight * earlyGain + (frontRightSample + backRightSample) * StereoPairGain * tailGain
        )
        lowCut.process(frame)
        highCut.process(frame)
        frame.left += dryLeft * dryGain
        frame.right += dryRight * dryGain
    }

    private class FeedbackDelay(sampleRate: Int, milliseconds: Double, decaySeconds: Double) {
        private val length = samplesAt(sampleRate, milliseconds)
        private val delay = SampleDelay(length)
        // Scale each feedback loop so its delay time contributes to the same RT60.
        private val gain = 10.0.pow(-3.0 * length / (sampleRate * decaySeconds)).toFloat()
        val output: Float get() = delay.output

        fun advance(input: Float, feedback: Float) {
            delay.advance(input + feedback * gain)
        }
    }

    private class AllPassDelay(length: Int) {
        private val delay = SampleDelay(length)

        fun process(input: Float): Float {
            val output = delay.output - input * DiffusionGain
            delay.advance(input + output * DiffusionGain)
            return output
        }
    }

    private class SampleDelay(length: Int) {
        private val samples = FloatArray(length)
        private var index = 0
        val output: Float get() = samples[index]

        fun advance(input: Float) {
            samples[index] = input
            index++
            if (index == samples.size) index = 0
        }
    }

    private companion object {
        const val StereoPairGain = 0.70710677f
        const val DiffusionGain = 0.62f

        fun samplesAt(sampleRate: Int, milliseconds: Double) =
            (sampleRate * milliseconds / 1000.0).roundToInt().coerceAtLeast(1)
    }
}
