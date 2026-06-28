package com.terin.gatepulse.analysis

import android.content.Context
import android.net.Uri
import com.terin.gatepulse.data.EventEntity
import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileWriter
import java.io.RandomAccessFile
import java.time.Instant
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlin.math.max
import kotlin.math.min

data class AnalysisOutput(val durationSec: Double, val events: List<EventEntity>)

class AnalysisEngine(private val context: Context) {
    fun analyze(
        analysisId: String,
        sourceUri: Uri,
        sourceDisplayName: String,
        outputDir: File,
        settings: AnalysisSettings = AnalysisSettings(),
        shouldContinue: () -> Boolean = { true },
        onProgress: (Int, String) -> Unit,
    ): AnalysisOutput {
        fun checkActive() {
            if (!shouldContinue()) throw CancellationException("Analysis cancelled")
        }
        require(isSupported(sourceDisplayName, sourceUri)) { "Unsupported audio file" }
        outputDir.mkdirs()
        val cacheDir = File(outputDir, "cache").also { it.mkdirs() }
        val clipsDir = File(outputDir, "clips").also { it.mkdirs() }
        val pcmFile = File(cacheDir, "decoded_s16le_16k_mono.pcm")
        onProgress(5, "Decoding")
        val decode = NativeAudioDecoder(context).decodeToPcm16(sourceUri, pcmFile, shouldContinue) { pct ->
            checkActive()
            onProgress(5 + pct / 4, "Decoding")
        }

        checkActive()
        onProgress(32, "Extracting features")
        val features = extractFeatureCsv(pcmFile, File(outputDir, "features.csv"), settings, shouldContinue) { pct ->
            onProgress(32 + pct / 3, "Extracting features")
        }
        checkActive()
        onProgress(66, "Scoring")
        val scores = computeScores(features, settings)
        val threshold = if (settings.threshold < 0.0) autoThreshold(scores) else settings.threshold
        val scored = scores.map { it.copy(isAbnormal = it.smoothedScore >= threshold) }
        writeScoresCsv(scored, File(outputDir, "scores.csv"))
        val events = mergeEvents(scored.filter { it.isAbnormal }, features, settings)
            .sortedByDescending { it.scoreMax }
            .mapIndexed { index, event -> event.copy(rank = index + 1) }
            .take(settings.topN)
            .sortedBy { it.startSec }
            .mapIndexed { index, event ->
                checkActive()
                val clip = File(clipsDir, "event_${(index + 1).toString().padStart(3, '0')}.wav")
                exportClip(pcmFile, clip, event.startSec, event.endSec, decode.durationSec, settings, shouldContinue)
                event.copy(eventId = index + 1, clipPath = "clips/${clip.name}")
            }

        checkActive()
        writeReportJson(sourceDisplayName, decode.durationSec, settings, threshold, events, File(outputDir, "report.json"))
        onProgress(100, "Completed")
        return AnalysisOutput(
            durationSec = decode.durationSec,
            events = events.map {
                EventEntity(
                    analysisId = analysisId,
                    rank = it.rank,
                    startSec = it.startSec,
                    endSec = it.endSec,
                    durationSec = it.durationSec,
                    scoreMax = it.scoreMax,
                    scoreMean = it.scoreMean,
                    labelHint = it.labelHint,
                    clipPath = File(outputDir, it.clipPath).absolutePath,
                )
            },
        )
    }

    private fun isSupported(name: String, uri: Uri): Boolean {
        val candidate = (name.ifBlank { uri.toString() }).lowercase(Locale.US)
        return listOf(".m4a", ".mp3", ".wav", ".aac").any { candidate.endsWith(it) }
    }

    private fun extractFeatureCsv(pcm: File, csv: File, settings: AnalysisSettings, shouldContinue: () -> Boolean, onProgress: (Int) -> Unit): List<FrameFeatures> {
        val window = (settings.windowSec * settings.sampleRate).toInt()
        val hop = (settings.hopSec * settings.sampleRate).toInt()
        val totalSamples = (pcm.length() / 2).toInt()
        if (totalSamples <= 0) return emptyList()
        val features = mutableListOf<FrameFeatures>()
        var prevSpectrum: DoubleArray? = null
        BufferedWriter(FileWriter(csv)).use { writer ->
            writer.write("frame_index,start_sec,end_sec,rms,log_rms,peak,crest_factor,zcr,spectral_centroid,spectral_bandwidth,spectral_flatness,spectral_rolloff,spectral_flux\n")
            RandomAccessFile(pcm, "r").use { raf ->
                var start = 0
                var index = 0
                while (start < totalSamples) {
                    if (!shouldContinue()) throw CancellationException("Analysis cancelled")
                    val frame = DoubleArray(window)
                    raf.seek(start.toLong() * 2)
                    val bytes = ByteArray(min(window, totalSamples - start) * 2)
                    raf.readFully(bytes)
                    for (i in bytes.indices step 2) {
                        val value = (bytes[i].toInt() and 0xff) or (bytes[i + 1].toInt() shl 8)
                        frame[i / 2] = value.toShort() / 32768.0
                    }
                    val startSec = start.toDouble() / settings.sampleRate
                    val endSec = min(start + window, totalSamples).toDouble() / settings.sampleRate
                    val (feature, spectrum) = extractFeatures(frame, settings.sampleRate, index, startSec, endSec, prevSpectrum)
                    prevSpectrum = spectrum
                    features += feature
                    writer.write("${feature.frameIndex},${feature.startSec},${feature.endSec},${feature.rms},${feature.logRms},${feature.peak},${feature.crestFactor},${feature.zcr},${feature.spectralCentroid},${feature.spectralBandwidth},${feature.spectralFlatness},${feature.spectralRolloff},${feature.spectralFlux}\n")
                    start += hop
                    index++
                    if (index % 25 == 0) onProgress(((start.toDouble() / totalSamples) * 100).toInt().coerceIn(0, 100))
                }
            }
        }
        return features
    }

    private fun computeScores(features: List<FrameFeatures>, settings: AnalysisSettings): List<FrameScore> {
        fun pair(values: List<Double>): Pair<Double, Double> {
            val med = median(values)
            return med to mad(values, med)
        }
        val baseline = mapOf(
            "logRms" to pair(features.map { it.logRms }),
            "peak" to pair(features.map { it.peak }),
            "flux" to pair(features.map { it.spectralFlux }),
            "centroid" to pair(features.map { it.spectralCentroid }),
            "flatness" to pair(features.map { it.spectralFlatness }),
            "zcr" to pair(features.map { it.zcr }),
            "bandwidth" to pair(features.map { it.spectralBandwidth }),
        )
        val raw = features.map { f ->
            val energy = baseline.getValue("logRms").let { robustZ(f.logRms, it.first, it.second) }
            val peak = baseline.getValue("peak").let { robustZ(f.peak, it.first, it.second) }
            val flux = baseline.getValue("flux").let { robustZ(f.spectralFlux, it.first, it.second) }
            val shape = listOf(
                baseline.getValue("centroid").let { robustZ(f.spectralCentroid, it.first, it.second) },
                baseline.getValue("flatness").let { robustZ(f.spectralFlatness, it.first, it.second) },
                baseline.getValue("zcr").let { robustZ(f.zcr, it.first, it.second) },
                baseline.getValue("bandwidth").let { robustZ(f.spectralBandwidth, it.first, it.second) },
            ).average()
            0.40 * energy + 0.25 * flux + 0.20 * peak + 0.15 * shape
        }
        return features.mapIndexed { i, f ->
            val window = raw.subList(max(0, i - 1), min(raw.size, i + 2))
            FrameScore(f.frameIndex, f.startSec, f.endSec, raw[i], median(window))
        }
    }

    private fun autoThreshold(scores: List<FrameScore>): Double {
        val values = scores.map { it.smoothedScore }.sorted()
        if (values.isEmpty()) return 0.0
        val percentile = values[(values.lastIndex * 0.95).toInt().coerceIn(values.indices)]
        val med = median(values)
        return max(percentile, med + 4.0 * mad(values, med))
    }

    private fun writeScoresCsv(scores: List<FrameScore>, csv: File) {
        BufferedWriter(FileWriter(csv)).use { writer ->
            writer.write("frame_index,start_sec,end_sec,raw_score,smoothed_score,is_abnormal\n")
            scores.forEach { writer.write("${it.frameIndex},${it.startSec},${it.endSec},${it.rawScore},${it.smoothedScore},${it.isAbnormal}\n") }
        }
    }

    private fun mergeEvents(scores: List<FrameScore>, features: List<FrameFeatures>, settings: AnalysisSettings): List<AudioEvent> {
        if (scores.isEmpty()) return emptyList()
        val events = mutableListOf<AudioEvent>()
        var current = mutableListOf<FrameScore>()
        fun finalize() {
            if (current.isEmpty()) return
            val duration = current.last().endSec - current.first().startSec
            if (duration >= settings.minEventSec) {
                val maxScoreFrame = current.maxBy { it.smoothedScore }
                val rep = features.getOrNull(maxScoreFrame.frameIndex) ?: features.first()
                val label = labelHint(rep, duration)
                events += AudioEvent(events.size + 1, 0, current.first().startSec, current.last().endSec, duration, current.maxOf { it.smoothedScore }, current.map { it.smoothedScore }.average(), label, "")
            }
            current = mutableListOf()
        }
        scores.sortedBy { it.startSec }.forEach { score ->
            val gap = current.lastOrNull()?.let { score.startSec - it.endSec } ?: 0.0
            if (current.isEmpty() || gap <= settings.mergeGapSec) current += score else {
                finalize()
                current += score
            }
        }
        finalize()
        return events
    }

    private fun labelHint(feature: FrameFeatures, duration: Double): String = when {
        duration < 2.0 && feature.crestFactor > 10.0 && feature.peak > 0.1 -> "sharp_transient"
        duration < 2.0 && feature.spectralFlux > 0.5 -> "sharp_transient"
        duration > 3.0 && feature.rms > 0.01 -> "sustained_activity"
        feature.peak > 0.05 && feature.spectralFlux > 0.3 && duration < 5.0 -> "mechanical_or_impact_like"
        feature.spectralFlatness < 0.2 || feature.spectralCentroid > 2000.0 -> "ambient_change"
        else -> "uncertain"
    }

    private fun exportClip(pcm: File, wav: File, startSec: Double, endSec: Double, totalDuration: Double, settings: AnalysisSettings, shouldContinue: () -> Boolean) {
        val startSample = ((startSec - settings.preRollSec).coerceAtLeast(0.0) * settings.sampleRate).toLong()
        val endSample = ((endSec + settings.postRollSec).coerceAtMost(totalDuration) * settings.sampleRate).toLong()
        val bytesToCopy = ((endSample - startSample).coerceAtLeast(0) * 2).toInt()
        RandomAccessFile(pcm, "r").use { input ->
            wav.outputStream().use { out ->
                writeWavHeader(out, bytesToCopy, settings.sampleRate)
                input.seek(startSample * 2)
                val buffer = ByteArray(64 * 1024)
                var remaining = bytesToCopy
                while (remaining > 0) {
                    if (!shouldContinue()) throw CancellationException("Analysis cancelled")
                    val read = input.read(buffer, 0, min(buffer.size, remaining))
                    if (read <= 0) break
                    out.write(buffer, 0, read)
                    remaining -= read
                }
            }
        }
    }

    private fun writeWavHeader(out: java.io.OutputStream, dataBytes: Int, sampleRate: Int) {
        fun le32(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte(), (v shr 16).toByte(), (v shr 24).toByte())
        fun le16(v: Int) = byteArrayOf(v.toByte(), (v shr 8).toByte())
        out.write("RIFF".toByteArray())
        out.write(le32(36 + dataBytes))
        out.write("WAVEfmt ".toByteArray())
        out.write(le32(16))
        out.write(le16(1))
        out.write(le16(1))
        out.write(le32(sampleRate))
        out.write(le32(sampleRate * 2))
        out.write(le16(2))
        out.write(le16(16))
        out.write("data".toByteArray())
        out.write(le32(dataBytes))
    }

    private fun writeReportJson(sourceName: String, duration: Double, settings: AnalysisSettings, threshold: Double, events: List<AudioEvent>, out: File) {
        val eventJson = events.joinToString(",\n") {
            """{"event_id":${it.eventId},"rank":${it.rank},"start_sec":${it.startSec},"end_sec":${it.endSec},"start_timecode":"${secondsToTimecode(it.startSec)}","end_timecode":"${secondsToTimecode(it.endSec)}","duration_sec":${it.durationSec},"score_max":${it.scoreMax},"score_mean":${it.scoreMean},"label_hint":"${it.labelHint}","clip_path":"${it.clipPath}"}"""
        }
        out.writeText(
            """{"input_file":"${sourceName.replace("\"", "\\\"")}","duration_sec":$duration,"sample_rate":${settings.sampleRate},"created_at":"${Instant.now()}","settings":${settings.toJson()},"summary":{"total_events":${events.size},"top_n":${settings.topN},"threshold_used":$threshold},"events":[$eventJson]}""",
        )
    }
}
