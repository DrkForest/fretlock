package com.drkforest.fretlock.audio

import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.sqrt

data class PitchResult(
    val frequencyHz: Double,
    val confidence: Double,
    val rms: Double,
)

class PitchDetector(
    val sampleRate: Int = DEFAULT_SAMPLE_RATE,
    val rmsThreshold: Double = DEFAULT_RMS_THRESHOLD,
    val smoothingFrames: Int = DEFAULT_SMOOTHING_FRAMES,
) {
    private val maxLagForRate = ceil(sampleRate / MIN_FREQUENCY_HZ).toInt()
    private val centered = DoubleArray(BUFFER_SIZE)
    private val difference = DoubleArray(maxLagForRate + 2)
    private val normalizedDifference = DoubleArray(maxLagForRate + 2)
    private val recentFrequencies = ArrayDeque<Double>()

    init {
        require(sampleRate > 0) { "Sample rate must be positive" }
        require(rmsThreshold >= 0.0) { "RMS threshold must be non-negative" }
        require(smoothingFrames in 1..MAX_SMOOTHING_FRAMES) {
            "Smoothing frames must be in 1..$MAX_SMOOTHING_FRAMES"
        }
    }

    fun detect(samples: ShortArray): PitchResult? {
        val usableSize = minOf(samples.size, BUFFER_SIZE)
        if (usableSize < MIN_WINDOW + 4) return invalid()
        val offset = samples.size - usableSize

        var mean = 0.0
        for (index in 0 until usableSize) {
            val value = samples[offset + index] / 32768.0
            centered[index] = value
            mean += value
        }
        mean /= usableSize

        var sumSquares = 0.0
        for (index in 0 until usableSize) {
            val value = centered[index] - mean
            centered[index] = value
            sumSquares += value * value
        }

        val rms = sqrt(sumSquares / usableSize)
        return detectFromCentered(usableSize, rms)
    }

    fun detect(samples: DoubleArray): PitchResult? {
        val usableSize = minOf(samples.size, BUFFER_SIZE)
        if (usableSize < MIN_WINDOW + 4) return invalid()
        val offset = samples.size - usableSize

        var mean = 0.0
        for (index in 0 until usableSize) {
            val value = samples[offset + index]
            if (!value.isFinite()) return invalid()
            centered[index] = value
            mean += value
        }
        mean /= usableSize

        var sumSquares = 0.0
        for (index in 0 until usableSize) {
            val value = centered[index] - mean
            centered[index] = value
            sumSquares += value * value
        }

        val rms = sqrt(sumSquares / usableSize)
        return detectFromCentered(usableSize, rms)
    }

    fun reset() {
        recentFrequencies.clear()
    }

    private fun detectFromCentered(usableSize: Int, rms: Double): PitchResult? {
        if (rms < rmsThreshold) return invalid()

        val raw = detectPitch(usableSize, rms) ?: return invalid()
        recentFrequencies.addLast(raw.frequencyHz)
        while (recentFrequencies.size > smoothingFrames) {
            recentFrequencies.removeFirst()
        }

        val sorted = recentFrequencies.sorted()
        val middle = sorted.size / 2
        val smoothedFrequency = if (sorted.size % 2 == 1) {
            sorted[middle]
        } else {
            (sorted[middle - 1] + sorted[middle]) / 2.0
        }

        return raw.copy(frequencyHz = smoothedFrequency)
    }

    private fun detectPitch(usableSize: Int, rms: Double): PitchResult? {
        val maxLag = min(maxLagForRate, usableSize - MIN_WINDOW - 1)
        val minLag = MIN_LAG
        if (maxLag <= minLag) return null

        val window = usableSize - maxLag - 1
        difference[0] = 0.0
        for (tau in 1..maxLag + 1) {
            var sum = 0.0
            for (index in 0 until window) {
                val delta = centered[index] - centered[index + tau]
                sum += delta * delta
            }
            difference[tau] = sum
        }

        normalizedDifference[0] = 1.0
        var runningSum = 0.0
        for (tau in 1..maxLag + 1) {
            runningSum += difference[tau]
            normalizedDifference[tau] = if (runningSum > 1e-12) {
                difference[tau] * tau / runningSum
            } else {
                1.0
            }
        }

        var bestTau = -1
        var tau = minLag
        while (tau <= maxLag) {
            if (normalizedDifference[tau] < YIN_THRESHOLD) {
                while (
                    tau < maxLag &&
                    normalizedDifference[tau + 1] < normalizedDifference[tau]
                ) {
                    tau++
                }
                bestTau = tau
                break
            }
            tau++
        }

        if (bestTau == -1) {
            var minimum = Double.POSITIVE_INFINITY
            for (candidate in minLag..maxLag) {
                if (normalizedDifference[candidate] < minimum) {
                    minimum = normalizedDifference[candidate]
                    bestTau = candidate
                }
            }
        }

        val confidence = (1.0 - normalizedDifference[bestTau]).coerceIn(0.0, 1.0)
        if (confidence < MIN_CONFIDENCE) return null

        val previous = normalizedDifference[bestTau - 1]
        val current = normalizedDifference[bestTau]
        val next = normalizedDifference[bestTau + 1]
        val denominator = previous - 2.0 * current + next
        val shift = if (abs(denominator) > 1e-12) {
            (0.5 * (previous - next) / denominator).coerceIn(-1.0, 1.0)
        } else {
            0.0
        }

        val refinedTau = bestTau + shift
        if (refinedTau <= 0.0) return null

        val frequency = sampleRate / refinedTau
        if (!frequency.isFinite()) return null
        if (
            frequency < MIN_FREQUENCY_HZ - FREQUENCY_TOLERANCE_HZ ||
            frequency > MAX_FREQUENCY_HZ + FREQUENCY_TOLERANCE_HZ
        ) {
            return null
        }

        return PitchResult(
            frequencyHz = frequency.coerceIn(MIN_FREQUENCY_HZ, MAX_FREQUENCY_HZ),
            confidence = confidence,
            rms = rms,
        )
    }

    private fun invalid(): PitchResult? {
        recentFrequencies.clear()
        return null
    }

    companion object {
        const val DEFAULT_SAMPLE_RATE = 44100
        const val FALLBACK_SAMPLE_RATE = 48000
        const val BUFFER_SIZE = 4096
        const val MIN_FREQUENCY_HZ = 35.0
        const val MAX_FREQUENCY_HZ = 1500.0
        const val DEFAULT_RMS_THRESHOLD = 0.01
        const val DEFAULT_SMOOTHING_FRAMES = 3
        const val MAX_SMOOTHING_FRAMES = 5

        private const val MIN_WINDOW = 64
        private const val YIN_THRESHOLD = 0.15
        private const val MIN_CONFIDENCE = 0.5
        private const val FREQUENCY_TOLERANCE_HZ = 0.5
        private const val MIN_LAG = 2
    }
}
