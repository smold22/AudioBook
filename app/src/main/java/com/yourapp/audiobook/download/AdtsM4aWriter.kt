package com.yourapp.audiobook.download

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel

/**
 * Потоковый упаковщик ADTS-фреймов AAC в M4A (MP4) без перекодирования звука.
 *
 * Сырой `.aac` (ADTS), склеенный из HLS-сегментов, не содержит индекса и
 * длительности: ExoPlayer не может его перематывать и не знает `duration`.
 * Упаковка в M4A даёт плееру точную длительность и seek-индекс.
 *
 * В отличие от `MediaMuxer` (который писал кадр за кадром через JNI и упирался
 * в ~0.5 МБ/с), контейнер собирается напрямую: сразу пишутся `ftyp` и `mdat` с
 * сырыми AAC-кадрами, а `moov` с таблицами `stsz`/`stts`/`stsc`/`stco`
 * дописывается в конец при [finish]. Это позволяет скачивать книгу на полной
 * скорости сети.
 *
 * Использование: [feed] кусками в порядке следования потока, затем [finish].
 * При ошибке/отмене — [abort] (файл остаётся недописанным, его нужно удалить).
 */
internal class AdtsM4aWriter(private val outputFile: File) {

    private companion object {
        const val AAC_FRAME_SAMPLES = 1024
        const val MAX_FRAME_LENGTH = 8191
        const val MOVIE_TIMESCALE = 10000
        const val BUFFER_SIZE = 512 * 1024
        const val DATA_START = 40L // ftyp (24) + mdat header (16)
        const val MDAT_SIZE_OFFSET = 32L // размер mdat лежит по этому смещению

        val SAMPLE_RATES = intArrayOf(
            96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050,
            16000, 12000, 11025, 8000, 7350,
        )

        /** ftyp: major 'M4A ', compatible 'M4A ', 'isom'. */
        val FTYP = byteArrayOf(
            0, 0, 0, 24,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte(),
            0, 0, 0, 0,
            'M'.code.toByte(), '4'.code.toByte(), 'A'.code.toByte(), ' '.code.toByte(),
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte(),
        )

        val MATRIX = byteArrayOf(
            0x00, 0x01, 0x00, 0x00, 0, 0, 0, 0, 0, 0, 0, 0,
            0, 0, 0, 0, 0x00, 0x01, 0x00, 0x00, 0, 0, 0, 0,
            0, 0, 0, 0, 0, 0, 0, 0, 0x40, 0x00, 0x00, 0x00,
        )
    }

    private var channel: FileChannel? = null
    private var closed = false
    private var outputStarted = false

    // Параметры потока (из первого ADTS-заголовка).
    private var audioObjectType = 0
    private var freqIndex = 0
    private var channelConfig = 0
    private var sampleRate = 0

    // Индекс сэмплов.
    private var sizes = IntArray(4096)
    private var frameCount = 0
    private var dataSize = 0L

    // Буфер записи mdat.
    private val buffer = ByteArray(BUFFER_SIZE)
    private var bufferPos = 0

    // Парсер ADTS: границы фреймов могут попадать в середину куска.
    private var acc = ByteArray(MAX_FRAME_LENGTH * 2)
    private var pos = 0
    private var end = 0

    /** Количество успешно записанных ADTS-фреймов. */
    val framesWritten: Long get() = frameCount.toLong()

    /** Принимает очередной кусок ADTS-потока (границы фреймов могут быть любыми). */
    fun feed(data: ByteArray, offset: Int = 0, length: Int = data.size - offset) {
        check(!closed) { "AdtsM4aWriter уже закрыт" }
        var inPos = offset
        var remaining = length
        while (remaining > 0) {
            if (end == acc.size) compact()
            if (end == acc.size) acc = acc.copyOf(acc.size * 2)
            val chunk = minOf(remaining, acc.size - end)
            System.arraycopy(data, inPos, acc, end, chunk)
            end += chunk
            inPos += chunk
            remaining -= chunk
            consumeFrames()
        }
    }

    /** Завершает запись: дописывает `moov` и закрывает файл. */
    fun finish() {
        if (closed) return
        if (!outputStarted || frameCount == 0) {
            abort()
            throw IOException("В потоке не найдено ни одного ADTS-фрейма")
        }
        closed = true
        val ch = channel
        try {
            flushBuffer()
            if (ch == null) throw IOException("Файл не открыт")

            // Прописываем полный размер mdat (16 байт заголовка + данные).
            val sizeBuf = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN)
            sizeBuf.putLong(16L + dataSize)
            sizeBuf.flip()
            var writePos = MDAT_SIZE_OFFSET
            while (sizeBuf.hasRemaining()) {
                val n = ch.write(sizeBuf, writePos)
                if (n <= 0) throw IOException("Не удалось записать размер mdat")
                writePos += n
            }

            val moov = ByteBuffer.wrap(buildMoov())
            while (moov.hasRemaining()) ch.write(moov)
        } finally {
            runCatching { ch?.close() }
            channel = null
        }
    }

    /** Прерывает запись без попытки сделать файл валидным. */
    fun abort() {
        closed = true
        runCatching { channel?.close() }
        channel = null
        outputStarted = false
    }

    private fun compact() {
        val count = end - pos
        if (count > 0) System.arraycopy(acc, pos, acc, 0, count)
        pos = 0
        end = count
    }

    private fun consumeFrames() {
        while (end - pos >= 7) {
            if (!isSync(acc, pos)) {
                val next = findSyncOffset(pos + 1)
                if (next < 0) {
                    pos = if (acc[end - 1] == 0xFF.toByte()) end - 1 else end
                    return
                }
                pos = next
                continue
            }
            val frameLength = ((acc[pos + 3].toInt() and 0x03) shl 11) or
                ((acc[pos + 4].toInt() and 0xFF) shl 3) or
                ((acc[pos + 5].toInt() and 0xFF) shr 5)
            val headerLength = if (acc[pos + 1].toInt() and 0x01 == 1) 7 else 9
            if (frameLength < headerLength + 1 || frameLength > MAX_FRAME_LENGTH) {
                pos += 1
                continue
            }
            if (end - pos < frameLength) return
            writeFrame(acc, pos, headerLength, frameLength - headerLength)
            pos += frameLength
        }
    }

    private fun isSync(buf: ByteArray, offset: Int): Boolean =
        offset + 1 < end &&
            buf[offset] == 0xFF.toByte() &&
            (buf[offset + 1].toInt() and 0xF6) == 0xF0

    private fun findSyncOffset(from: Int): Int {
        for (i in from until end - 1) {
            if (isSync(acc, i)) return i
        }
        return -1
    }

    private fun writeFrame(buf: ByteArray, frameOffset: Int, headerLength: Int, payloadLength: Int) {
        if (!outputStarted) startOutput(buf, frameOffset)
        if (frameCount == sizes.size) sizes = sizes.copyOf(sizes.size * 2)
        sizes[frameCount] = payloadLength
        appendData(buf, frameOffset + headerLength, payloadLength)
        frameCount++
    }

    /** Открывает файл, разбирает параметры первого кадра и пишет ftyp + заголовок mdat. */
    private fun startOutput(buf: ByteArray, headerOffset: Int) {
        val b2 = buf[headerOffset + 2].toInt() and 0xFF
        val b3 = buf[headerOffset + 3].toInt() and 0xFF
        audioObjectType = ((b2 shr 6) and 0x03) + 1
        freqIndex = (b2 shr 2) and 0x0F
        channelConfig = ((b2 and 0x01) shl 2) or ((b3 shr 6) and 0x03)
        val sr = SAMPLE_RATES.getOrNull(freqIndex)
            ?: throw IOException("Неподдерживаемая частота дискретизации ADTS: index=$freqIndex")
        if (channelConfig == 0) {
            throw IOException("ADTS с описанием каналов в PCE не поддерживается")
        }
        sampleRate = sr

        outputFile.parentFile?.mkdirs()
        val fos = FileOutputStream(outputFile)
        val ch = fos.channel
        try {
            val head = ByteBuffer.allocate(FTYP.size + 16).order(ByteOrder.BIG_ENDIAN)
            head.put(FTYP)
            head.putInt(1) // size=1 -> 64-битный размер mdat в конце заголовка
            head.put('m'.code.toByte()).put('d'.code.toByte()).put('a'.code.toByte()).put('t'.code.toByte())
            head.putLong(0L) // заполним в finish()
            head.flip()
            while (head.hasRemaining()) ch.write(head)
        } catch (e: Exception) {
            runCatching { ch.close() }
            throw e
        }
        channel = ch
        bufferPos = 0
        outputStarted = true
    }

    private fun appendData(src: ByteArray, off: Int, len: Int) {
        var o = off
        var rem = len
        while (rem > 0) {
            if (bufferPos == buffer.size) flushBuffer()
            val chunk = minOf(rem, buffer.size - bufferPos)
            System.arraycopy(src, o, buffer, bufferPos, chunk)
            bufferPos += chunk
            o += chunk
            rem -= chunk
        }
        dataSize += len
    }

    private fun flushBuffer() {
        if (bufferPos == 0) return
        val ch = channel ?: return
        val bb = ByteBuffer.wrap(buffer, 0, bufferPos)
        while (bb.hasRemaining()) ch.write(bb)
        bufferPos = 0
    }

    // ---- Сборка moov ----

    private fun buildMoov(): ByteArray {
        val totalSamples = frameCount.toLong() * AAC_FRAME_SAMPLES
        val movieDuration = (totalSamples * MOVIE_TIMESCALE + sampleRate / 2) / sampleRate

        val mvhd = if (movieDuration <= 0xFFFFFFFFL) buildMvhdV0(movieDuration) else buildMvhdV1(movieDuration)
        val tkhd = if (movieDuration <= 0xFFFFFFFFL) buildTkhdV0(movieDuration) else buildTkhdV1(movieDuration)
        val mdhd = if (totalSamples <= 0xFFFFFFFFL) buildMdhdV0(totalSamples) else buildMdhdV1(totalSamples)

        val stsd = box("stsd", concat(be32(0), be32(1), buildMp4a()))
        val stts = box("stts", concat(be32(0), be32(1), be32(frameCount), be32(AAC_FRAME_SAMPLES)))
        val stsc = box("stsc", concat(be32(0), be32(1), be32(1), be32(frameCount), be32(1)))
        val stsz = buildStsz()
        val stco = box("stco", concat(be32(0), be32(1), be32(DATA_START.toInt())))
        val stbl = box("stbl", concat(stsd, stts, stsc, stsz, stco))

        val smhd = box("smhd", concat(be32(0), be16(0), be16(0)))
        val dref = box("dref", concat(be32(0), be32(1), box("url ", be32(1))))
        val dinf = box("dinf", dref)
        val minf = box("minf", concat(smhd, dinf, stbl))

        val hdlr = box("hdlr", concat(be32(0), be32(0), ascii("soun"), ByteArray(12), ascii("SoundHandler")))
        val mdia = box("mdia", concat(mdhd, hdlr, minf))
        val trak = box("trak", concat(tkhd, mdia))
        return box("moov", concat(mvhd, trak))
    }

    private fun buildMvhdV0(duration: Long): ByteArray {
        val b = ByteArrayOutputStream(100)
        val d = DataOutputStream(b)
        d.writeInt(0) // version/flags
        d.writeInt(0) // creation_time
        d.writeInt(0) // modification_time
        d.writeInt(MOVIE_TIMESCALE)
        d.writeInt(duration.toInt())
        d.writeInt(0x00010000) // rate
        d.writeShort(0x0100) // volume
        d.writeShort(0) // reserved
        d.writeLong(0) // reserved[2]
        d.write(MATRIX)
        d.write(ByteArray(24)) // pre_defined[6]
        d.writeInt(2) // next_track_ID
        return box("mvhd", b.toByteArray())
    }

    private fun buildMvhdV1(duration: Long): ByteArray {
        val b = ByteArrayOutputStream(112)
        val d = DataOutputStream(b)
        d.writeInt(0x01000000) // version=1
        d.writeLong(0) // creation_time
        d.writeLong(0) // modification_time
        d.writeInt(MOVIE_TIMESCALE)
        d.writeLong(duration)
        d.writeInt(0x00010000) // rate
        d.writeShort(0x0100) // volume
        d.writeShort(0) // reserved
        d.writeLong(0) // reserved[2]
        d.write(MATRIX)
        d.write(ByteArray(24)) // pre_defined[6]
        d.writeInt(2) // next_track_ID
        return box("mvhd", b.toByteArray())
    }

    private fun buildTkhdV0(duration: Long): ByteArray {
        val b = ByteArrayOutputStream(84)
        val d = DataOutputStream(b)
        d.writeInt(0x00000007) // version=0, flags: enabled | in_movie | in_preview
        d.writeInt(0) // creation_time
        d.writeInt(0) // modification_time
        d.writeInt(1) // track_ID
        d.writeInt(0) // reserved
        d.writeInt(duration.toInt())
        d.writeLong(0) // reserved[2]
        d.writeShort(0) // layer
        d.writeShort(0) // alternate_group
        d.writeShort(0x0100) // volume
        d.writeShort(0) // reserved
        d.write(MATRIX)
        d.writeInt(0) // width
        d.writeInt(0) // height
        return box("tkhd", b.toByteArray())
    }

    private fun buildTkhdV1(duration: Long): ByteArray {
        val b = ByteArrayOutputStream(96)
        val d = DataOutputStream(b)
        d.writeInt(0x01000007) // version=1, flags: enabled | in_movie | in_preview
        d.writeLong(0) // creation_time
        d.writeLong(0) // modification_time
        d.writeInt(1) // track_ID
        d.writeInt(0) // reserved
        d.writeLong(duration)
        d.writeLong(0) // reserved[2]
        d.writeShort(0) // layer
        d.writeShort(0) // alternate_group
        d.writeShort(0x0100) // volume
        d.writeShort(0) // reserved
        d.write(MATRIX)
        d.writeInt(0) // width
        d.writeInt(0) // height
        return box("tkhd", b.toByteArray())
    }

    private fun buildMdhdV0(duration: Long): ByteArray {
        val b = ByteArrayOutputStream(24)
        val d = DataOutputStream(b)
        d.writeInt(0) // version/flags
        d.writeInt(0) // creation_time
        d.writeInt(0) // modification_time
        d.writeInt(sampleRate)
        d.writeInt(duration.toInt())
        d.writeShort(0x55C4) // language "und"
        d.writeShort(0) // pre_defined
        return box("mdhd", b.toByteArray())
    }

    private fun buildMdhdV1(duration: Long): ByteArray {
        val b = ByteArrayOutputStream(36)
        val d = DataOutputStream(b)
        d.writeInt(0x01000000) // version=1
        d.writeLong(0) // creation_time
        d.writeLong(0) // modification_time
        d.writeInt(sampleRate)
        d.writeLong(duration)
        d.writeShort(0x55C4) // language "und"
        d.writeShort(0) // pre_defined
        return box("mdhd", b.toByteArray())
    }

    private fun buildMp4a(): ByteArray {
        val fixed = ByteBuffer.allocate(28).order(ByteOrder.BIG_ENDIAN)
        fixed.put(ByteArray(6)) // reserved
        fixed.putShort(1) // data_reference_index
        fixed.putShort(0) // version
        fixed.putShort(0) // revision
        fixed.putInt(0) // vendor
        fixed.putShort(channelConfig.toShort()) // channelcount
        fixed.putShort(16) // samplesize
        fixed.putShort(0) // pre_defined
        fixed.putShort(0) // reserved
        fixed.putShort((sampleRate ushr 16).toShort()) // samplerate: 16.16 fixed
        fixed.putShort((sampleRate and 0xFFFF).toShort())
        return box("mp4a", concat(fixed.array(), buildEsds()))
    }

    private fun buildEsds(): ByteArray {
        val asc0 = ((audioObjectType shl 3) or (freqIndex ushr 1)).toByte()
        val asc1 = (((freqIndex and 0x01) shl 7) or (channelConfig shl 3)).toByte()
        // ES_Descriptor(25) = ES_ID/flags(3) + DecoderConfigDescriptor(19) + SLConfigDescriptor(3)
        // DecoderConfigDescriptor(17) = 13 базовых полей + DecoderSpecificInfo(4)
        val payload = byteArrayOf(
            0, 0, 0, 0, // version/flags
            0x03, 0x19, // ES_Descriptor, length 25
            0x00, 0x00, 0x00, // ES_ID=0, flags=0
            0x04, 0x11, // DecoderConfigDescriptor, length 17
            0x40, 0x15, // objectTypeIndication=AAC, streamType=audio
            0x00, 0x03, 0x00, // bufferSizeDB (768)
            0x00, 0x00, 0x00, 0x00, // maxBitrate
            0x00, 0x00, 0x00, 0x00, // avgBitrate
            0x05, 0x02, asc0, asc1, // DecoderSpecificInfo: AudioSpecificConfig
            0x06, 0x01, 0x02, // SLConfigDescriptor
        )
        return box("esds", payload)
    }

    private fun buildStsz(): ByteArray {
        val size = 20 + 4 * frameCount
        val arr = ByteArray(size)
        val bb = ByteBuffer.wrap(arr).order(ByteOrder.BIG_ENDIAN)
        bb.putInt(size)
        bb.put('s'.code.toByte()).put('t'.code.toByte()).put('s'.code.toByte()).put('z'.code.toByte())
        bb.putInt(0) // version/flags
        bb.putInt(0) // sample_size = 0 -> размеры перечислены
        bb.putInt(frameCount)
        for (i in 0 until frameCount) bb.putInt(sizes[i])
        return arr
    }

    private fun box(type: String, payload: ByteArray): ByteArray {
        val out = ByteArray(8 + payload.size)
        val bb = ByteBuffer.wrap(out).order(ByteOrder.BIG_ENDIAN)
        bb.putInt(out.size)
        bb.put(ascii(type))
        bb.put(payload)
        return out
    }

    private fun concat(vararg parts: ByteArray): ByteArray {
        var total = 0
        for (p in parts) total += p.size
        val out = ByteArray(total)
        var pos = 0
        for (p in parts) {
            System.arraycopy(p, 0, out, pos, p.size)
            pos += p.size
        }
        return out
    }

    private fun ascii(s: String): ByteArray = s.toByteArray(Charsets.US_ASCII)

    private fun be16(v: Int): ByteArray = byteArrayOf(
        (v ushr 8 and 0xFF).toByte(),
        (v and 0xFF).toByte(),
    )

    private fun be32(v: Int): ByteArray = byteArrayOf(
        (v ushr 24 and 0xFF).toByte(),
        (v ushr 16 and 0xFF).toByte(),
        (v ushr 8 and 0xFF).toByte(),
        (v and 0xFF).toByte(),
    )
}
