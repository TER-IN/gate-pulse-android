package com.terin.gatepulse.analysis

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sqrt

private const val EPS = 1e-10

fun extractFeatures(
    samples: DoubleArray,
    sampleRate: Int,
    frameIndex: Int,
    startSec: Double,
    endSec: Double,
    previousSpectrum: DoubleArray?,
): Pair<FrameFeatures, DoubleArray> {
    var sumSq = 0.0
    var peak = 0.0
    var crossings = 0
    var previousSign = 0
    for (sample in samples) {
        sumSq += sample * sample
        peak = max(peak, abs(sample))
        val sign = when {
            sample > 0.0 -> 1
            sample < 0.0 -> -1
            else -> 0
        }
        if (previousSign != 0 && sign != 0 && sign != previousSign) crossings++
        if (sign != 0) previousSign = sign
    }
    val rms = sqrt(sumSq / samples.size.coerceAtLeast(1))
    val spectrum = magnitudeSpectrum(samples)
    val freqs = DoubleArray(spectrum.size) { it * sampleRate.toDouble() / ((spectrum.size - 1) * 2.0) }
    val spectrumSum = spectrum.sum()
    val centroid = if (spectrumSum < EPS) 0.0 else spectrum.indices.sumOf { freqs[it] * spectrum[it] } / spectrumSum
    val bandwidth = if (spectrumSum < EPS) 0.0 else sqrt(spectrum.indices.sumOf { (freqs[it] - centroid).pow(2) * spectrum[it] } / spectrumSum)
    val power = DoubleArray(spectrum.size) { spectrum[it] * spectrum[it] + EPS }
    val flatness = kotlin.math.exp(power.sumOf { ln(it) } / power.size) / (power.sum() / power.size)
    val totalEnergy = power.sum()
    var running = 0.0
    var rolloff = 0.0
    for (i in power.indices) {
        running += power[i]
        if (running >= totalEnergy * 0.85) {
            rolloff = freqs[i]
            break
        }
    }
    val flux = if (previousSpectrum == null) {
        0.0
    } else {
        var acc = 0.0
        val n = minOf(previousSpectrum.size, spectrum.size)
        for (i in 0 until n) {
            val diff = spectrum[i] - previousSpectrum[i]
            if (diff > 0) acc += diff * diff
        }
        sqrt(acc)
    }
    return FrameFeatures(
        frameIndex = frameIndex,
        startSec = startSec,
        endSec = endSec,
        rms = rms,
        logRms = 20.0 * log10(rms + EPS),
        peak = peak,
        crestFactor = if (rms < EPS) 0.0 else peak / rms,
        zcr = crossings.toDouble() / samples.size.coerceAtLeast(1),
        spectralCentroid = centroid,
        spectralBandwidth = bandwidth,
        spectralFlatness = flatness,
        spectralRolloff = rolloff,
        spectralFlux = flux,
    ) to spectrum
}

private fun magnitudeSpectrum(samples: DoubleArray): DoubleArray {
    val n = nextPowerOfTwo(samples.size)
    val real = DoubleArray(n)
    val imag = DoubleArray(n)
    for (i in samples.indices) {
        val window = 0.5 - 0.5 * cos(2.0 * PI * i / (samples.size - 1).coerceAtLeast(1))
        real[i] = samples[i] * window
    }
    fft(real, imag)
    return DoubleArray(n / 2 + 1) { sqrt(real[it] * real[it] + imag[it] * imag[it]) }
}

private fun nextPowerOfTwo(value: Int): Int {
    var n = 1
    while (n < value) n = n shl 1
    return n
}

private fun fft(real: DoubleArray, imag: DoubleArray) {
    val n = real.size
    var j = 0
    for (i in 1 until n) {
        var bit = n shr 1
        while (j and bit != 0) {
            j = j xor bit
            bit = bit shr 1
        }
        j = j xor bit
        if (i < j) {
            val tr = real[i]; real[i] = real[j]; real[j] = tr
            val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
        }
    }
    var len = 2
    while (len <= n) {
        val angle = -2.0 * PI / len
        val wLenR = cos(angle)
        val wLenI = kotlin.math.sin(angle)
        var i = 0
        while (i < n) {
            var wR = 1.0
            var wI = 0.0
            for (k in 0 until len / 2) {
                val uR = real[i + k]
                val uI = imag[i + k]
                val vR = real[i + k + len / 2] * wR - imag[i + k + len / 2] * wI
                val vI = real[i + k + len / 2] * wI + imag[i + k + len / 2] * wR
                real[i + k] = uR + vR
                imag[i + k] = uI + vI
                real[i + k + len / 2] = uR - vR
                imag[i + k + len / 2] = uI - vI
                val nextR = wR * wLenR - wI * wLenI
                wI = wR * wLenI + wI * wLenR
                wR = nextR
            }
            i += len
        }
        len = len shl 1
    }
}

fun median(values: List<Double>): Double {
    if (values.isEmpty()) return 0.0
    val sorted = values.sorted()
    val mid = sorted.size / 2
    return if (sorted.size % 2 == 0) (sorted[mid - 1] + sorted[mid]) / 2.0 else sorted[mid]
}

fun mad(values: List<Double>, med: Double = median(values)): Double = median(values.map { abs(it - med) })

fun robustZ(value: Double, med: Double, mad: Double): Double = if (mad < EPS) 0.0 else abs(value - med) / mad
