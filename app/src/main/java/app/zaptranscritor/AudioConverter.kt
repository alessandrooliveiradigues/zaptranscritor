package app.zaptranscritor

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Decodifica qualquer áudio suportado pelo Android (opus/ogg, m4a, mp3...) e grava
 * WAV 16 kHz mono 16-bit, dividido em pedaços de CHUNK_SECONDS.
 */
object AudioConverter {
    const val TARGET_RATE = 16000
    const val CHUNK_SECONDS = 600 // 10 min ≈ 19 MB (< 25 MB)

    fun toWavChunks(ctx: Context, uri: Uri, outDir: File): List<File> {
        val files = ArrayList<File>()
        val writer = ChunkWriter(outDir, files)
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            extractor.setDataSource(ctx, uri, null)
            var track = -1
            var fmt: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    track = i; fmt = f; break
                }
            }
            require(track >= 0 && fmt != null) { "arquivo sem faixa de áudio" }
            extractor.selectTrack(track)

            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()

            var srcRate = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var channels = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            var resampler = Resampler(srcRate)

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            while (!outputDone) {
                if (!inputDone) {
                    val ii = c.dequeueInputBuffer(10_000)
                    if (ii >= 0) {
                        val buf = c.getInputBuffer(ii)!!
                        val n = extractor.readSampleData(buf, 0)
                        if (n < 0) {
                            c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, n, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 10_000)
                when {
                    oi >= 0 -> {
                        if (info.size > 0) {
                            val out = c.getOutputBuffer(oi)!!
                            out.position(info.offset)
                            out.limit(info.offset + info.size)
                            val sb = out.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val shorts = ShortArray(sb.remaining())
                            sb.get(shorts)
                            val frames = shorts.size / channels
                            val mono = ShortArray(frames) { i ->
                                var s = 0
                                for (ch in 0 until channels) s += shorts[i * channels + ch]
                                (s / channels).toShort()
                            }
                            resampler.process(mono) { writer.write(it) }
                        }
                        c.releaseOutputBuffer(oi, false)
                        if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) outputDone = true
                    }
                    oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val nf = c.outputFormat
                        channels = nf.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                        val nr = nf.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                        if (nr != srcRate) { srcRate = nr; resampler = Resampler(nr) }
                    }
                }
            }
            writer.close()
            return files
        } catch (e: Exception) {
            writer.closeQuietly()
            files.forEach { it.delete() }
            throw e
        } finally {
            try { codec?.stop() } catch (_: Exception) {}
            codec?.release()
            extractor.release()
        }
    }

    private class ChunkWriter(private val dir: File, private val files: MutableList<File>) {
        private var raf: RandomAccessFile? = null
        private var count = 0L
        private val maxSamples = TARGET_RATE.toLong() * CHUNK_SECONDS
        private val buf = ByteArray(32768)
        private var bl = 0

        fun write(s: Short) {
            if (raf == null) open()
            buf[bl++] = (s.toInt() and 0xff).toByte()
            buf[bl++] = ((s.toInt() shr 8) and 0xff).toByte()
            if (bl == buf.size) flush()
            count++
            if (count >= maxSamples) finish()
        }

        private fun open() {
            val f = File(dir, "chunk_${System.nanoTime()}_${files.size}.wav")
            files.add(f)
            val r = RandomAccessFile(f, "rw")
            r.setLength(0)
            r.write(ByteArray(44))
            raf = r
            count = 0
        }

        private fun flush() { raf?.write(buf, 0, bl); bl = 0 }

        private fun finish() {
            val r = raf ?: return
            flush()
            val dataLen = (count * 2).toInt()
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
            h.put("RIFF".toByteArray()); h.putInt(36 + dataLen)
            h.put("WAVE".toByteArray()); h.put("fmt ".toByteArray())
            h.putInt(16); h.putShort(1); h.putShort(1)
            h.putInt(TARGET_RATE); h.putInt(TARGET_RATE * 2)
            h.putShort(2); h.putShort(16)
            h.put("data".toByteArray()); h.putInt(dataLen)
            r.seek(0); r.write(h.array()); r.close()
            raf = null
        }

        fun close() { if (raf != null) finish() }
        fun closeQuietly() { try { raf?.close() } catch (_: Exception) {}; raf = null }
    }
}
