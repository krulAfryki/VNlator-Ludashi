package com.winlator.cmod.testlab

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.Deflater

class MovieScanTest {
    @get:Rule val folder = TemporaryFolder()

    private fun le(v: Long, n: Int) = ByteArray(n) { (v shr (8 * it)).toByte() }
    private fun be(v: Long, n: Int) = ByteArray(n) { (v shr (8 * (n - 1 - it))).toByte() }
    private fun join(vararg parts: ByteArray) = ByteArrayOutputStream().also { out -> parts.forEach { out.write(it) } }.toByteArray()
    private fun guid(hex: String) = ByteArray(16) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    private fun file(name: String, content: ByteArray, size: Int = content.size) =
        File(folder.root, name).apply { parentFile!!.mkdirs(); writeBytes(content.copyOf(maxOf(size, content.size))) }

    /** An ASF header with a file properties object and one stream. */
    private fun asf(video: Boolean, width: Int = 800, height: Int = 600): ByteArray {
        val props = join(guid("A1DCAB8C47A9CF118EE400C00C205365"), le(104, 8), ByteArray(16), le(0, 8), le(0, 8), le(0, 8),
            le(900_000_000, 8), le(900_000_000, 8), le(3000, 8), ByteArray(16))
        val type = if (video) "C0EF19BC4D5BCF11A8FD00805F5C442B" else "409E69F84D5BCF11A8FD00805F5C442B"
        val stream = join(guid("9107DCB7B7A9CF118EE600C00C205365"), le(78 + 24, 8), guid(type), ByteArray(16), le(0, 8), le(24, 4),
            le(0, 4), le(1, 2), le(0, 4), le(width.toLong(), 4), le(height.toLong(), 4), ByteArray(16))
        return join(guid("3026B2758E66CF11A6D900AA0062CE6C"), le(500, 8), le(2, 4), byteArrayOf(1, 2), props, stream)
    }

    /** MPEG-1 pack header with the clock at [seconds]. */
    private fun pack(seconds: Int): ByteArray {
        val t = seconds * 90000L
        return byteArrayOf(0, 0, 1, 0xBA.toByte(), (0x21 or ((t shr 29).toInt() and 0x0E)).toByte(), (t shr 22).toByte(),
            (((t shr 14).toInt() and 0xFE) or 1).toByte(), (t shr 7).toByte(), (((t shl 1).toInt() and 0xFE) or 1).toByte(), 0x80.toByte(), 0, 1)
    }

    private fun mpeg(width: Int = 640, height: Int = 480) = join(pack(0), byteArrayOf(0, 0, 1, 0xB3.toByte()),
        be(((width.toLong() shl 20) or (height.toLong() shl 8) or 0x14), 4), ByteArray(3000), pack(1), ByteArray(3000), pack(12), ByteArray(100))

    private fun box(type: String, vararg parts: ByteArray) = join(*parts).let { join(be(it.size + 8L, 4), type.toByteArray(), it) }

    private fun mp4(width: Int, sound: Boolean = false): ByteArray {
        val mvhd = box("mvhd", ByteArray(4), ByteArray(8), be(1000, 4), be(42_000, 4), ByteArray(80))
        val tkhd = box("tkhd", ByteArray(4), ByteArray(72), be(width.toLong() shl 16, 4), be((width * 9L / 16) shl 16, 4))
        val trak = box("trak", tkhd, box("mdia", box("hdlr", ByteArray(8), (if (sound) "soun" else "vide").toByteArray(), ByteArray(13))))
        return join(box("ftyp", "isom".toByteArray(), ByteArray(4)), box("mdat", ByteArray(5000)), box("moov", mvhd, trak))
    }

    private fun xp3(vararg names: String, version2: Boolean = false): ByteArray {
        val index = ByteArrayOutputStream()
        for (n in names) index.write(join("info".toByteArray(), le(n.length * 2L + 22, 8), ByteArray(20), le(n.length.toLong(), 2), n.toByteArray(Charsets.UTF_16LE)))
        val raw = index.toByteArray()
        val deflater = Deflater().apply { setInput(raw); finish() }
        val packed = ByteArray(raw.size + 100)
        val n = deflater.deflate(packed)
        val data = ByteArray(600_000)
        val head = join("XP3\r\n \n".toByteArray(), byteArrayOf(0x1a, 0x8b.toByte(), 0x67, 1))
        val entry = join(byteArrayOf(1), le(n.toLong(), 8), le(raw.size.toLong(), 8), packed.copyOf(n))
        if (!version2) return join(head, le(head.size + 8L + data.size, 8), data, entry)
        // KiriKiri 2.30 and later: a small block (flag 0x80) that holds the real offset.
        val real = head.size + 8L + 17 + data.size
        return join(head, le(head.size + 8L, 8), byteArrayOf(0x80.toByte()), ByteArray(8), le(real, 8), data, entry)
    }

    private fun scan(budget: MovieScan.Budget = MovieScan.Budget()) = MovieScan.scan(folder.root, budget)

    @Test fun looseMoviesByNameWithSizeAndLength() {
        file("mov/op.wmv", asf(true), 4000)
        file("movie/ed.mpg", mpeg())
        file("video/logo.mp4", mp4(1280))
        file("readme.txt", ByteArray(10))
        val result = scan()
        assertEquals(MoviesInFiles.YES, result.state)
        val byPath = result.movies.associateBy { it.path }
        assertEquals(setOf("mov/op.wmv", "movie/ed.mpg", "video/logo.mp4"), byPath.keys)
        assertEquals(800, byPath.getValue("mov/op.wmv").width)
        assertEquals(87.0, byPath.getValue("mov/op.wmv").seconds, .01)
        assertEquals(640, byPath.getValue("movie/ed.mpg").width)
        assertEquals(480, byPath.getValue("movie/ed.mpg").height)
        assertEquals(12.0, byPath.getValue("movie/ed.mpg").seconds, .1)
        assertEquals(1280, byPath.getValue("video/logo.mp4").width)
        assertEquals(720, byPath.getValue("video/logo.mp4").height)
        assertEquals(42.0, byPath.getValue("video/logo.mp4").seconds, .01)
    }

    @Test fun moviesUnderAnotherNameAreFoundByContentAndSoundFilesAreNot() {
        file("OP.dat", mpeg(), 700_000)
        file("data01.bin", asf(true), 700_000)
        file("bgm.dat", asf(false), 700_000)
        file("voice.dat", join("OggS".toByteArray(), ByteArray(30), "\u0001vorbis".toByteArray()), 700_000)
        file("cg.dat", ByteArray(0), 700_000)
        file("title.wmv", asf(false), 4000)
        val result = scan()
        assertEquals(MoviesInFiles.YES, result.state)
        assertEquals(setOf("OP.dat", "data01.bin"), result.movies.map { it.path }.toSet())
    }

    @Test fun soundOnlyContainersAreNotMovies() {
        file("se.m4v", mp4(0, sound = true))
        file("bgm.asf", asf(false), 2000)
        assertEquals(MoviesInFiles.NONE_FOUND, scan().state)
    }

    @Test fun namesInsideArchives() {
        file("data.xp3", xp3("bgimage/a.png", "video/opening.mpg", "OP2.WMV"))
        val result = scan()
        assertEquals(MoviesInFiles.PROBABLY, result.state)
        assertEquals(setOf("video/opening.mpg", "OP2.WMV"), result.movies.map { it.path }.toSet())
        assertEquals("data.xp3", result.movies.first().archive)
        file("data.xp3", xp3("mv_op.mpg", version2 = true))
        assertEquals("mv_op.mpg", scan().movies.single().path)
    }

    @Test fun piecesOfScriptsInsideArchivesAreNotNames() {
        file("data.pfs", join("a = dir + '.mp4' http://host/x/op.mp4 \$file + '.wmv' ".toByteArray(), ByteArray(8)), 600_000)
        assertEquals(MoviesInFiles.NONE_FOUND, scan().state)
        file("data.pfs", join(ByteArray(8), "op.mpg".toByteArray(Charsets.UTF_16LE), "segm".toByteArray()), 600_000)
        assertEquals("op.mpg", scan().movies.single().path)
    }

    @Test fun shiftJisAndUtf16NamesInAHead() {
        file("a.arc", join(ByteArray(32), "movie\\オープニング.mpg".toByteArray(charset("windows-31j")), ByteArray(8)), 700_000)
        file("b.arc", join(ByteArray(32), "ed.mp4".toByteArray(Charsets.UTF_16LE), ByteArray(8)), 600_000)
        val names = scan().movies.map { it.path }.toSet()
        assertEquals(setOf("movie/オープニング.mpg", "ed.mp4"), names)
    }

    @Test fun signaturesAtTheStartAndInSampledPlaces() {
        file("res.arc", join(ByteArray(2048), asf(true)), 900_000)
        assertEquals("WMV/ASF", scan().movies.single().format)
        File(folder.root, "res.arc").delete()
        // An MPEG stream in the middle of a big file: a pack header every 2 KB.
        val big = ByteArray(20 shl 20)
        var at = 7 shl 20
        while (at < 14 shl 20) { pack(1).copyInto(big, at); at += 2048 }
        file("pack.bin", big)
        val result = scan()
        assertEquals(MoviesInFiles.PROBABLY, result.state)
        assertEquals("MPEG", result.movies.single().format)
    }

    @Test fun archiveNamedMovieOnlyHints() {
        file("movie.int", ByteArray(100), 700_000)
        assertEquals(MoviesInFiles.PROBABLY, scan().state)
        assertEquals("movie.int", scan().movies.single().archive)
        File(folder.root, "movie.int").delete()
        file("image.int", ByteArray(100), 700_000)
        file("movement.arc", ByteArray(100), 700_000)
        assertEquals(MoviesInFiles.NONE_FOUND, scan().state)
    }

    @Test fun givesUpWithinTheBudget() {
        repeat(5) { file("data$it.arc", ByteArray(10), 3 shl 20) }
        val small = scan(MovieScan.Budget(maxBytes = 1 shl 20))
        assertEquals(MoviesInFiles.UNKNOWN, small.state)
        assertTrue(small.gaveUp)
        var time = 0L
        val slow = scan(MovieScan.Budget(maxMillis = 100, clock = { time += 60; time }))
        assertTrue(slow.gaveUp)
        // Files named like movies are reported even then.
        file("op.wmv", asf(true), 4000)
        assertEquals(MoviesInFiles.YES, scan(MovieScan.Budget(maxBytes = 0)).state)
    }

    /** A data file with [signature] far from both ends, where only reading it through finds it. */
    private fun asset(name: String, signature: ByteArray, at: Int = 6 shl 20, size: Int = 10 shl 20) =
        ByteArray(size).also { signature.copyInto(it, at) }.let { file(name, it) }

    private val theora = join("OggS".toByteArray(), ByteArray(24), byteArrayOf(0x80.toByte()), "theora".toByteArray())

    @Test fun moviesInsideUnityDataFiles() {
        file("Game_Data/mainData", ByteArray(100))
        asset("Game_Data/sharedassets0.assets", theora)
        // A game's own archives without names besides Unity's files.
        file("GameData/data.pac", ByteArray(100), 700_000)
        var result = scan()
        assertEquals(MoviesInFiles.PROBABLY, result.state)
        assertEquals("Ogg Theora", result.movies.single().format)
        assertEquals("Game_Data/sharedassets0.assets", result.movies.single().archive)

        File(folder.root, "Game_Data/sharedassets0.assets").delete()
        // A signature cut by the end of a piece that is read; a small file; later Unity's clips.
        for ((name, signature, format) in listOf(
            Triple("Game_Data/resources.assets", theora, "Ogg Theora"),
            Triple("Game_Data/level3", theora, "Ogg Theora"),
            Triple("Game_Data/sharedassets1.resource", join(be(32, 4), "ftypmp42".toByteArray()), "MP4"),
            Triple("Game_Data/sharedassets1.assets.resS", join(be(0x1A45DFA3, 4), ByteArray(20), "webm".toByteArray()), "WebM/MKV"))) {
            asset(name, signature, at = (1 shl 20) - 30, size = 2 shl 20)
            result = scan()
            assertEquals(name, MoviesInFiles.PROBABLY, result.state)
            assertEquals(format, result.movies.single().format)
            assertEquals(name, result.movies.single().archive)
            File(folder.root, name).delete()
        }
        asset("Game_Data/sharedassets0.assets", ByteArray(0))
        assertEquals(MoviesInFiles.NONE_FOUND, scan().state)
    }

    @Test fun unityFilesHaveTheirOwnBudget() {
        file("Game_Data/globalgamemanagers", ByteArray(100))
        asset("Game_Data/sharedassets0.assets", theora)
        val none = MovieScan.Budget(unityBytes = 1 shl 20)
        assertEquals(MoviesInFiles.UNKNOWN, scan(none).state)
        assertTrue(scan(none).gaveUp)
        // Reading them takes nothing from the budget of the other files.
        assertEquals(MoviesInFiles.PROBABLY, scan(MovieScan.Budget(maxBytes = 1 shl 20)).state)
    }

    @Test fun onlyUnityFoldersAreReadThrough() {
        asset("Some_Data/big.assets", theora)
        asset("data/sharedassets0.assets", theora)
        assertEquals(MoviesInFiles.NONE_FOUND, scan().state)
    }

    @Test fun cachedUntilTheFolderChanges() {
        val cache = folder.newFolder("cache")
        val game = folder.newFolder("game")
        File(game, "a.wmv").writeBytes(asf(true).copyOf(4000))
        assertNull(MovieScan.cached(game, cache))
        val first = MovieScan.forGame(game, cache)
        assertEquals(first, MovieScan.cached(game, cache))
        assertEquals(first, MovieScan.forGame(game, cache, MovieScan.Budget(maxBytes = 0)))
        File(game, "a.wmv").delete()
        assertEquals(MoviesInFiles.NONE_FOUND, MovieScan.forGame(game, cache).state)
        assertEquals(MoviesInFiles.UNKNOWN, MovieScan.forGame(File(game, "gone"), cache).state)
    }
}
