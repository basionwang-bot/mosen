package com.mosen.phone.shell

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.roundToInt

/**
 * Decodes WAV (fast path) or MP3/OGG/M4A (MediaCodec fallback) clips into mono PCM16LE
 * resampled to the exact telephony uplink sample rate (e.g. 16 kHz or 24 kHz).
 */
internal object WavPcmDecoder {
    data class PcmData(val samples: ByteArray, val sampleRate: Int, val channels: Int)

    fun decodeToMonoPcm16(bytes: ByteArray, mimeType: String?, targetSampleRate: Int, cacheDir: File): ByteArray? {
        val decoded = parseWavPcm16(bytes) ?: decodeWithMediaCodec(bytes, mimeType, cacheDir) ?: return null
        return resampleMonoPcm16(decoded.samples, decoded.sampleRate, decoded.channels, targetSampleRate)
    }

    fun decodeFileToMonoPcm16(file: File, targetSampleRate: Int): ByteArray? {
        if (!file.exists() || file.length() < 44) return null
        val bytes = runCatching { file.readBytes() }.getOrNull() ?: return null
        val decoded = parseWavPcm16(bytes) ?: return null
        return resampleMonoPcm16(decoded.samples, decoded.sampleRate, decoded.channels, targetSampleRate)
    }

    fun parseWavPcm16(bytes: ByteArray): PcmData? {
        if (bytes.size < 44) return null
        if (bytes[0] != 'R'.code.toByte() || bytes[1] != 'I'.code.toByte() ||
            bytes[2] != 'F'.code.toByte() || bytes[3] != 'F'.code.toByte()
        ) {
            return null
        }
        if (bytes[8] != 'W'.code.toByte() || bytes[9] != 'A'.code.toByte() ||
            bytes[10] != 'V'.code.toByte() || bytes[11] != 'E'.code.toByte()
        ) {
            return null
        }
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        var offset = 12
        var audioFormat = 0
        var channels = 1
        var sampleRate = 0
        var bitsPerSample = 0
        var dataOffset = -1
        var dataSize = 0

        while (offset + 8 <= bytes.size) {
            val id = String(bytes, offset, 4, Charsets.US_ASCII)
            val chunkSize = buf.getInt(offset + 4)
            val payloadOffset = offset + 8
            if (chunkSize < 0 || payloadOffset > bytes.size) break
            val safeSize = minOf(chunkSize, bytes.size - payloadOffset)
            if (id == "fmt " && safeSize >= 16) {
                audioFormat = buf.getShort(payloadOffset).toInt() and 0xFFFF
                channels = (buf.getShort(payloadOffset + 2).toInt() and 0xFFFF).coerceAtLeast(1)
                sampleRate = buf.getInt(payloadOffset + 4)
                bitsPerSample = buf.getShort(payloadOffset + 14).toInt() and 0xFFFF
            } else if (id == "data") {
                dataOffset = payloadOffset
                dataSize = safeSize
                break
            }
            offset = payloadOffset + chunkSize + (chunkSize and 1)
        }

        if (audioFormat != 1 || bitsPerSample != 16 || sampleRate <= 0 || dataOffset < 0 || dataSize <= 0) {
            return null
        }
        val alignedSize = dataSize and -2
        return PcmData(
            samples = bytes.copyOfRange(dataOffset, dataOffset + alignedSize),
            sampleRate = sampleRate,
            channels = channels,
        )
    }

    private fun decodeWithMediaCodec(bytes: ByteArray, mimeType: String?, cacheDir: File): PcmData? {
        val ext = when {
            mimeType?.contains("ogg", ignoreCase = true) == true -> "ogg"
            mimeType?.contains("wav", ignoreCase = true) == true -> "wav"
            else -> "mp3"
        }
        val tmp = File(cacheDir, "decode_${System.nanoTime()}.$ext")
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            tmp.writeBytes(bytes)
            extractor.setDataSource(tmp.absolutePath)
            var trackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    trackIndex = i
                    format = f
                    break
                }
            }
            if (trackIndex < 0 || format == null) return null
            extractor.selectTrack(trackIndex)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: return null
            var outRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var outChannels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            codec = MediaCodec.createDecoderByType(mime).apply {
                configure(format, null, null, 0)
                start()
            }
            val output = ByteArrayOutputStream()
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)!!
                        val read = extractor.readSampleData(inBuf, 0)
                        if (read < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, read, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(info, 10_000)
                when {
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val chunk = ByteArray(info.size)
                            outBuf.get(chunk)
                            output.write(chunk)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val newFormat = codec.outputFormat
                        if (newFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            outRate = newFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        }
                        if (newFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            outChannels = newFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        }
                    }
                }
            }
            PcmData(output.toByteArray(), outRate, outChannels.coerceAtLeast(1))
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
            runCatching { tmp.delete() }
        }
    }

    fun resampleMonoPcm16(
        srcBytes: ByteArray,
        srcRate: Int,
        srcChannels: Int,
        dstRate: Int,
    ): ByteArray {
        val frameStride = srcChannels * 2
        val srcFrames = srcBytes.size / frameStride
        if (srcFrames <= 0) return ByteArray(0)
        if (srcChannels == 1 && srcRate == dstRate) return srcBytes

        val mono = ShortArray(srcFrames)
        for (i in 0 until srcFrames) {
            var sum = 0
            val base = i * frameStride
            for (ch in 0 until srcChannels) {
                val lo = srcBytes[base + ch * 2].toInt() and 0xFF
                val hi = srcBytes[base + ch * 2 + 1].toInt()
                sum += (hi shl 8) or lo
            }
            mono[i] = (sum / srcChannels).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
        }

        if (srcRate == dstRate) {
            val out = ByteArray(srcFrames * 2)
            for (i in 0 until srcFrames) {
                val s = mono[i].toInt()
                out[i * 2] = (s and 0xFF).toByte()
                out[i * 2 + 1] = ((s ushr 8) and 0xFF).toByte()
            }
            return out
        }

        val dstFrames = ((srcFrames.toDouble() * dstRate) / srcRate).roundToInt().coerceAtLeast(1)
        val out = ByteArray(dstFrames * 2)
        val ratio = srcRate.toDouble() / dstRate.toDouble()
        for (i in 0 until dstFrames) {
            val srcPos = i * ratio
            val idx0 = srcPos.toInt().coerceIn(0, srcFrames - 1)
            val idx1 = (idx0 + 1).coerceAtMost(srcFrames - 1)
            val frac = srcPos - idx0
            val sample = ((mono[idx0] * (1.0 - frac)) + (mono[idx1] * frac))
                .roundToInt()
                .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            out[i * 2] = (sample and 0xFF).toByte()
            out[i * 2 + 1] = ((sample ushr 8) and 0xFF).toByte()
        }
        return out
    }
}
