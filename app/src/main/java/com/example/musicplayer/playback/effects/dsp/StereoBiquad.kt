package com.example.musicplayer.playback.effects.dsp

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

internal class StereoBiquad private constructor(
    b0: Double, b1: Double, b2: Double, a0: Double, a1: Double, a2: Double
) : StereoEffect {
    private val b0 = b0 / a0
    private val b1 = b1 / a0
    private val b2 = b2 / a0
    private val a1 = a1 / a0
    private val a2 = a2 / a0
    private val left = FilterState()
    private val right = FilterState()

    override fun process(frame: StereoFrame) {
        frame.left = filter(frame.left, left)
        frame.right = filter(frame.right, right)
    }

    private fun filter(input: Float, state: FilterState): Float {
        val output = b0 * input + state.first
        state.first = b1 * input - a1 * output + state.second
        state.second = b2 * input - a2 * output
        return output.toFloat()
    }

    private class FilterState(var first: Double = 0.0, var second: Double = 0.0)

    companion object {
        // Coefficients from the Audio EQ Cookbook: https://www.w3.org/TR/audio-eq-cookbook/
        fun peak(sampleRate: Int, frequencyHz: Double, gainDb: Double, q: Double): StereoBiquad {
            val amplitude = 10.0.pow(gainDb / 40.0)
            val omega = omega(sampleRate, frequencyHz)
            val alpha = sin(omega) / (2.0 * q)
            val middle = -2.0 * cos(omega)
            return StereoBiquad(
                1.0 + alpha * amplitude, middle, 1.0 - alpha * amplitude,
                1.0 + alpha / amplitude, middle, 1.0 - alpha / amplitude
            )
        }

        fun lowShelf(sampleRate: Int, frequencyHz: Double, gainDb: Double) =
            shelf(sampleRate, frequencyHz, gainDb, highShelf = false)

        fun highShelf(sampleRate: Int, frequencyHz: Double, gainDb: Double) =
            shelf(sampleRate, frequencyHz, gainDb, highShelf = true)

        fun lowPass(sampleRate: Int, frequencyHz: Double) =
            pass(sampleRate, frequencyHz, highPass = false)

        fun highPass(sampleRate: Int, frequencyHz: Double) =
            pass(sampleRate, frequencyHz, highPass = true)

        private fun pass(sampleRate: Int, frequencyHz: Double, highPass: Boolean): StereoBiquad {
            val omega = omega(sampleRate, frequencyHz)
            val cosine = cos(omega)
            val alpha = sin(omega) / sqrt(2.0)
            val b0 = if (highPass) (1.0 + cosine) * 0.5 else (1.0 - cosine) * 0.5
            val b1 = if (highPass) -2.0 * b0 else 2.0 * b0
            return StereoBiquad(b0, b1, b0, 1.0 + alpha, -2.0 * cosine, 1.0 - alpha)
        }

        private fun shelf(sampleRate: Int, frequencyHz: Double, gainDb: Double, highShelf: Boolean): StereoBiquad {
            val amplitude = 10.0.pow(gainDb / 40.0)
            val omega = omega(sampleRate, frequencyHz)
            val sum = amplitude + 1.0
            val difference = amplitude - 1.0
            val cosine = cos(omega)
            val slope = sqrt(2.0 * amplitude) * sin(omega)
            return if (highShelf) {
                StereoBiquad(
                    amplitude * (sum + difference * cosine + slope),
                    -2.0 * amplitude * (difference + sum * cosine),
                    amplitude * (sum + difference * cosine - slope),
                    sum - difference * cosine + slope,
                    2.0 * (difference - sum * cosine),
                    sum - difference * cosine - slope
                )
            } else {
                StereoBiquad(
                    amplitude * (sum - difference * cosine + slope),
                    2.0 * amplitude * (difference - sum * cosine),
                    amplitude * (sum - difference * cosine - slope),
                    sum + difference * cosine + slope,
                    -2.0 * (difference + sum * cosine),
                    sum + difference * cosine - slope
                )
            }
        }

        private fun omega(sampleRate: Int, frequencyHz: Double) =
            2.0 * PI * frequencyHz.coerceAtMost(sampleRate * 0.45) / sampleRate
    }
}
