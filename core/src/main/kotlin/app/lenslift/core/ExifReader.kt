package app.lenslift.core

import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.pow
import kotlin.math.roundToLong

class NoExifException(message: String = "no EXIF data") : IOException(message)

/**
 * Reads JPEG segments up to the image data and parses the EXIF APP1 segment.
 * Only the start of the stream is consumed, so it works on the first part of
 * an original streamed from the camera.
 */
fun readJpegExif(input: InputStream): Exif {
    val s = DataInputStream(BufferedInputStream(input, 64 * 1024))
    try {
        if (s.readUnsignedByte() != 0xFF || s.readUnsignedByte() != 0xD8) throw IOException("not a JPEG")
    } catch (_: EOFException) {
        throw IOException("not a JPEG")
    }
    try {
        while (true) {
            if (s.readUnsignedByte() != 0xFF) continue
            val marker = s.readUnsignedByte()
            when {
                marker == 0xFF || marker == 0x00 || marker == 0x01 || marker in 0xD0..0xD7 -> continue
                marker == 0xD9 || marker == 0xDA -> throw NoExifException()
            }
            val n = s.readUnsignedShort() - 2
            if (n < 0) throw NoExifException()
            val seg = ByteArray(n)
            s.readFully(seg)
            if (marker == 0xE1 && n > 6 && String(seg, 0, 6, Charsets.ISO_8859_1) == "Exif\u0000\u0000") {
                return parseTiffExif(seg.copyOfRange(6, n))
            }
        }
    } catch (_: EOFException) {
        throw NoExifException()
    }
}

private class Entry(val typ: Int, val count: Long, val data: ByteArray)

private val typeSize = mapOf(1 to 1, 2 to 1, 3 to 2, 4 to 4, 5 to 8, 7 to 1, 9 to 4, 10 to 8)

private class Tiff(val b: ByteArray, val order: ByteOrder) {
    private fun buf(data: ByteArray, off: Int = 0) = ByteBuffer.wrap(data, off, data.size - off).order(order)
    fun u16(off: Int) = buf(b, off).short.toInt() and 0xFFFF
    fun u32(off: Int) = buf(b, off).int.toLong() and 0xFFFFFFFFL

    /** The image file directory at [off], by tag. */
    fun ifd(off: Long): Map<Int, Entry> {
        val out = HashMap<Int, Entry>()
        if (off < 8 || off + 2 > b.size) return out
        val n = u16(off.toInt())
        for (i in 0 until n) {
            val p = off.toInt() + 2 + i * 12
            if (p + 12 > b.size) break
            val tag = u16(p)
            val typ = u16(p + 2)
            val count = u32(p + 4)
            val size = typeSize[typ] ?: continue
            if (count > (1 shl 20)) continue
            val total = (size * count).toInt()
            val data = if (total <= 4) {
                b.copyOfRange(p + 8, p + 8 + total)
            } else {
                val vo = u32(p + 8)
                if (vo + total > b.size) continue
                b.copyOfRange(vo.toInt(), vo.toInt() + total)
            }
            out[tag] = Entry(typ, count, data)
        }
        return out
    }

    fun str(e: Entry?): String {
        if (e == null || e.typ != 2) return ""
        return String(e.data, Charsets.UTF_8).trimEnd('\u0000').trim()
    }

    fun uint(e: Entry?): Long {
        if (e == null) return 0
        return when {
            e.typ == 3 && e.data.size >= 2 -> (buf(e.data).short.toLong() and 0xFFFF)
            (e.typ == 4 || e.typ == 9) && e.data.size >= 4 -> buf(e.data).int.toLong() and 0xFFFFFFFFL
            e.typ == 1 && e.data.isNotEmpty() -> (e.data[0].toLong() and 0xFF)
            else -> 0
        }
    }

    fun rational(e: Entry?): Pair<Long, Long> {
        if (e == null || e.typ != 5 || e.data.size < 8) return 0L to 0L
        val bb = buf(e.data)
        return (bb.int.toLong() and 0xFFFFFFFFL) to (bb.int.toLong() and 0xFFFFFFFFL)
    }

    fun srational(e: Entry?): Pair<Long, Long> {
        if (e == null || e.typ != 10 || e.data.size < 8) return 0L to 0L
        val bb = buf(e.data)
        return bb.int.toLong() to bb.int.toLong()
    }

    /** A GPS degrees/minutes/seconds triple. */
    fun degrees(e: Entry?): Double? {
        if (e == null || e.typ != 5 || e.data.size < 24) return null
        val bb = buf(e.data)
        val v = DoubleArray(3)
        for (i in 0..2) {
            val num = bb.int.toLong() and 0xFFFFFFFFL
            val den = bb.int.toLong() and 0xFFFFFFFFL
            if (den == 0L) return null
            v[i] = num.toDouble() / den
        }
        return v[0] + v[1] / 60 + v[2] / 3600
    }
}

fun parseTiffExif(b: ByteArray): Exif {
    if (b.size < 8) throw NoExifException()
    val order = when (String(b, 0, 2, Charsets.ISO_8859_1)) {
        "II" -> ByteOrder.LITTLE_ENDIAN
        "MM" -> ByteOrder.BIG_ENDIAN
        else -> throw NoExifException()
    }
    try {
        val t = Tiff(b, order)
        if (t.u16(2) != 42) throw NoExifException()
        val ifd0 = t.ifd(t.u32(4))
        var ex = Exif(make = t.str(ifd0[0x010F]), model = t.str(ifd0[0x0110]))
        ifd0[0x8769]?.let { e ->
            val sub = t.ifd(t.uint(e))
            val (en, ed) = t.rational(sub[0x829A])
            val (fn, fd) = t.rational(sub[0x829D])
            val (ln, ld) = t.rational(sub[0x920A])
            val (bn, bd) = t.srational(sub[0x9204])
            ex = ex.copy(
                taken = t.str(sub[0x9003]),
                exposure = if (ed != 0L && en != 0L) formatExposure(en, ed) else "",
                fnumber = if (fd != 0L) round(fn.toDouble() / fd, 1) else 0.0,
                iso = t.uint(sub[0x8827]).toInt(),
                focal = if (ld != 0L) round(ln.toDouble() / ld, 1) else 0.0,
                focal35 = t.uint(sub[0xA405]).toInt(),
                bias = if (bd != 0L) round(bn.toDouble() / bd, 2) else 0.0,
                lens = t.str(sub[0xA434]),
                width = t.uint(sub[0xA002]).toInt(),
                height = t.uint(sub[0xA003]).toInt(),
            )
        }
        ifd0[0x8825]?.let { e ->
            val gps = t.ifd(t.uint(e))
            var lat = t.degrees(gps[0x0002])
            var lon = t.degrees(gps[0x0004])
            if (lat != null && lon != null && (lat != 0.0 || lon != 0.0)) {
                if (t.str(gps[0x0001]).startsWith("S")) lat = -lat
                if (t.str(gps[0x0003]).startsWith("W")) lon = -lon
                ex = ex.copy(hasGps = true, lat = round(lat, 6), lon = round(lon, 6))
            }
        }
        return ex
    } catch (e: IndexOutOfBoundsException) {
        throw IOException("malformed EXIF: ${e.message}")
    } catch (e: java.nio.BufferUnderflowException) {
        throw IOException("malformed EXIF")
    }
}

fun formatExposure(num: Long, den: Long): String {
    val s = num.toDouble() / den
    if (s >= 1) return "%.1f".format(java.util.Locale.ROOT, s).removeSuffix(".0") + "s"
    return "1/${(1 / s).roundToLong()}"
}

private fun round(v: Double, places: Int): Double {
    val p = 10.0.pow(places)
    return Math.round(v * p) / p
}
