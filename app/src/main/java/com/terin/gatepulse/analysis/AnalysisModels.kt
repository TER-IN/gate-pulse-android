package com.terin.gatepulse.analysis

import java.util.Locale

data class AnalysisSettings(
    val windowSec: Double = 1.0,
    val hopSec: Double = 0.5,
    val mergeGapSec: Double = 3.0,
    val minEventSec: Double = 0.5,
    val preRollSec: Double = 2.0,
    val postRollSec: Double = 3.0,
    val topN: Int = 50,
    val threshold: Double = -1.0,
    val sampleRate: Int = 16000,
) {
    fun toJson(): String = """
        {"windowSec":$windowSec,"hopSec":$hopSec,"mergeGapSec":$mergeGapSec,"minEventSec":$minEventSec,"preRollSec":$preRollSec,"postRollSec":$postRollSec,"topN":$topN,"threshold":$threshold,"sampleRate":$sampleRate}
    """.trimIndent()

    companion object {
        fun fromJson(json: String): AnalysisSettings {
            fun number(key: String, default: Double): Double =
                Regex(""""$key"\s*:\s*(-?\d+(?:\.\d+)?)""").find(json)?.groupValues?.get(1)?.toDoubleOrNull() ?: default
            return AnalysisSettings(
                windowSec = number("windowSec", 1.0),
                hopSec = number("hopSec", 0.5),
                mergeGapSec = number("mergeGapSec", 3.0),
                minEventSec = number("minEventSec", 0.5),
                preRollSec = number("preRollSec", 2.0),
                postRollSec = number("postRollSec", 3.0),
                topN = number("topN", 50.0).toInt(),
                threshold = number("threshold", -1.0),
                sampleRate = number("sampleRate", 16000.0).toInt(),
            )
        }
    }
}

data class FrameFeatures(
    val frameIndex: Int,
    val startSec: Double,
    val endSec: Double,
    val rms: Double,
    val logRms: Double,
    val peak: Double,
    val crestFactor: Double,
    val zcr: Double,
    val spectralCentroid: Double,
    val spectralBandwidth: Double,
    val spectralFlatness: Double,
    val spectralRolloff: Double,
    val spectralFlux: Double,
)

data class FrameScore(
    val frameIndex: Int,
    val startSec: Double,
    val endSec: Double,
    val rawScore: Double,
    val smoothedScore: Double,
    val isAbnormal: Boolean = false,
)

data class AudioEvent(
    val eventId: Int,
    val rank: Int,
    val startSec: Double,
    val endSec: Double,
    val durationSec: Double,
    val scoreMax: Double,
    val scoreMean: Double,
    val labelHint: String,
    val clipPath: String,
)

fun secondsToTimecode(seconds: Double): String {
    val millis = (seconds * 1000.0).toLong().coerceAtLeast(0)
    val h = millis / 3_600_000
    val m = (millis % 3_600_000) / 60_000
    val s = (millis % 60_000) / 1000
    val ms = millis % 1000
    return String.format(Locale.US, "%02d:%02d:%02d.%03d", h, m, s, ms)
}

fun friendlyLabel(label: String): String = when (label) {
    "sharp_transient" -> "sharp transient"
    "sustained_activity" -> "sustained activity"
    "mechanical_or_impact_like" -> "mechanical or impact like"
    "ambient_change" -> "ambient change"
    else -> "uncertain"
}
