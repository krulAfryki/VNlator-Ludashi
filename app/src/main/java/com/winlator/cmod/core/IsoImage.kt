package com.winlator.cmod.core

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/**
 * Minimal ISO 9660 reader (with Joliet long names) for CD images: plain .iso (2048-byte sectors) and raw
 * 2352-byte images (.bin/.img/.mdf, Mode 1 or Mode 2 Form 1; also 2448 with subchannel data). Used to unpack a game disc into a folder that
 * Wine serves as a CD-ROM drive (see [VirtualDiscs]). UDF-only DVD images are not supported.
 *
 * The volume label and serial number are computed the way Wine's mountmgr does for a real CD (best volume
 * descriptor: Joliet if present; serial = byte-wise sum of that descriptor, NT order), so installers that check
 * them see the same values as on Windows.
 */
class IsoImage(private val channel: FileChannel) {
    private val sectorSize: Int
    private val dataOffset: Int
    val label: String
    val serial: Long
    private val rootExtent: Long
    private val rootSize: Long
    private val joliet: Boolean

    init {
        val layouts = listOf(2048 to 0, 2352 to 16, 2352 to 24, 2448 to 16, 2448 to 24)
        val layout = layouts.firstOrNull { (size, offset) ->
            val b = readRaw(16L * size + offset, 6)
            b != null && b[1] == 'C'.code.toByte() && b[2] == 'D'.code.toByte() && b[3] == '0'.code.toByte() &&
                b[4] == '0'.code.toByte() && b[5] == '1'.code.toByte()
        } ?: throw IOException("Not an ISO 9660 CD image (UDF-only DVD images are not supported)")
        sectorSize = layout.first
        dataOffset = layout.second

        var primary: ByteArray? = null
        var jolietDesc: ByteArray? = null
        var best: ByteArray? = null
        var bestType = -1
        for (sector in 16L until 16L + 64) {
            val d = readSector(sector)
            if (d[1] != 'C'.code.toByte() || d[2] != 'D'.code.toByte()) break
            val type = d[0].toInt() and 0xff
            if (type == 255) break
            if (type == 1 && primary == null) primary = d
            if (type == 2 && d[88] == 0x25.toByte() && d[89] == 0x2f.toByte() &&
                (d[90] == 0x40.toByte() || d[90] == 0x43.toByte() || d[90] == 0x45.toByte()) && jolietDesc == null) jolietDesc = d
            // mountmgr takes the descriptor with the highest type among the first ones (0x8000..0x9800).
            if (sector <= 19 && type > bestType && type < 255) { bestType = type; best = d }
        }
        val pvd = primary ?: throw IOException("No primary volume descriptor")
        val tree = jolietDesc ?: pvd
        joliet = jolietDesc != null
        rootExtent = le32(tree, 156 + 2)
        rootSize = le32(tree, 156 + 10)

        val desc = best ?: pvd
        val unicode = desc[88] == 0x25.toByte() && desc[89] == 0x2f.toByte() &&
            (desc[90] == 0x40.toByte() || desc[90] == 0x43.toByte() || desc[90] == 0x45.toByte())
        label = if (unicode) String(desc, 40, 32, Charsets.UTF_16BE).trimEnd(' ', '\u0000')
                else String(desc, 40, 32, Charsets.ISO_8859_1).trimEnd(' ', '\u0000')
        val sum = IntArray(4)
        for (i in 0 until 2048) sum[i and 3] = (sum[i and 3] + (desc[i].toInt() and 0xff)) and 0xff
        serial = (sum[0].toLong() shl 24) or (sum[1].toLong() shl 16) or (sum[2].toLong() shl 8) or sum[3].toLong()
    }

    class Entry(val path: String, val extent: Long, val size: Long, val directory: Boolean)

    /** All files and directories, parents first. */
    fun entries(): List<Entry> {
        val out = ArrayList<Entry>()
        val visited = HashSet<Long>()
        fun walk(extent: Long, size: Long, prefix: String, depth: Int) {
            if (depth > 32 || !visited.add(extent)) return
            val sectors = (size + 2047) / 2048
            val pending = ArrayList<Entry>()
            // Index in pending of the file whose last record had the multi-extent flag, or -1.
            var open = -1
            val names = HashSet<String>()
            for (s in 0 until sectors) {
                val d = readSector(extent + s)
                var pos = 0
                while (pos < 2048) {
                    val len = d[pos].toInt() and 0xff
                    if (len == 0) break
                    if (pos + len > 2048 || len < 34) break
                    val nameLen = d[pos + 32].toInt() and 0xff
                    val flags = d[pos + 25].toInt() and 0xff
                    val fileExtent = le32(d, pos + 2)
                    val fileSize = le32(d, pos + 10)
                    val special = nameLen == 1 && (d[pos + 33].toInt() == 0 || d[pos + 33].toInt() == 1)
                    if (!special && pos + 33 + nameLen <= 2048) {
                        var name = if (joliet) String(d, pos + 33, nameLen and 0xfe, Charsets.UTF_16BE)
                                   else decodeName(d, pos + 33, nameLen)
                        name = name.substringBefore(';')
                        if (!joliet && flags and 2 == 0) name = name.trimEnd('.')
                        name = name.replace('/', '_').replace('\\', '_').replace('\u0000', '_')
                        if (name.isNotEmpty() && name != "." && name != "..") {
                            val path = if (prefix.isEmpty()) name else "$prefix/$name"
                            val more = flags and 0x80 != 0
                            if (open >= 0 && pending[open].path == path) {
                                // Multi-extent file: the parts follow each other on the disc.
                                val first = pending[open]
                                pending[open] = Entry(path, first.extent, first.size + fileSize, false)
                                if (!more) open = -1
                            } else if (names.add(path)) {
                                // Later records with the same name are older versions (";1" after ";2").
                                pending.add(Entry(path, fileExtent, fileSize, flags and 2 != 0))
                                open = if (more && flags and 2 == 0) pending.lastIndex else -1
                            }
                        }
                    }
                    pos += len
                }
            }
            for (e in pending) {
                out.add(e)
                if (e.directory) walk(e.extent, e.size, e.path, depth + 1)
            }
        }
        walk(rootExtent, rootSize, "", 0)
        return out
    }

    /** Discs without Joliet made on Japanese Windows have Shift-JIS names. */
    private fun decodeName(b: ByteArray, off: Int, length: Int): String {
        if ((off until off + length).any { b[it] < 0 }) {
            try {
                return Charset.forName("windows-31j").newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(b, off, length)).toString()
            } catch (e: CharacterCodingException) {
                // Not Shift-JIS: keep the Latin-1 reading.
            }
        }
        return String(b, off, length, Charsets.ISO_8859_1)
    }

    /** Unpacks every file into [target]; [progress] gets (bytes done, bytes total). Throws on I/O errors. */
    fun extract(target: File, cancelled: () -> Boolean = { false }, progress: (Long, Long) -> Unit) {
        val list = entries()
        val total = list.filter { !it.directory }.sumOf { it.size }
        var done = 0L
        target.mkdirs()
        val buffer = ByteBuffer.allocate(sectorSize * 64)
        for (e in list) {
            if (cancelled()) throw IOException("cancelled")
            val out = File(target, e.path)
            if (!out.canonicalPath.startsWith(target.canonicalPath)) continue
            if (e.directory) { out.mkdirs(); continue }
            out.parentFile?.mkdirs()
            FileOutputStream(out).use { os ->
                var remaining = e.size
                var sector = e.extent
                while (remaining > 0) {
                    if (cancelled()) throw IOException("cancelled")
                    val count = minOf(64L, (remaining + 2047) / 2048).toInt()
                    buffer.clear(); buffer.limit(count * sectorSize)
                    var read = 0
                    while (read < count * sectorSize) {
                        val n = channel.read(buffer, sector * sectorSize + read)
                        if (n <= 0) throw IOException("Image is truncated (${e.path})")
                        read += n
                    }
                    val bytes = buffer.array()
                    for (i in 0 until count) {
                        val n = minOf(2048L, remaining).toInt()
                        os.write(bytes, i * sectorSize + dataOffset, n)
                        remaining -= n
                        done += n
                    }
                    sector += count
                    progress(done, total)
                }
            }
        }
        progress(total, total)
    }

    private fun readSector(sector: Long): ByteArray =
        readRaw(sector * sectorSize + dataOffset, 2048) ?: throw IOException("Cannot read sector $sector")

    private fun readRaw(position: Long, length: Int): ByteArray? {
        val buffer = ByteBuffer.allocate(length)
        var read = 0
        while (read < length) {
            val n = channel.read(buffer, position + read)
            if (n <= 0) return null
            read += n
        }
        return buffer.array()
    }

    private fun le32(b: ByteArray, off: Int): Long =
        (b[off].toLong() and 0xff) or ((b[off + 1].toLong() and 0xff) shl 8) or
            ((b[off + 2].toLong() and 0xff) shl 16) or ((b[off + 3].toLong() and 0xff) shl 24)
}
