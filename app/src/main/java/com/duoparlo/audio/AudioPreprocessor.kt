package com.duoparlo.audio

import kotlin.math.abs
import kotlin.math.sqrt

object AudioPreprocessor {

    private const val SAMPLE_RATE_HZ = 16_000
    private const val NOISE_FLOOR_RMS = 0.0035f
    private const val TARGET_PEAK = 0.78f
    private const val MAX_GAIN = 4.5f
    private const val TRIM_WINDOW_SAMPLES = 320 // 20 ms at 16 kHz
    private const val TRIM_MARGIN_SAMPLES = 4_000 // 250 ms margin

    fun computeRms(samples: ShortArray, count: Int): Float {
        if (count <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until count) {
            val normalized = samples[i] / 32768.0
            sumSq += normalized * normalized
        }
        return sqrt(sumSq / count).toFloat()
    }

    fun computeRms(samples: FloatArray, count: Int = samples.size): Float {
        if (count <= 0) return 0f
        var sumSq = 0.0
        for (i in 0 until count) {
            val v = samples[i].toDouble()
            sumSq += v * v
        }
        return sqrt(sumSq / count).toFloat()
    }

    /**
     * Maps raw RMS amplitude to a responsive 0f..1f level for UI waveform/level meters.
     */
    fun rmsToMeterLevel(rms: Float): Float {
        if (rms <= 0.002f) return 0f
        return ((rms - 0.002f) / 0.14f).coerceIn(0f, 1f)
    }

    fun hasSpeechEnergy(samples: FloatArray): Boolean =
        samples.size >= SAMPLE_RATE_HZ / 5 && computeRms(samples) >= NOISE_FLOOR_RMS

    /**
     * Trims excessive leading/trailing silence (preserving 250 ms margins) and gently normalizes
     * quiet tabletop speech so Whisper / SenseVoice recognize accented or soft speakers cleanly.
     */
    fun normalizeAndTrim(samples: FloatArray): FloatArray {
        if (samples.isEmpty()) return samples

        var firstSpeechSample = -1
        var lastSpeechSample = -1
        var offset = 0
        while (offset < samples.size) {
            val end = minOf(offset + TRIM_WINDOW_SAMPLES, samples.size)
            var sumSq = 0.0
            for (i in offset until end) {
                val v = samples[i].toDouble()
                sumSq += v * v
            }
            val windowRms = sqrt(sumSq / (end - offset)).toFloat()
            if (windowRms >= NOISE_FLOOR_RMS) {
                if (firstSpeechSample == -1) firstSpeechSample = offset
                lastSpeechSample = end
            }
            offset = end
        }

        if (firstSpeechSample == -1 || lastSpeechSample <= firstSpeechSample) {
            return FloatArray(0)
        }

        val start = (firstSpeechSample - TRIM_MARGIN_SAMPLES).coerceAtLeast(0)
        val end = (lastSpeechSample + TRIM_MARGIN_SAMPLES).coerceAtMost(samples.size)
        val slice = samples.copyOfRange(start, end)

        var peak = 0f
        for (s in slice) {
            val a = abs(s)
            if (a > peak) peak = a
        }

        if (peak in 0.01f..0.60f) {
            val gain = (TARGET_PEAK / peak).coerceAtMost(MAX_GAIN)
            for (i in slice.indices) {
                slice[i] = (slice[i] * gain).coerceIn(-1f, 1f)
            }
        }
        return slice
    }
}
