package com.example.musicplayer.playback.effects

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor.AudioFormat
import androidx.media3.common.audio.AudioProcessor.StreamMetadata
import androidx.media3.common.util.UnstableApi
import com.example.musicplayer.playback.effects.presets.ElectronicPreset
import com.example.musicplayer.playback.effects.presets.LiveStagePreset
import com.example.musicplayer.playback.effects.presets.OrbitSurroundPreset
import com.example.musicplayer.playback.effects.presets.SuperBassPreset
import com.example.musicplayer.playback.effects.presets.WideSurroundPreset
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@UnstableApi
class AudioEffectsProcessorTest {
    @Test
    fun disabledAudioIsBitExactBeforeAndAfterFadingOut() {
        var selected: AudioEffectPreset? = null
        val processor = processor(channelCount = 2) { selected }
        val input = ShortArray(sampleRate / 10 * 2) { if (it % 4 == 0) Short.MIN_VALUE else Short.MAX_VALUE }
        assertArrayEquals(input, processor.render(input))

        selected = SuperBassPreset
        processor.render(input)
        selected = null
        val fading = processor.render(input)
        assertTrue(abs(fading[0].toInt() - input[0]) > 50)
        val fadeEnd = sampleRate / 20
        assertArrayEquals(input.copyOfRange(fadeEnd, input.size), fading.copyOfRange(fadeEnd, input.size))
        assertArrayEquals(input, processor.render(input))
    }

    @Test
    fun superBassBoostsDeepBassAddsHarmonicsAndLimitsLoudPeaks() {
        val processor = processor(channelCount = 1) { SuperBassPreset }
        val lowTone = tone(frequencyHz = 40, amplitude = 7000)
        val midTone = tone(frequencyHz = 1000, amplitude = 7000)
        val boosted = processor.renderCenteredMono(lowTone)
        val bassGain = gainDb(lowTone, boosted)
        val midGain = gainDb(midTone, processor.renderCenteredMono(midTone))
        assertTrue("40 Hz gain: $bassGain dB", bassGain in 5.5..7.0)
        assertTrue("1 kHz gain: $midGain dB", midGain in -2.5..-2.0)
        assertTrue(toneAmplitude(lowTone, frequencyHz = 80) < 1.0)
        assertTrue(toneAmplitude(boosted, frequencyHz = 80) > 1200.0)

        val loudTone = tone(frequencyHz = 55, amplitude = 32000)
        assertTrue(processor.renderCenteredMono(loudTone).maxOf { abs(it.toInt()) } <= (32768 * 0.82f).roundToInt())
    }

    @Test
    fun electronicPresetKeepsTheMelodyAndTrebleAudibleOverSustainedBass() {
        for (bassAmplitude in listOf(3000, 26500)) {
            val input = ShortArray(sampleRate / 2) { i ->
                val phase = 2 * PI * i / sampleRate
                (bassAmplitude * sin(60 * phase) +
                    1200 * (sin(340 * phase) + sin(2000 * phase) + sin(8000 * phase))).roundToInt().toShort()
            }
            val output = processor(channelCount = 1) { ElectronicPreset }.renderCenteredMono(input)
            fun gainAt(hz: Int) = 20 * log10(toneAmplitude(output, hz) / toneAmplitude(input, hz))

            assertTrue("Bass $bassAmplitude, body: ${gainAt(340)} dB", gainAt(340) > -1.8)
            assertTrue("Bass $bassAmplitude, melody: ${gainAt(2000)} dB", gainAt(2000) > -1.0)
            assertTrue("Bass $bassAmplitude, treble: ${gainAt(8000)} dB", gainAt(8000) > 1.0)
            assertTrue("Sustained bass: ${gainAt(60)} dB", gainAt(60) < 1.0)
        }
    }

    @Test
    fun electronicBrightnessIsConcentratedBelowTheTopOfTheSpectrum() {
        val processor = processor(channelCount = 1) { ElectronicPreset }
        val cymbal = tone(frequencyHz = 7000, amplitude = 5000)
        val nearNyquist = tone(frequencyHz = 21000, amplitude = 5000)
        val cymbalGain = gainDb(cymbal, processor.renderCenteredMono(cymbal))
        val topGain = gainDb(nearNyquist, processor.renderCenteredMono(nearNyquist))
        assertTrue("7 kHz: $cymbalGain dB, 21 kHz: $topGain dB", cymbalGain > 1.5 && topGain < 0.5)
    }

    @Test
    fun electronicPresetAccentsTheKickOnsetMoreThanItsTail() {
        for (rate in listOf(16000, sampleRate)) {
            val processor = processor(channelCount = 1, rate = rate) { ElectronicPreset }
            processor.renderCenteredMono(ShortArray(rate / 10))
            val input = tone(frequencyHz = 100, amplitude = 6000, rate = rate)
            val output = processor.renderCenteredMono(input)
            val attack = gainDb(input, output, rate / 100, rate * 4 / 100)
            val sustain = gainDb(input, output)
            assertTrue("$rate Hz, attack $attack dB, sustain $sustain dB", attack > sustain + 0.8)
            assertTrue("$rate Hz, sustained kick: $sustain dB", sustain in -1.5..1.0)
        }
    }

    @Test
    fun wideningAmplifiesTheStereoDifferenceAndPreservesTheMonoSum() {
        val processor = processor(channelCount = 2) { WideSurroundPreset }
        val input = stereoTone(frequencyHz = 1600)
        val output = processor.render(input)
        for (i in output.indices step 2) {
            assertEquals(7000.0, output[i].toDouble() + output[i + 1], 1.0)
        }
        assertTrue(sidePeak(output).toDouble() / sidePeak(input) in 2.08..2.16)

        processor.flush(StreamMetadata.DEFAULT)
        val bass = stereoTone(frequencyHz = 40)
        assertTrue(sidePeak(processor.render(bass)).toDouble() / sidePeak(bass) in 1.0..1.07)
    }

    @Test
    fun orbitMovesMonoAndStereoFromRightToLeftAndCompletesTheCircle() {
        for ((rate, channels) in listOf(16000 to 1, sampleRate to 2)) {
            var selected: AudioEffectPreset? = null
            val processor = processor(channelCount = channels, rate = rate) { selected }
            val mono = tone(frequencyHz = 6000, amplitude = 7000, rate = rate)
            val dryStereo = ShortArray(mono.size * 2) { mono[it / 2] }
            val input = if (channels == 1) mono else dryStereo
            assertArrayEquals(dryStereo, processor.render(input, outputSampleCount = dryStereo.size))

            selected = OrbitSurroundPreset
            val windows = List(33) { processor.render(input, outputSampleCount = dryStereo.size) }
            val front = windows[0]
            val right = windows[8]
            val rear = windows[16]
            val left = windows[24]
            val nextFront = windows[32]

            assertTrue(channelRms(right, 1) > 4 * channelRms(right, 0))
            assertTrue(channelRms(left, 0) > 4 * channelRms(left, 1))
            assertTrue(rms(rear, rear.size / 2) < 0.88 * rms(front, front.size / 2))
            assertEquals(channelRms(front, 0), channelRms(nextFront, 0), 0.5)
            assertEquals(channelRms(front, 1), channelRms(nextFront, 1), 0.5)

            selected = null
            processor.render(input, outputSampleCount = dryStereo.size)
            assertArrayEquals(dryStereo, processor.render(input, outputSampleCount = dryStereo.size))
        }
    }

    @Test
    fun liveStageAddsEarlyReflectionsAndClearsTheTailAfterSeeking() {
        val processor = processor(channelCount = 2) { LiveStagePreset }
        val silence = ShortArray(sampleRate / 10 * 2)
        processor.render(silence)
        val impulse = ShortArray(sampleRate * 2 * 320 / 1000).also {
            it[0] = 20000
            it[1] = 20000
        }
        val reflected = processor.render(impulse)
        assertEquals(18400, reflected[0].toInt())
        assertEquals(18400, reflected[1].toInt())
        val firstReflection = reflected.copyOfRange(sampleRate * 2 * 12 / 1000, sampleRate * 2 * 13 / 1000)
        assertTrue(firstReflection.maxOf { abs(it.toInt()) } > 250)
        val early = reflected.copyOfRange(sampleRate * 2 * 50 / 1000, sampleRate * 2 * 120 / 1000)
        val late = reflected.copyOfRange(sampleRate * 2 * 250 / 1000, reflected.size)
        assertTrue(early.count { it.toInt() != 0 } > early.size * 0.7)
        val dropDb = 20.0 * log10(rms(early) / rms(late))
        val estimatedRt60 = 0.20 * 60.0 / dropDb
        assertTrue("Estimated RT60: $estimatedRt60 s", estimatedRt60 in 0.63..0.93)

        processor.flush(StreamMetadata.DEFAULT)
        assertArrayEquals(silence, processor.render(silence))
    }

    @Test
    fun multichannelAudioAppliesEachPresetToTheFrontPairAndKeepsTheOtherChannels() {
        val stereo = stereoTone(frequencyHz = 1600)
        for (channels in listOf(6, 8)) {
            val input = ShortArray(stereo.size / 2 * channels) { i ->
                val channel = i % channels
                if (channel < 2) stereo[i / channels * 2 + channel] else (i * 71).toShort()
            }
            for (preset in AudioEffectPresets.all) {
                var selected: AudioEffectPreset? = null
                val multichannel = processor(channelCount = channels) { selected }
                assertTrue(multichannel.isActive)
                assertArrayEquals(input, multichannel.render(input))

                selected = preset
                val output = multichannel.render(input)
                val processedStereo = processor(channelCount = 2) { preset }.render(stereo)
                assertFalse("${preset.id} should change the front pair", processedStereo.contentEquals(stereo))
                val expected = input.copyOf()
                for (i in processedStereo.indices) expected[i / 2 * channels + i % 2] = processedStereo[i]
                assertArrayEquals(expected, output)

                selected = null
                multichannel.render(input)
                assertArrayEquals(input, multichannel.render(input))
            }
        }
    }

    private fun processor(channelCount: Int, rate: Int = sampleRate, activePreset: () -> AudioEffectPreset?) =
        AudioEffectsProcessor(activePreset).apply {
            val output = configure(AudioFormat(rate, channelCount, C.ENCODING_PCM_16BIT))
            assertEquals(maxOf(2, channelCount), output.channelCount)
            flush(StreamMetadata.DEFAULT)
        }

    private fun AudioEffectsProcessor.render(samples: ShortArray, outputSampleCount: Int = samples.size): ShortArray {
        val input = ByteBuffer.allocateDirect(samples.size * Short.SIZE_BYTES).order(ByteOrder.nativeOrder())
        for (sample in samples) input.putShort(sample)
        input.flip()
        queueInput(input)
        assertFalse(input.hasRemaining())
        val output = getOutput()
        assertEquals(outputSampleCount * Short.SIZE_BYTES, output.remaining())
        return ShortArray(outputSampleCount) { output.short }
    }

    private fun AudioEffectsProcessor.renderCenteredMono(samples: ShortArray): ShortArray {
        val stereo = render(samples, outputSampleCount = samples.size * 2)
        assertTrue(stereo.indices.step(2).all { stereo[it] == stereo[it + 1] })
        return ShortArray(samples.size) { stereo[it * 2] }
    }

    private fun tone(frequencyHz: Int, amplitude: Int, rate: Int = sampleRate) = ShortArray(rate / 4) {
        (sin(2.0 * PI * frequencyHz * it / rate) * amplitude).roundToInt().toShort()
    }

    private fun toneAmplitude(samples: ShortArray, frequencyHz: Int): Double {
        val steady = samples.size / 2 until samples.size
        val angle = 2 * PI * frequencyHz / sampleRate
        val sine = steady.sumOf { samples[it] * sin(angle * it) }
        val cosine = steady.sumOf { samples[it] * cos(angle * it) }
        return 2 * sqrt(sine * sine + cosine * cosine) / steady.count()
    }

    private fun stereoTone(frequencyHz: Int): ShortArray {
        val side = tone(frequencyHz, amplitude = 5000)
        return ShortArray(side.size * 2) { i ->
            val sample = side[i / 2].toInt()
            (3500 + if (i % 2 == 0) sample else -sample).toShort()
        }
    }

    private fun sidePeak(samples: ShortArray): Int =
        samples.indices.step(2).maxOf { abs(samples[it] - samples[it + 1]) }

    private fun gainDb(input: ShortArray, output: ShortArray, start: Int = input.size / 2, end: Int = input.size) =
        20.0 * log10(rms(output, start, end) / rms(input, start, end))

    private fun rms(samples: ShortArray, start: Int = 0, end: Int = samples.size): Double {
        val meanSquare = (start until end).sumOf { samples[it].toDouble() * samples[it] } / (end - start)
        return sqrt(meanSquare)
    }

    private fun channelRms(samples: ShortArray, channel: Int): Double {
        val steady = (samples.size / 2 + channel until samples.size).step(2)
        return sqrt(steady.sumOf { samples[it].toDouble() * samples[it] } / steady.count())
    }

    private companion object {
        const val sampleRate = 48000
    }
}
