package com.winlator.cmod.core

import java.io.BufferedOutputStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.util.Locale

/**
 * The tracks of a CD image, read from the sheet next to it: .cue (one or several files), .ccd (CloneCD, .img) or .mds
 * (Alcohol, .mdf). Used for the music tracks of old games: [write] stores them where our mcicda.dll looks
 * (`.vncdda/toc.txt` in the disc folder, see wine-patches/mcicda/0001).
 */
object CdTracks {
    const val DIR = ".vncdda"
    private const val AUDIO_SECTOR = 2352
    private const val MAX_SHEET = 4L * 1024 * 1024

    /** [lba] is where the track starts on the disc, [offset] where that sector is in [file] (null: cannot be read). */
    class Track(val number: Int, val audio: Boolean, val lba: Long, val file: File?, val offset: Long, val sectorSize: Int) {
        /** Sectors up to the next track or the end of the file. */
        var sectors = 0L
            internal set
    }

    fun isSheet(name: String) = name.substringAfterLast('.', "").lowercase(Locale.ROOT) in setOf("cue", "ccd", "mds")

    /** The tracks of the disc [picked] belongs to (an image or its sheet); empty when there is no usable sheet. */
    fun find(picked: File): List<Track> {
        if (isSheet(picked.name)) return read(picked)
        val siblings = picked.parentFile?.listFiles { f -> f.isFile && isSheet(f.name) } ?: return emptyList()
        // The sheet with the image's own name first; a cue sheet may name several images.
        return siblings.sortedBy { !it.nameWithoutExtension.equals(picked.nameWithoutExtension, true) }.asSequence()
            .map { read(it) }.firstOrNull { tracks -> tracks.any { it.file?.name.equals(picked.name, true) } } ?: emptyList()
    }

    /** Never throws: a broken sheet only means no music. */
    fun read(sheet: File): List<Track> =
        try {
            if (sheet.length() > MAX_SHEET) emptyList()
            else when (sheet.extension.lowercase(Locale.ROOT)) {
                "cue" -> cue(sheet)
                "ccd" -> ccd(sheet)
                "mds" -> mds(sheet)
                else -> emptyList()
            }.takeIf { valid(it) } ?: emptyList()
        } catch (e: IOException) {
            emptyList()
        } catch (e: RuntimeException) {
            emptyList()
        }

    private fun valid(tracks: List<Track>) = tracks.isNotEmpty() && tracks.size <= 99 &&
        tracks.withIndex().all { (i, t) -> t.number == i + 1 && t.offset >= 0 && t.sectors > 0 } &&
        tracks.zipWithNext().all { (a, b) -> b.lba > a.lba }

    private fun sibling(sheet: File, name: String): File? {
        val base = name.replace('\\', '/').substringAfterLast('/')
        return sheet.parentFile?.listFiles()?.firstOrNull { it.isFile && it.name.equals(base, true) }
    }

    private fun sheetText(file: File): String {
        val bytes = file.readBytes()
        return try {
            Charsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
        } catch (e: CharacterCodingException) {
            String(bytes, Charset.forName("windows-31j"))
        }
    }

    private class CueTrack(val number: Int, val mode: String) { var index0 = -1L; var index1 = -1L; var pregap = 0L }
    private class CueFile(val file: File, val header: Long, val readable: Boolean) { val tracks = ArrayList<CueTrack>() }

    private fun cue(sheet: File): List<Track> {
        val files = ArrayList<CueFile>()
        for (raw in sheetText(sheet).lineSequence()) {
            val line = raw.trim()
            val words = line.split(Regex("\\s+"))
            when (words[0].uppercase(Locale.ROOT)) {
                "FILE" -> {
                    val name = if ('"' in line) line.substringAfter('"').substringBeforeLast('"')
                        else line.substringAfter(' ').trim().substringBeforeLast(' ').trim()
                    val file = sibling(sheet, name) ?: return emptyList()
                    val type = words.last().uppercase(Locale.ROOT)
                    val wave = if (type == "WAVE") waveData(file) else 0L
                    files.add(CueFile(file, wave ?: 0L, type == "BINARY" || type == "WAVE" && wave != null))
                }
                "TRACK" -> files.last().tracks.add(CueTrack(words[1].toInt(), words[2].uppercase(Locale.ROOT)))
                "PREGAP" -> files.last().tracks.last().pregap = frames(words[1])
                "INDEX" -> when (words[1].toInt()) {
                    0 -> files.last().tracks.last().index0 = frames(words[2])
                    1 -> files.last().tracks.last().index1 = frames(words[2])
                }
            }
        }
        val out = ArrayList<Track>()
        var base = 0L // disc sector where the current file starts, including the gaps that are not in any file
        for (f in files) {
            var offset = f.header
            var from = 0L
            var size = 0
            for (t in f.tracks) {
                val first = if (t.index0 >= 0) t.index0 else t.index1
                if (size != 0 || first == 0L) offset += (first - from) * size else return emptyList()
                from = first
                size = sectorSize(t.mode)
                base += t.pregap
                val start = offset + (t.index1 - first) * size
                val track = Track(t.number, t.mode == "AUDIO", base + t.index1, f.file.takeIf { f.readable }, start, size)
                out.lastOrNull()?.let { if (it.file == track.file && it.sectors == 0L) it.sectors = track.lba - t.pregap - it.lba }
                out.add(track)
            }
            val last = out.lastOrNull() ?: continue
            last.sectors = if (f.readable) (f.file.length() - last.offset) / last.sectorSize else 1
            base = last.lba + last.sectors
        }
        return out
    }

    private fun sectorSize(mode: String) = if (mode == "AUDIO" || mode == "CDG") AUDIO_SECTOR
        else mode.substringAfter('/', "2352").toInt()

    private fun frames(msf: String): Long {
        val (m, s, f) = msf.split(':').map { it.toLong() }
        return (m * 60 + s) * 75 + f
    }

    /** Offset of the samples of a 44.1 kHz 16-bit stereo .wav file, or null for any other format. */
    private fun waveData(file: File): Long? {
        val bytes = file.inputStream().use { s -> ByteArray(4096).let { it.copyOf(maxOf(0, s.read(it))) } }
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        if (bytes.size < 44 || String(bytes, 0, 4, Charsets.US_ASCII) != "RIFF") return null
        var pos = 12
        var pcm = false
        while (pos + 8 <= bytes.size) {
            val size = b.getInt(pos + 4)
            when (String(bytes, pos, 4, Charsets.US_ASCII)) {
                "fmt " -> pcm = b.getShort(pos + 8).toInt() == 1 && b.getShort(pos + 10).toInt() == 2 &&
                    b.getInt(pos + 12) == 44100 && b.getShort(pos + 22).toInt() == 16
                "data" -> return if (pcm) pos + 8L else null
            }
            if (size < 0) return null
            pos += 8 + size + (size and 1)
        }
        return null
    }

    /** CloneCD: "[Entry n]" sections with Point, Control and PLBA; the .img has every sector raw. */
    private fun ccd(sheet: File): List<Track> {
        val image = sibling(sheet, sheet.nameWithoutExtension + ".img") ?: return emptyList()
        val entries = ArrayList<HashMap<String, Long>>()
        var current: HashMap<String, Long>? = null
        for (raw in sheetText(sheet).lineSequence()) {
            val line = raw.trim()
            if (line.startsWith("[")) {
                current = if (line.startsWith("[Entry", true)) HashMap<String, Long>().also { entries.add(it) } else null
            } else if ('=' in line) {
                val value = line.substringAfter('=').trim()
                val number = if (value.startsWith("0x", true)) value.drop(2).toLongOrNull(16) else value.toLongOrNull()
                if (number != null) current?.put(line.substringBefore('=').trim().lowercase(Locale.ROOT), number)
            }
        }
        val tracks = entries.filter { (it["point"] ?: 0) in 1..99 && (it["session"] ?: 1L) == 1L }.sortedBy { it["point"] }.map {
            val lba = it["plba"] ?: return emptyList()
            Track(it["point"]!!.toInt(), (it["control"] ?: 0L) and 4 == 0L, lba, image, lba * AUDIO_SECTOR, AUDIO_SECTOR)
        }
        val leadOut = entries.firstOrNull { it["point"] == 0xa2L && (it["session"] ?: 1L) == 1L }?.get("plba")
        return lengths(tracks, leadOut ?: (image.length() / AUDIO_SECTOR))
    }

    /** Alcohol 120%: track blocks of 80 bytes; the .mdf may carry 96 bytes of subchannel data per sector. */
    private fun mds(sheet: File): List<Track> {
        val image = sibling(sheet, sheet.nameWithoutExtension + ".mdf") ?: return emptyList()
        val bytes = sheet.readBytes()
        if (String(bytes, 0, 16, Charsets.US_ASCII) != "MEDIA DESCRIPTOR") return emptyList()
        val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val session = b.getInt(0x50)
        val blocks = bytes[session + 0x0a].toInt() and 0xff
        val first = b.getInt(session + 0x14)
        val tracks = (0 until blocks).map { first + it * 0x50 }.filter { bytes[it + 4].toInt() in 1..99 }.map {
            Track(bytes[it + 4].toInt(), bytes[it].toInt() and 0x0f == 9, b.getInt(it + 0x24).toLong(), image, b.getLong(it + 0x28),
                b.getShort(it + 0x10).toInt())
        }
        return lengths(tracks, b.getInt(session + 4).toLong())
    }

    private fun lengths(tracks: List<Track>, leadOut: Long): List<Track> {
        tracks.forEachIndexed { i, t -> t.sectors = (tracks.getOrNull(i + 1)?.lba ?: leadOut) - t.lba }
        return tracks
    }

    /** Bytes [write] needs. */
    fun audioBytes(tracks: List<Track>) = tracks.filter { it.audio && it.file != null }.sumOf { it.sectors * AUDIO_SECTOR }

    /** Copies the audio tracks into [disc]; returns how many. A disc with data only gets nothing. */
    fun write(tracks: List<Track>, disc: File, cancelled: () -> Boolean = { false }, progress: (Long) -> Unit = {}): Int {
        if (tracks.none { it.audio && it.file != null }) return 0
        val dir = File(disc, DIR)
        dir.mkdirs()
        val toc = StringBuilder()
        var done = 0L
        var written = 0
        for (t in tracks) {
            var name = "-"
            if (t.audio && t.file != null) {
                name = String.format(Locale.ROOT, "track%02d.bin", t.number)
                RandomAccessFile(t.file, "r").use { input ->
                    BufferedOutputStream(File(dir, name).outputStream(), 1 shl 18).use { out ->
                        input.seek(t.offset)
                        val buffer = ByteArray(t.sectorSize * 64)
                        var left = t.sectors
                        while (left > 0) {
                            if (cancelled()) throw IOException("cancelled")
                            val count = minOf(64L, left).toInt()
                            var got = 0
                            while (got < count * t.sectorSize) {
                                val n = input.read(buffer, got, count * t.sectorSize - got)
                                if (n <= 0) break
                                got += n
                            }
                            // A short last track is filled with silence.
                            buffer.fill(0, got, count * t.sectorSize)
                            for (i in 0 until count) out.write(buffer, i * t.sectorSize, AUDIO_SECTOR)
                            left -= count
                            done += count.toLong() * AUDIO_SECTOR
                            progress(done)
                        }
                    }
                }
                written++
            }
            toc.append("${t.number} ${if (t.audio) "audio" else "data"} ${t.lba} $name\n")
        }
        toc.append("leadout ${tracks.last().let { it.lba + it.sectors }}\n")
        File(dir, "toc.txt").writeText(toc.toString())
        return written
    }
}
