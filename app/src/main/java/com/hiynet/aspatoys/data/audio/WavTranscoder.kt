package com.hiynet.aspatoys.data.audio

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * 把任意系统能解码的音频（mp3 / ogg / m4a / aac / flac / opus / wav…）转成 16 位 PCM WAV。
 *
 * AudioSkinMod 的 WavUtility 只认 RIFF/WAVE 的 PCM 与 32 位浮点；Win 版直接要求玩家选 wav，
 * 手机上没有现成的转换工具，所以在这里用 MediaCodec 解一遍。已经是 PCM/浮点 WAV 的原样保留。
 */
object WavTranscoder {
    /** 单条音频的时长上限：模组会把整段解成浮点数组常驻内存，太长的 BGM 会拖垮游戏。 */
    const val MaxDurationUs = 15L * 60 * 1_000_000

    fun transcode(context: Context, uri: Uri, output: File, progress: (String) -> Unit = {}) {
        val head = context.contentResolver.openInputStream(uri)?.use { input -> ByteArray(64).also { val n = input.read(it); if (n < 12) return@also } } ?: error("无法读取音频文件。")
        if (isPlainWav(head)) {
            progress("已是 WAV，直接使用")
            context.contentResolver.openInputStream(uri)?.use { input -> output.outputStream().use { input.copyTo(it) } } ?: error("无法读取音频文件。")
            if (isPlainWav(output.inputStream().use { s -> ByteArray(64).also { s.read(it) } })) return
        }
        decode(context, uri, output, progress)
    }

    /** RIFF/WAVE 且 fmt 格式码为 1（PCM）或 3（IEEE 浮点）。WAVE_FORMAT_EXTENSIBLE 等交给解码器重写。 */
    internal fun isPlainWav(head: ByteArray): Boolean {
        if (head.size < 36) return false
        if (String(head, 0, 4, Charsets.US_ASCII) != "RIFF" || String(head, 8, 4, Charsets.US_ASCII) != "WAVE") return false
        if (String(head, 12, 4, Charsets.US_ASCII) != "fmt ") return false
        val format = ByteBuffer.wrap(head, 20, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
        val bits = ByteBuffer.wrap(head, 34, 2).order(ByteOrder.LITTLE_ENDIAN).short.toInt()
        return (format == 1 && bits in setOf(8, 16, 24, 32)) || (format == 3 && bits == 32)
    }

    private fun decode(context: Context, uri: Uri, output: File, progress: (String) -> Unit) {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(context, uri, null)
            val track = (0 until extractor.trackCount).firstOrNull {
                extractor.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true
            } ?: error("文件里没有音轨，或系统不支持这种音频格式。")
            extractor.selectTrack(track)
            val input = extractor.getTrackFormat(track)
            val duration = if (input.containsKey(MediaFormat.KEY_DURATION)) input.getLong(MediaFormat.KEY_DURATION) else 0L
            require(duration <= MaxDurationUs) { "音频超过 15 分钟，请先剪短再导入。" }
            var sampleRate = input.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = input.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var floatOutput = false
            val mime = input.getString(MediaFormat.KEY_MIME)!!
            codec = MediaCodec.createDecoderByType(mime).apply { configure(input, null, null, 0); start() }

            RandomAccessFile(output, "rw").use { file ->
                file.setLength(0)
                file.write(ByteArray(44))
                var dataBytes = 0L
                val info = MediaCodec.BufferInfo()
                var inputDone = false
                var outputDone = false
                var lastReport = -1L
                while (!outputDone) {
                    if (!inputDone) {
                        val index = codec.dequeueInputBuffer(10_000)
                        if (index >= 0) {
                            val buffer = codec.getInputBuffer(index)!!
                            val size = extractor.readSampleData(buffer, 0)
                            if (size < 0) {
                                codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(index, 0, size, extractor.sampleTime, 0)
                                extractor.advance()
                            }
                        }
                    }
                    when (val index = codec.dequeueOutputBuffer(info, 10_000)) {
                        MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val format = codec.outputFormat
                            sampleRate = format.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            channels = format.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            floatOutput = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                                format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        }
                        MediaCodec.INFO_TRY_AGAIN_LATER, MediaCodec.INFO_OUTPUT_BUFFERS_CHANGED -> Unit
                        else -> if (index >= 0) {
                            val buffer = codec.getOutputBuffer(index)!!
                            if (info.size > 0) {
                                buffer.position(info.offset); buffer.limit(info.offset + info.size)
                                val pcm = if (floatOutput) floatToPcm16(buffer.slice().order(ByteOrder.nativeOrder())) else ByteArray(info.size).also { buffer.get(it) }
                                file.write(pcm)
                                dataBytes += pcm.size
                                val seconds = info.presentationTimeUs / 1_000_000
                                if (seconds != lastReport && seconds % 5 == 0L) {
                                    lastReport = seconds
                                    progress(if (duration > 0) "正在转换 WAV：${seconds}s / ${duration / 1_000_000}s" else "正在转换 WAV：${seconds}s")
                                }
                            }
                            codec.releaseOutputBuffer(index, false)
                            if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                        }
                    }
                }
                check(dataBytes > 0) { "没有解出任何音频数据。" }
                check(dataBytes < Int.MAX_VALUE - 64) { "转换后的 WAV 太大。" }
                file.seek(0)
                file.write(header(dataBytes.toInt(), sampleRate, channels))
            }
        } catch (error: Exception) {
            output.delete()
            throw if (error is IllegalArgumentException || error is IllegalStateException) error
            else IllegalStateException("无法转换这个音频：${error.message ?: error.javaClass.simpleName}", error)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            extractor.release()
        }
    }

    private fun floatToPcm16(buffer: ByteBuffer): ByteArray {
        val floats = buffer.asFloatBuffer()
        val out = ByteBuffer.allocate(floats.remaining() * 2).order(ByteOrder.LITTLE_ENDIAN)
        while (floats.hasRemaining()) out.putShort((floats.get().coerceIn(-1f, 1f) * 32767f).toInt().toShort())
        return out.array()
    }

    internal fun header(dataBytes: Int, sampleRate: Int, channels: Int): ByteArray {
        val bitsPerSample = 16
        val blockAlign = channels * bitsPerSample / 8
        return ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray(Charsets.US_ASCII)); putInt(36 + dataBytes)
            put("WAVE".toByteArray(Charsets.US_ASCII))
            put("fmt ".toByteArray(Charsets.US_ASCII)); putInt(16); putShort(1); putShort(channels.toShort())
            putInt(sampleRate); putInt(sampleRate * blockAlign); putShort(blockAlign.toShort()); putShort(bitsPerSample.toShort())
            put("data".toByteArray(Charsets.US_ASCII)); putInt(dataBytes)
        }.array()
    }
}
