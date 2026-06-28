package com.terin.gatepulse.analysis

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteOrder
import kotlinx.coroutines.CancellationException
import kotlin.math.roundToInt

data class DecodeResult(val durationSec: Double, val sampleRate: Int = 16000)

class NativeAudioDecoder(private val context: Context) {
    fun decodeToPcm16(uri: Uri, output: File, shouldContinue: () -> Boolean = { true }, onProgress: (Int) -> Unit): DecodeResult {
        val extractor = MediaExtractor()
        val afd = context.contentResolver.openAssetFileDescriptor(uri, "r") ?: error("Unable to open source audio")
        if (afd.length > 0) {
            extractor.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
        } else {
            extractor.setDataSource(afd.fileDescriptor)
        }

        val trackIndex = (0 until extractor.trackCount).firstOrNull {
            extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
        } ?: error("No audio track found")
        extractor.selectTrack(trackIndex)
        val inputFormat = extractor.getTrackFormat(trackIndex)
        val mime = inputFormat.getString(MediaFormat.KEY_MIME) ?: error("Missing audio mime type")
        val durationUs = if (inputFormat.containsKey(MediaFormat.KEY_DURATION)) inputFormat.getLong(MediaFormat.KEY_DURATION) else 0L
        val codec = MediaCodec.createDecoderByType(mime)

        val info = MediaCodec.BufferInfo()
        var inputDone = false
        var outputDone = false
        var outputSampleRate = inputFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
        var outputChannels = inputFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
        var lastProgress = -1
        fun reportProgress(presentationTimeUs: Long) {
            if (durationUs <= 0) return
            val progress = ((presentationTimeUs * 100) / durationUs).toInt().coerceIn(0, 100)
            if (progress != lastProgress) {
                lastProgress = progress
                onProgress(progress)
            }
        }

        try {
            codec.configure(inputFormat, null, null, 0)
            codec.start()

            output.parentFile?.mkdirs()
            FileOutputStream(output).use { out ->
                while (!outputDone) {
                    if (!shouldContinue()) throw CancellationException("Analysis cancelled")
                    if (!inputDone) {
                        val inputIndex = codec.dequeueInputBuffer(10_000)
                        if (inputIndex >= 0) {
                            val inputBuffer = codec.getInputBuffer(inputIndex)!!
                            val sampleSize = extractor.readSampleData(inputBuffer, 0)
                            if (sampleSize < 0) {
                                codec.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inputIndex, 0, sampleSize, extractor.sampleTime, 0)
                                extractor.advance()
                                reportProgress(extractor.sampleTime)
                            }
                        }
                    }

                    when (val outputIndex = codec.dequeueOutputBuffer(info, 10_000)) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val fmt = codec.outputFormat
                            outputSampleRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            outputChannels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceAtLeast(1)
                        }
                        MediaCodec.INFO_TRY_AGAIN_LATER -> Unit
                        else -> if (outputIndex >= 0) {
                            val buffer = codec.getOutputBuffer(outputIndex)!!
                            if (info.size > 0) {
                                buffer.position(info.offset)
                                buffer.limit(info.offset + info.size)
                                writeDownsampledMonoPcm16(buffer.order(ByteOrder.LITTLE_ENDIAN), info.size, outputSampleRate, outputChannels, out)
                                reportProgress(info.presentationTimeUs)
                            }
                            outputDone = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                            codec.releaseOutputBuffer(outputIndex, false)
                        }
                    }
                }
            }
        } finally {
            runCatching { codec.stop() }
            codec.release()
            extractor.release()
            afd.close()
        }
        return DecodeResult(durationSec = if (durationUs > 0) durationUs / 1_000_000.0 else output.length() / 2.0 / 16000.0)
    }

    private fun writeDownsampledMonoPcm16(
        buffer: java.nio.ByteBuffer,
        byteCount: Int,
        sourceRate: Int,
        channels: Int,
        out: FileOutputStream,
    ) {
        val sampleCount = byteCount / 2 / channels
        if (sampleCount <= 0) return
        val source = ShortArray(sampleCount)
        for (i in 0 until sampleCount) {
            var sum = 0
            repeat(channels) { sum += buffer.short.toInt() }
            source[i] = (sum / channels).toShort()
        }
        val targetCount = (sampleCount * 16000.0 / sourceRate).roundToInt().coerceAtLeast(1)
        val bytes = ByteArray(targetCount * 2)
        for (i in 0 until targetCount) {
            val sourceIndex = (i * sourceRate.toDouble() / 16000.0).toInt().coerceIn(0, source.lastIndex)
            val value = source[sourceIndex].toInt()
            bytes[i * 2] = (value and 0xff).toByte()
            bytes[i * 2 + 1] = ((value shr 8) and 0xff).toByte()
        }
        out.write(bytes)
    }
}
