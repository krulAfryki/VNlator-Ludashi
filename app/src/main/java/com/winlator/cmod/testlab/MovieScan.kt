package com.winlator.cmod.testlab

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Locale
import java.util.zip.Inflater

/** YES: movie files in the game folder. PROBABLY: names or signatures of movies inside archives. UNKNOWN: gave up. */
enum class MoviesInFiles { YES, PROBABLY, NONE_FOUND, UNKNOWN }

/** A movie: [path] relative to the game folder; inside an archive [archive] is that file and [path] the entry's name. */
data class MovieFile(val path: String, val format: String, val bytes: Long, val width: Int = 0, val height: Int = 0,
                     val seconds: Double = 0.0, val archive: String? = null)

/** [gaveUp]: the reading budget ran out before everything was looked at. */
data class MovieScanResult(val state: MoviesInFiles, val movies: List<MovieFile>, val gaveUp: Boolean = false)

/**
 * Does a game contain movies? Looks at the game folder (names and first bytes) and, within a strict reading budget,
 * into archives: their file lists where the format is known (XP3, Ren'Py), names at the start and end of the others,
 * and movie signatures at sampled places. Unity keeps movies without any name in its data files, so those are read
 * through, with their own larger budget, until the first movie. Nothing is decrypted: games with encrypted file lists and unnamed movies
 * stay NONE_FOUND (an archive called "movie" or "video" gives PROBABLY). Blocking: call off the UI thread.
 */
object MovieScan {
    /** [unityBytes] and [unityMillis] are for reading Unity's data files through, on top of the rest. */
    class Budget(val maxBytes: Long = 300L shl 20, val maxMillis: Long = 6000, val clock: () -> Long = System::currentTimeMillis,
                 val unityBytes: Long = 2L shl 30, val unityMillis: Long = 15_000)

    private const val MAX_FILES = 30_000
    private const val MAX_DEPTH = 8
    private const val MAX_MOVIES = 100
    private const val BIG = 500L * 1024
    private const val HEAD = 4 shl 20
    private const val TAIL = 2 shl 20
    private const val WINDOW = 64 * 1024
    private const val WINDOWS = 12
    private const val CHUNK = 1 shl 20
    /** Bytes of the chunk before that are searched again: more than a signature and what is looked at around it. */
    private const val OVERLAP = 128

    private val MOVIE_EXT = setOf("wmv", "mpg", "mpeg", "mpv", "m1v", "m2v", "mp4", "m4v", "avi", "ogv", "ogm", "webm", "mkv",
        "mov", "asf", "bik", "bk2", "usm", "omv", "wm2", "flv", "swf", "smk", "amv")
    /** Never looked into: programs, pictures, sound and text. */
    private val SKIP_EXT = setOf("exe", "dll", "sys", "png", "jpg", "jpeg", "bmp", "tga", "webp", "gif", "tlg", "wav", "mp3",
        "ogg", "opus", "m4a", "wma", "mid", "midi", "flac", "nwa", "owp", "at9", "ttf", "otf", "ttc", "txt", "ini", "log",
        "pdf", "chm", "htm", "html", "so", "pdb", "ico")
    /** A file that makes "<name>_Data" a Unity data folder. */
    private val UNITY_MARK = Regex("""^(.*_data/)(maindata|globalgamemanagers|resources\.assets|sharedassets0\.assets|managed/.*)$""")
    /** Unity's own files, which hold movies without a file name; big ones may be cut in ".split" parts. */
    private val UNITY_FILE = Regex("""(\.(assets|resource|ress)(\.split\d+)?|/(maindata|level\d+)(\.split\d+)?)$""")
    private val MP4_BRANDS = setOf("isom", "mp41", "mp42", "avc1", "M4V ", "qt  ", "iso2")
    private val ARCHIVE_HINT = Regex("""(^|[^a-z])(movie|movies|video|videos|mov|mv|op|opening)([^a-z]|\d|$)""")
    private val NAME_EXT = listOf("wmv", "mpg", "mpeg", "mpv", "mp4", "m4v", "avi", "ogv", "webm", "mkv", "bik", "bk2", "usm", "omv")

    private class Found(val file: File, val rel: String, val length: Long, val modified: Long)

    private class Run(val budget: Budget) {
        var start = budget.clock()
        var read = 0L
        var gaveUp = false
        fun exhausted(): Boolean {
            if (read >= budget.maxBytes || budget.clock() - start >= budget.maxMillis) gaveUp = true
            return gaveUp
        }

        /** Up to [length] bytes at [offset]; empty when the budget is gone or the file cannot be read. */
        fun bytes(file: RandomAccessFile, offset: Long, length: Int): ByteArray {
            if (exhausted()) return ByteArray(0)
            return try {
                val size = file.length()
                if (offset < 0 || offset >= size) return ByteArray(0)
                val out = ByteArray(minOf(length.toLong(), size - offset).toInt())
                file.seek(offset)
                file.readFully(out)
                read += out.size
                out
            } catch (e: IOException) {
                ByteArray(0)
            }
        }
    }

    private fun walk(root: File): List<Found>? {
        if (!root.isDirectory || root.list() == null) return null
        val out = ArrayList<Found>()
        fun visit(dir: File, prefix: String, depth: Int) {
            for (f in dir.listFiles().orEmpty().sortedBy { it.name }) {
                if (out.size >= MAX_FILES) return
                if (f.isDirectory) {
                    if (depth < MAX_DEPTH) visit(f, "$prefix${f.name}/", depth + 1)
                } else out.add(Found(f, prefix + f.name, f.length(), f.lastModified()))
            }
        }
        visit(root, "", 0)
        return out
    }

    fun scan(gameDir: File, budget: Budget = Budget()): MovieScanResult {
        val files = walk(gameDir) ?: return MovieScanResult(MoviesInFiles.UNKNOWN, emptyList())
        return scan(files, budget)
    }

    private fun scan(files: List<Found>, budget: Budget): MovieScanResult {
        val run = Run(budget)
        val loose = ArrayList<MovieFile>()
        val inside = ArrayList<MovieFile>()
        val archives = ArrayList<Found>()
        var hinted = false

        // Names first: they cost nothing and must not be lost when the budget runs out.
        for (f in files) {
            val name = f.file.name.lowercase(Locale.ROOT)
            val ext = name.substringAfterLast('.', "")
            if (ext in MOVIE_EXT) {
                probe(run, f, ext)?.let { add(loose, it) }
            } else if (f.length >= BIG && ext !in SKIP_EXT) archives.add(f)
        }
        // Movies under another extension (.dat, .bin, .pak, .xp3 that is really a WMV...).
        var others: MutableList<Found> = ArrayList()
        for (f in archives) {
            val movie = if (run.exhausted()) null else probe(run, f, null)
            if (movie != null) add(loose, movie) else others.add(f)
        }
        if (loose.isEmpty()) {
            val started = budget.clock()
            val searched = unity(run, files, inside)
            // Its time is its own: the other archives keep theirs.
            run.start += budget.clock() - started
            others = others.filterTo(ArrayList()) { it.rel !in searched }
        }
        // Archives: the likely ones first (by name, then the big ones).
        others.sortWith(compareBy<Found>({ !hint(it.rel) }, { -it.length }))
        for (f in others) {
            if (hint(f.rel)) hinted = true
            if (loose.isNotEmpty() || inside.size >= MAX_MOVIES || run.exhausted()) continue
            lookInside(run, f, inside)
        }
        // An archive that only its name speaks for is listed too.
        if (loose.isEmpty()) for (f in others) if (hint(f.rel) && inside.none { it.archive == f.rel })
            add(inside, MovieFile("", "", f.length, archive = f.rel))
        val movies = loose + inside
        val state = when {
            loose.isNotEmpty() -> MoviesInFiles.YES
            inside.isNotEmpty() || hinted -> MoviesInFiles.PROBABLY
            run.gaveUp -> MoviesInFiles.UNKNOWN
            else -> MoviesInFiles.NONE_FOUND
        }
        return MovieScanResult(state, movies.take(MAX_MOVIES), run.gaveUp)
    }

    /** An archive called movie/video/op, or one in such a folder. */
    private fun hint(rel: String) = ARCHIVE_HINT.containsMatchIn(rel.lowercase(Locale.ROOT).substringBeforeLast('.'))

    // ---- Unity ----

    /**
     * Reads Unity's data files through until the first movie (Unity 4: a MovieTexture is a bare Ogg Theora stream;
     * later: a VideoClip is an MP4 or WebM file). Returns the files that need no other look.
     */
    private fun unity(run: Run, files: List<Found>, out: MutableList<MovieFile>): Set<String> {
        val folders = files.mapNotNullTo(HashSet()) { UNITY_MARK.find(it.rel.lowercase(Locale.ROOT))?.groupValues?.get(1) }
        if (folders.isEmpty()) return emptySet()
        val data = files.filter { f ->
            val rel = f.rel.lowercase(Locale.ROOT)
            UNITY_FILE.containsMatchIn(rel) && folders.any { rel.startsWith(it) }
        // Where a movie is likely first; the ".resS" files are mostly textures.
        }.sortedWith(compareBy<Found>({ it.rel.lowercase(Locale.ROOT).contains(".ress") }, { -it.length }))
        val searched = HashSet<String>()
        val start = run.budget.clock()
        var read = 0L
        val buffer = ByteArray(OVERLAP + CHUNK)
        for (f in data) {
            try {
                RandomAccessFile(f.file, "r").use { file ->
                    var kept = 0
                    while (true) {
                        if (read >= run.budget.unityBytes || run.budget.clock() - start >= run.budget.unityMillis) {
                            run.gaveUp = true
                            return searched
                        }
                        val n = file.read(buffer, kept, CHUNK)
                        if (n <= 0) break
                        read += n
                        val end = kept + n
                        val format = movieIn(buffer, end)
                        if (format != null) {
                            add(out, MovieFile("", format, f.length, archive = f.rel))
                            searched.add(f.rel)
                            return searched
                        }
                        kept = minOf(OVERLAP, end)
                        buffer.copyInto(buffer, 0, end - kept, end)
                    }
                    searched.add(f.rel)
                }
            } catch (e: IOException) {
                // Unreadable: the sampled look may still say something.
            }
        }
        return searched
    }

    /** The first Theora, MP4 or WebM header in the first [end] bytes of [b]. */
    private fun movieIn(b: ByteArray, end: Int): String? {
        for (i in 0 until end - 16) {
            when (b[i]) {
                // The first packet of a Theora stream.
                0x80.toByte() -> if (b.at(i + 1, "theora")) return "Ogg Theora"
                'f'.code.toByte() -> if (i >= 4 && b.at(i, "ftyp") && be32(b, i - 4) in 8..64 &&
                    MP4_BRANDS.any { b.at(i + 4, it) }) return "MP4"
                // An EBML header that names its kind of document.
                0x1A.toByte() -> if (be32(b, i) == 0x1A45DFA3L) {
                    for (j in i + 4 until minOf(end - 8, i + 64)) if (b.at(j, "webm") || b.at(j, "matroska")) return "WebM/MKV"
                }
            }
        }
        return null
    }

    // ---- single files ----

    private fun be16(b: ByteArray, o: Int) = ((b[o].toInt() and 255) shl 8) or (b[o + 1].toInt() and 255)
    private fun be32(b: ByteArray, o: Int) = (be16(b, o).toLong() shl 16) or be16(b, o + 2).toLong()
    private fun le16(b: ByteArray, o: Int) = (b[o].toInt() and 255) or ((b[o + 1].toInt() and 255) shl 8)
    private fun le32(b: ByteArray, o: Int) = le16(b, o).toLong() or (le16(b, o + 2).toLong() shl 16)
    private fun le64(b: ByteArray, o: Int) = le32(b, o) or (le32(b, o + 4) shl 32)

    private fun ByteArray.at(offset: Int, ascii: String): Boolean =
        offset >= 0 && offset + ascii.length <= size && ascii.indices.all { this[offset + it] == ascii[it].code.toByte() }

    private fun ByteArray.indexOf(needle: ByteArray, from: Int = 0): Int {
        var i = from
        val first = needle[0]
        while (i <= size - needle.size) {
            if (this[i] == first) {
                var j = 1
                while (j < needle.size && this[i + j] == needle[j]) j++
                if (j == needle.size) return i
            }
            i++
        }
        return -1
    }

    private fun guid(hex: String) = ByteArray(16) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }
    private val ASF = guid("3026B2758E66CF11A6D900AA0062CE6C")
    private val ASF_FILE = guid("A1DCAB8C47A9CF118EE400C00C205365")
    private val ASF_STREAM = guid("9107DCB7B7A9CF118EE600C00C205365")
    private val ASF_VIDEO = guid("C0EF19BC4D5BCF11A8FD00805F5C442B")
    private val MPEG_PACK = byteArrayOf(0, 0, 1, 0xBA.toByte())
    private val MPEG_SEQ = byteArrayOf(0, 0, 1, 0xB3.toByte())

    /**
     * The movie in [f] judged by its first bytes, or null. [ext] is set for a file named like a movie: it then counts
     * unless its content says it has no video (a sound file in an ASF or MP4 container).
     */
    private fun probe(run: Run, f: Found, ext: String?): MovieFile? {
        val named = ext?.let { MovieFile(f.rel, it.uppercase(Locale.ROOT), f.length) }
        return try {
            RandomAccessFile(f.file, "r").use { file ->
                val head = run.bytes(file, 0, 64 * 1024)
                if (head.size < 16) return@use named
                when (kind(head, 0)) {
                    "ASF" -> asf(head)?.let { MovieFile(f.rel, "WMV/ASF", f.length, it.first, it.second, it.third) }
                    "MPEG" -> mpeg(run, file, head, f)
                    "MPEG-V" -> mpeg(run, file, head, f)
                    "AVI" -> if (head.size >= 72 && head.at(24, "avih"))
                        MovieFile(f.rel, "AVI", f.length, le32(head, 64).toInt(), le32(head, 68).toInt(),
                            le32(head, 32) * le32(head, 48) / 1e6)
                    else MovieFile(f.rel, "AVI", f.length)
                    "MP4" -> mp4(run, file, f)
                    "MKV" -> MovieFile(f.rel, "WebM/MKV", f.length)
                    "OGG" -> if (head.indexOf("\u0080theora".toByteArray(Charsets.ISO_8859_1)) >= 0)
                        MovieFile(f.rel, "Ogg Theora", f.length) else named?.takeIf { ext == "omv" }
                    "BIK" -> MovieFile(f.rel, "Bink", f.length, le32(head, 20).toInt(), le32(head, 24).toInt(),
                        le32(head, 32).let { rate -> if (rate > 0) le32(head, 8) * le32(head, 32 + 4).toDouble() / rate else 0.0 })
                    "CRID" -> MovieFile(f.rel, "CriWare USM", f.length)
                    else -> named
                }
            }
        } catch (e: IOException) {
            named
        }
    }

    /** What starts at [o] of [b]. */
    private fun kind(b: ByteArray, o: Int): String? = when {
        o + 16 > b.size -> null
        (0 until 16).all { b[o + it] == ASF[it] } -> "ASF"
        b.at(o, "\u0000\u0000\u0001") && b[o + 3] == 0xBA.toByte() && (b[o + 4].toInt() and 0xC4 == 0x44 || b[o + 4].toInt() and 0xF1 == 0x21) -> "MPEG"
        b.at(o, "\u0000\u0000\u0001") && b[o + 3] == 0xB3.toByte() -> "MPEG-V"
        b.at(o, "RIFF") && b.at(o + 8, "AVI ") -> "AVI"
        b.at(o + 4, "ftyp") && !b.at(o + 8, "M4A ") && !b.at(o + 8, "M4B ") && !b.at(o + 8, "avif") && !b.at(o + 8, "heic") && !b.at(o + 8, "mif1") -> "MP4"
        be32(b, o) == 0x1A45DFA3L -> "MKV"
        b.at(o, "OggS") -> "OGG"
        (b.at(o, "BIK") && "bdfghik".indexOf(b[o + 3].toInt().toChar()) >= 0) || (b.at(o, "KB2") && b[o + 3].toInt().toChar() in 'a'..'z') -> "BIK"
        b.at(o, "CRID") -> "CRID"
        else -> null
    }

    /** Width, height and length of an ASF header; null when it has streams but no video (a .wma). */
    private fun asf(head: ByteArray): Triple<Int, Int, Double>? {
        var width = 0
        var height = 0
        var seconds = 0.0
        var video = false
        var streams = 0
        var o = 30
        while (o + 24 <= head.size) {
            val size = le64(head, o + 16)
            if (size < 24) break
            fun matches(id: ByteArray) = (0 until 16).all { head[o + it] == id[it] }
            if (matches(ASF_FILE) && o + 104 <= head.size)
                seconds = maxOf(0.0, le64(head, o + 64) / 1e7 - le64(head, o + 80) / 1e3)
            if (matches(ASF_STREAM) && o + 40 <= head.size) {
                streams++
                if ((0 until 16).all { head[o + 24 + it] == ASF_VIDEO[it] } && o + 86 <= head.size) {
                    video = true
                    width = le32(head, o + 78).toInt()
                    height = le32(head, o + 82).toInt()
                }
            }
            if (size > head.size) break
            o += size.toInt()
        }
        return if (streams > 0 && !video) null else Triple(width, height, seconds)
    }

    /** System clock reference of the MPEG pack header at [o], in seconds. */
    private fun scr(b: ByteArray, o: Int): Double? {
        if (o + 10 > b.size) return null
        fun u(i: Int) = b[o + i].toInt() and 255
        val ticks = if (u(4) and 0xC0 == 0x40)
            ((u(4) shr 3 and 7).toLong() shl 30) or ((u(4) and 3).toLong() shl 28) or (u(5).toLong() shl 20) or
                ((u(6) shr 3).toLong() shl 15) or ((u(6) and 3).toLong() shl 13) or (u(7).toLong() shl 5) or (u(8) shr 3).toLong()
        else ((u(4) shr 1 and 7).toLong() shl 30) or (u(5).toLong() shl 22) or ((u(6) shr 1).toLong() shl 15) or
            (u(7).toLong() shl 7) or (u(8) shr 1).toLong()
        return ticks / 90000.0
    }

    private fun mpeg(run: Run, file: RandomAccessFile, head: ByteArray, f: Found): MovieFile {
        var width = 0
        var height = 0
        val seq = head.indexOf(MPEG_SEQ)
        if (seq >= 0 && seq + 7 < head.size) {
            val v = be32(head, seq + 4)
            width = (v shr 20).toInt() and 0xFFF
            height = (v shr 8).toInt() and 0xFFF
        }
        var seconds = 0.0
        if (head.indexOf(MPEG_PACK) == 0) {
            val tail = run.bytes(file, maxOf(0L, f.length - 64 * 1024), 64 * 1024)
            var last = -1
            var at = tail.indexOf(MPEG_PACK)
            while (at >= 0) { last = at; at = tail.indexOf(MPEG_PACK, at + 4) }
            val from = scr(head, 0)
            val to = if (last >= 0) scr(tail, last) else null
            if (from != null && to != null && to > from) seconds = to - from
        }
        return MovieFile(f.rel, "MPEG", f.length, width, height, seconds)
    }

    /** Walks the top level boxes to moov (often at the end) for length and size; no video track: null. */
    private fun mp4(run: Run, file: RandomAccessFile, f: Found): MovieFile? {
        var o = 0L
        var boxes = 0
        while (o + 8 <= f.length && boxes++ < 64) {
            val header = run.bytes(file, o, 16)
            if (header.size < 8) break
            var size = be32(header, 0)
            if (size == 1L && header.size >= 16) size = (be32(header, 8) shl 32) or be32(header, 12)
            else if (size == 0L) size = f.length - o
            if (size < 8) break
            if (header.at(4, "moov")) {
                val moov = run.bytes(file, o, minOf(size, 4L shl 20).toInt())
                var seconds = 0.0
                val mvhd = moov.indexOf("mvhd".toByteArray())
                if (mvhd >= 0 && mvhd + 40 <= moov.size) {
                    val long = moov[mvhd + 4].toInt() == 1
                    val scale = be32(moov, mvhd + if (long) 24 else 16)
                    val duration = if (long) (be32(moov, mvhd + 28) shl 32) or be32(moov, mvhd + 32) else be32(moov, mvhd + 20)
                    if (scale > 0) seconds = duration.toDouble() / scale
                }
                var width = 0
                var height = 0
                var at = moov.indexOf("tkhd".toByteArray())
                while (at >= 4 && width == 0) {
                    val end = at - 4 + be32(moov, at - 4)
                    if (end >= at + 12 && end <= moov.size) {
                        width = be16(moov, end.toInt() - 8)
                        height = be16(moov, end.toInt() - 4)
                    }
                    at = moov.indexOf("tkhd".toByteArray(), at + 4)
                }
                val soundOnly = width == 0 && moov.indexOf("soun".toByteArray()) >= 0 && moov.indexOf("vide".toByteArray()) < 0
                return if (soundOnly) null else MovieFile(f.rel, "MP4", f.length, width, height, seconds)
            }
            o += size
        }
        return MovieFile(f.rel, "MP4", f.length)
    }

    // ---- archives ----

    private fun lookInside(run: Run, f: Found, out: MutableList<MovieFile>) {
        try {
            RandomAccessFile(f.file, "r").use { file ->
                val start = run.bytes(file, 0, 64)
                if (start.at(0, "XP3\r\n") && xp3(run, file, f, out)) return
                if (start.at(0, "RPA-3.") && rpa(run, file, f, start, out)) return
                val names = LinkedHashSet<String>()
                val formats = LinkedHashSet<String>()
                val head = run.bytes(file, 0, HEAD)
                names(head, names)
                signatures(head, formats)
                if (f.length > HEAD) {
                    val tail = run.bytes(file, maxOf(HEAD.toLong(), f.length - TAIL), TAIL)
                    names(tail, names)
                    signatures(tail, formats)
                }
                // Stored MPEG program streams have a pack header every few KB: a sample inside one finds it.
                var i = 1
                while (i <= WINDOWS && names.isEmpty() && formats.isEmpty() && f.length > (HEAD + TAIL).toLong()) {
                    val window = run.bytes(file, HEAD + (f.length - HEAD - TAIL) * i / (WINDOWS + 1), WINDOW)
                    if (packs(window)) formats.add("MPEG")
                    i++
                }
                for (name in names) add(out, MovieFile(name, name.substringAfterLast('.').uppercase(Locale.ROOT), 0, archive = f.rel))
                if (names.isEmpty()) for (format in formats) add(out, MovieFile("", format, f.length, archive = f.rel))
            }
        } catch (e: IOException) {
            // Unreadable: nothing is known about it.
        }
    }

    private fun add(out: MutableList<MovieFile>, movie: MovieFile) {
        if (out.size < MAX_MOVIES) out.add(movie)
    }

    private fun packs(b: ByteArray): Boolean {
        var at = b.indexOf(MPEG_PACK)
        var count = 0
        while (at >= 0 && count < 2) {
            if (kind(b, at) == "MPEG") count++
            at = b.indexOf(MPEG_PACK, at + 4)
        }
        return count >= 2
    }

    /** Movie signatures anywhere in a block; only ones long enough not to turn up by chance. */
    private fun signatures(b: ByteArray, out: MutableSet<String>) {
        if (b.indexOf(ASF) >= 0) {
            val at = b.indexOf(ASF)
            if (asf(b.copyOfRange(at, minOf(b.size, at + 65536))) != null) out.add("WMV/ASF")
        }
        if (packs(b)) out.add("MPEG")
        var at = b.indexOf("ftyp".toByteArray())
        while (at >= 4) {
            val brand = if (at + 8 <= b.size) String(b, at + 4, 4, Charsets.ISO_8859_1) else ""
            if (brand in MP4_BRANDS) { out.add("MP4"); break }
            at = b.indexOf("ftyp".toByteArray(), at + 4)
        }
        val riff = b.indexOf("RIFF".toByteArray())
        if (riff >= 0 && kind(b, riff) == "AVI" && b.at(riff + 12, "LIST")) out.add("AVI")
        if (b.indexOf("\u0080theora".toByteArray(Charsets.ISO_8859_1)) >= 0) out.add("Ogg Theora")
    }

    /** File names ending in a movie extension, as ASCII/Shift-JIS/UTF-8 or UTF-16LE. */
    private fun names(b: ByteArray, out: MutableSet<String>) {
        var i = 1
        while (i < b.size - 3 && out.size < MAX_MOVIES) {
            if (b[i] != '.'.code.toByte()) { i++; continue }
            if (b[i + 1] == 0.toByte()) wide(b, i, out) else narrow(b, i, out)
            i++
        }
    }

    private fun extAt(b: ByteArray, o: Int, step: Int): String? = NAME_EXT.firstOrNull { ext ->
        ext.indices.all { k ->
            val p = o + k * step
            p < b.size && (b[p].toInt() or 0x20) == ext[k].code && (step == 1 || (p + 1 < b.size && b[p + 1] == 0.toByte()))
        } && (o + ext.length * step).let { end ->
            // The extension ends here: no letter or digit follows (in UTF-16 the high byte must be zero for one).
            end >= b.size || (step == 2 && (end + 1 >= b.size || b[end + 1] != 0.toByte())) ||
                !((b[end].toInt() and 255).toChar().let { it.code < 128 && it.isLetterOrDigit() })
        }
    }

    private fun narrow(b: ByteArray, dot: Int, out: MutableSet<String>) {
        val ext = extAt(b, dot + 1, 1) ?: return
        var from = dot
        while (from > 0 && dot - from < 120) {
            val c = b[from - 1].toInt() and 255
            // Control bytes and characters no Windows name has end the name.
            if (c < 32 || c == 127 || c.toChar() in "\"*:<>?|=,;") break
            from--
        }
        if (from == dot) return
        val raw = b.copyOfRange(from, dot)
        val charset = if (raw.all { it >= 0 }) Charsets.US_ASCII
        else java.nio.charset.Charset.forName(if (utf8(raw)) "UTF-8" else "windows-31j")
        val name = String(raw, charset).trim()
        add(out, name, ext)
    }

    private fun utf8(raw: ByteArray) = !String(raw, Charsets.UTF_8).contains('\uFFFD')

    private fun wide(b: ByteArray, dot: Int, out: MutableSet<String>) {
        val ext = extAt(b, dot + 2, 2) ?: return
        val name = StringBuilder()
        var from = dot - 2
        while (from >= 0 && name.length < 120) {
            val c = le16(b, from).toChar()
            val ok = (c.code in 32..126 && c !in "\"*:<>?|=,;") || c in '\u3000'..'\u30FF' || c in '\u4E00'..'\u9FFF' || c in '\uFF00'..'\uFF9F'
            if (!ok) break
            name.append(c)
            from -= 2
        }
        add(out, name.reverse().toString(), ext)
    }

    /** Keeps what looks like a file name, not a piece of a script or an address. */
    private fun add(out: MutableSet<String>, raw: String, ext: String) {
        val name = raw.trim().replace('\\', '/')
        if (name.startsWith('/') || "//" in name || ".." in name || name.any { it in "$'+%{}\uFFFD" } || !name.any { it.isLetterOrDigit() }) return
        out.add("$name.$ext")
    }

    private fun inflate(run: Run, data: ByteArray, limit: Int = 32 shl 20): ByteArray? {
        val inflater = Inflater()
        return try {
            inflater.setInput(data)
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (!inflater.finished() && out.size() < limit && !run.exhausted()) {
                val n = inflater.inflate(buffer)
                if (n == 0) break
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        } catch (e: java.util.zip.DataFormatException) {
            null
        } finally {
            inflater.end()
        }
    }

    /** The file list of a KiriKiri XP3 archive (plain or zlib). False when there is none to read here. */
    private fun xp3(run: Run, file: RandomAccessFile, f: Found, out: MutableList<MovieFile>): Boolean {
        fun int64(at: Long): Long = run.bytes(file, at, 8).let { if (it.size == 8) le64(it, 0) else -1L }
        var at = int64(11)
        // Version 2 archives point to a small block that holds the real offset.
        var flag = run.bytes(file, at, 1).firstOrNull()?.let { it.toInt() and 255 } ?: return false
        if (flag == 0x80) {
            at = int64(at + 9)
            flag = run.bytes(file, at, 1).firstOrNull()?.let { it.toInt() and 255 } ?: return false
        }
        val index = when (flag and 7) {
            0 -> int64(at + 1).let { size -> if (size in 1..(32L shl 20)) run.bytes(file, at + 9, size.toInt()) else null }
            1 -> int64(at + 1).let { size -> if (size in 1..(32L shl 20)) inflate(run, run.bytes(file, at + 17, size.toInt())) else null }
            else -> null
        } ?: return false
        val names = LinkedHashSet<String>()
        // Entries "File" hold chunks; "info" is flags, two sizes, the name's length and the name in UTF-16.
        var o = index.indexOf("info".toByteArray())
        while (o >= 0 && o + 34 <= index.size && names.size < MAX_MOVIES) {
            val length = le16(index, o + 32)
            if (o + 34 + length * 2 <= index.size) {
                val name = String(index, o + 34, length * 2, Charsets.UTF_16LE)
                if (name.substringAfterLast('.', "").lowercase(Locale.ROOT) in MOVIE_EXT) names.add(name)
            }
            o = index.indexOf("info".toByteArray(), o + 4)
        }
        for (name in names) add(out, MovieFile(name, name.substringAfterLast('.').uppercase(Locale.ROOT), 0, archive = f.rel))
        return index.isNotEmpty()
    }

    /** The file list of a Ren'Py RPA-3 archive: a zlib packed Python pickle at the offset in the first line. */
    private fun rpa(run: Run, file: RandomAccessFile, f: Found, start: ByteArray, out: MutableList<MovieFile>): Boolean {
        val offset = String(start, Charsets.ISO_8859_1).split(' ').getOrNull(1)?.trim()?.toLongOrNull(16) ?: return false
        if (offset <= 0 || offset >= f.length || f.length - offset > (16 shl 20)) return false
        val index = inflate(run, run.bytes(file, offset, (f.length - offset).toInt())) ?: return false
        val names = LinkedHashSet<String>()
        names(index, names)
        for (name in names) add(out, MovieFile(name, name.substringAfterLast('.').uppercase(Locale.ROOT), 0, archive = f.rel))
        return index.isNotEmpty()
    }

    // ---- cache ----

    private const val CACHE = "moviescan.json"

    /** Counts up when the scan can find more: stored results of the scan before are then made again. */
    private const val VERSION = 2

    private fun stamp(files: List<Found>) = "$VERSION:${files.size}:${files.sumOf { it.length }}:${files.maxOfOrNull { it.modified } ?: 0}"

    private fun cacheMap(cacheDir: File): Map<*, *> = try {
        File(cacheDir, CACHE).takeIf { it.isFile && it.length() < (4 shl 20) }?.let { Json.parse(it.readText()) as? Map<*, *> }
    } catch (e: Exception) {
        null
    } ?: emptyMap<String, Any?>()

    private fun decode(entry: Map<*, *>) = MovieScanResult(
        enumOr(entry["state"], MoviesInFiles.UNKNOWN),
        entry.maps("movies", MAX_MOVIES).map {
            MovieFile(it.str("path", 500), it.str("format"), it.long("bytes"), it.int("width"), it.int("height"),
                it.num("seconds"), (it["archive"] as? String))
        },
        entry["gaveUp"] == true)

    /** The last stored result for [gameDir], without looking whether the folder changed (cheap). */
    fun cached(gameDir: File, cacheDir: File): MovieScanResult? =
        synchronized(this) { (cacheMap(cacheDir)[gameDir.absolutePath] as? Map<*, *>)?.let(::decode) }

    /** The stored result while the folder's files are unchanged (count, size, newest time), else a new scan. */
    fun forGame(gameDir: File, cacheDir: File, budget: Budget = Budget()): MovieScanResult {
        val files = walk(gameDir) ?: return MovieScanResult(MoviesInFiles.UNKNOWN, emptyList())
        val stamp = stamp(files)
        synchronized(this) {
            val entry = cacheMap(cacheDir)[gameDir.absolutePath] as? Map<*, *>
            if (entry != null && entry["stamp"] == stamp) return decode(entry)
        }
        val result = scan(files, budget)
        synchronized(this) {
            val map = LinkedHashMap<Any?, Any?>(cacheMap(cacheDir))
            map[gameDir.absolutePath] = mapOf("stamp" to stamp, "state" to result.state.name, "gaveUp" to result.gaveUp,
                "movies" to result.movies.map {
                    mapOf("path" to it.path, "format" to it.format, "bytes" to it.bytes, "width" to it.width,
                        "height" to it.height, "seconds" to it.seconds, "archive" to it.archive)
                })
            cacheDir.mkdirs()
            val temp = File(cacheDir, "$CACHE.tmp")
            temp.writeText(Json.write(map))
            temp.renameTo(File(cacheDir, CACHE))
        }
        return result
    }
}
