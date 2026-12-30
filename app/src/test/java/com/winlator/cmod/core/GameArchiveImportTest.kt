package com.winlator.cmod.core

import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.zip.ZipArchiveEntry
import org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class GameArchiveImportTest {
    @get:Rule val temporary = TemporaryFolder()
    private val japanese = GameArchiveImport.NameCharset.JAPANESE

    /** A zip the way Japanese Windows writes it: cp932 names without the UTF-8 flag. */
    private fun cp932Zip(name: String, vararg entries: Pair<String, String>): File {
        val file = temporary.newFile(name)
        ZipArchiveOutputStream(file).use { zip ->
            zip.setEncoding("windows-31j")
            zip.setUseLanguageEncodingFlag(false)
            for ((path, text) in entries) {
                zip.putArchiveEntry(ZipArchiveEntry(path))
                zip.write(text.toByteArray())
                zip.closeArchiveEntry()
            }
        }
        return file
    }

    private fun problemOf(block: () -> Unit): GameArchiveImport.Problem {
        try {
            block()
        } catch (e: GameArchiveImport.ArchiveProblem) {
            return e.problem
        }
        fail("expected a problem")
        throw AssertionError()
    }

    @Test fun decodesCp932NamesAndDoesNotNestTheTopFolder() {
        // 表 ends in the byte 0x5C, a backslash to anything that reads the raw name.
        val zip = cp932Zip("game.zip", "表ゲーム/起動.exe" to "MZ", "表ゲーム/データ/a.txt" to "a", "__MACOSX/x" to "junk")
        assertEquals("表ゲーム/起動.exe", GameArchiveImport.preview(zip, japanese).names.first())
        val parent = temporary.newFolder()
        val result = GameArchiveImport.extract(zip, japanese, parent)
        assertEquals(File(parent, "表ゲーム"), result)
        assertEquals("MZ", File(result, "起動.exe").readText())
        assertEquals("a", File(result, "データ/a.txt").readText())
        assertEquals(listOf("表ゲーム"), parent.list()!!.toList())
        assertEquals("表ゲーム (2)", GameArchiveImport.extract(zip, japanese, parent).name)
    }

    @Test fun looseFilesGoIntoAFolderNamedAfterTheArchive() {
        val zip = cp932Zip("Loose.zip", "a.exe" to "a", "data/b" to "b")
        val result = GameArchiveImport.extract(zip, japanese, temporary.newFolder())
        assertEquals("Loose", result.name)
        assertTrue(File(result, "data/b").isFile)
    }

    @Test fun utf8FlaggedNamesStayUtf8() {
        val file = temporary.newFile("utf.zip")
        ZipOutputStream(file.outputStream()).use {
            it.putNextEntry(ZipEntry("ゲーム.txt"))
            it.write(1)
        }
        assertEquals(listOf("ゲーム.txt"), GameArchiveImport.preview(file, japanese).names)
    }

    @Test fun refusesPathsLeavingTheFolder() {
        for ((index, path) in listOf("../evil", "a/../../evil", "/evil", "..\\evil", "C:/evil").withIndex()) {
            val zip = cp932Zip("slip$index.zip", "ok" to "1", path to "2")
            val parent = temporary.newFolder()
            assertEquals(path, GameArchiveImport.Problem.UNSAFE_PATH, problemOf { GameArchiveImport.extract(zip, japanese, parent) })
            assertTrue(parent.list()!!.isEmpty())
        }
        assertFalse(File(temporary.root, "evil").exists())
    }

    @Test fun cancelAndFullDiskLeaveNothingBehind() {
        val zip = cp932Zip("big.zip", "g/a" to "a".repeat(600_000), "g/b" to "b")
        val parent = temporary.newFolder()
        var written = false
        assertEquals(GameArchiveImport.Problem.CANCELLED, problemOf {
            GameArchiveImport.extract(zip, japanese, parent, cancelled = { written }, progress = { _, _ -> written = true })
        })
        assertTrue(parent.list()!!.isEmpty())
        assertEquals(GameArchiveImport.Problem.NO_SPACE, problemOf {
            GameArchiveImport.extract(zip, japanese, parent, freeSpace = { 1000L })
        })
        assertTrue(parent.list()!!.isEmpty())
    }

    @Test fun extractsSevenZip() {
        val file = temporary.newFile("g.7z")
        SevenZOutputFile(file).use { out ->
            for ((name, text) in listOf("ゲーム/empty" to "", "ゲーム/a.txt" to "hello")) {
                val source = temporary.newFile().apply { writeText(text) }
                out.putArchiveEntry(out.createArchiveEntry(source, name))
                out.write(text.toByteArray())
                out.closeArchiveEntry()
            }
        }
        val result = GameArchiveImport.extract(file, japanese, temporary.newFolder())
        assertEquals("ゲーム", result.name)
        assertEquals("hello", File(result, "a.txt").readText())
        assertEquals("", File(result, "empty").readText())
    }

    @Test fun splitArchivesAreReadFromTheirFirstPart() {
        val whole = cp932Zip("Split.zip", "a.exe" to "MZ".repeat(400), "data/b" to "b".repeat(400)).readBytes()
        val folder = temporary.newFolder()
        whole.toList().chunked(300).forEachIndexed { i, part ->
            File(folder, "Split.zip.%03d".format(i + 1)).writeBytes(part.toByteArray())
        }
        val first = File(folder, "Split.zip.001")
        assertTrue(GameArchiveImport.isSupported(first))
        assertFalse(GameArchiveImport.isSupported(File(folder, "Split.zip.002")))
        val result = GameArchiveImport.extract(first, japanese, temporary.newFolder())
        assertEquals("Split", result.name)
        assertEquals("b".repeat(400), File(result, "data/b").readText())

        val seven = File(folder, "s.7z")
        SevenZOutputFile(seven).use { out ->
            val source = temporary.newFile("game.exe").apply { writeText("MZ".repeat(500)) }
            out.putArchiveEntry(out.createArchiveEntry(source, "game.exe"))
            out.write(source.readBytes())
            out.closeArchiveEntry()
        }
        seven.readBytes().toList().chunked(64).forEachIndexed { i, part ->
            File(folder, "Big.7z.%03d".format(i + 1)).writeBytes(part.toByteArray())
        }
        val unpacked = GameArchiveImport.extract(File(folder, "Big.7z.001"), japanese, temporary.newFolder())
        assertEquals("Big", unpacked.name)
        assertEquals("MZ".repeat(500), File(unpacked, "game.exe").readText())
    }

    @Test fun offersUtf8ForUnmarkedUtf8Names() {
        fun zip(name: String, encoding: String) = temporary.newFile(name).also { file ->
            ZipArchiveOutputStream(file).use { out ->
                out.setEncoding(encoding)
                out.setUseLanguageEncodingFlag(false)
                out.putArchiveEntry(ZipArchiveEntry("ゲーム/表示.exe"))
                out.closeArchiveEntry()
            }
        }
        assertEquals(GameArchiveImport.NameCharset.UTF8, GameArchiveImport.likelyCharset(zip("u.zip", "UTF-8")))
        assertEquals(japanese, GameArchiveImport.likelyCharset(zip("j.zip", "windows-31j")))
        assertEquals(japanese, GameArchiveImport.likelyCharset(cp932Zip("a.zip", "a" to "a")))
    }

    /** Stands in for 7-Zip: prints [listing] for `l`, [data] for `x`. The real program is not in the unit test job. */
    private fun sevenZip(listing: String, data: String = "", exit: Int = 0, messages: String = ""): (Array<String>) -> ProcessBuilder {
        val dir = temporary.newFolder()
        File(dir, "list").writeText("Path = a.rar\nType = Rar\n$messages\n----------\n$listing")
        File(dir, "data").writeText(data)
        return { arguments ->
            ProcessBuilder("sh", "-c", "[ $1 = l ] && cat list || cat data; exit $exit", "7zz", arguments[0]).directory(dir)
        }
    }

    private fun item(path: String, size: Int, vararg more: String) =
        "Path = $path\nFolder = -\nSize = $size\nEncrypted = -\n" + more.joinToString("") { "$it\n" } + "\n"

    @Test fun rarIsUnpackedThroughSevenZip() {
        val rar = temporary.newFile("game.part1.rar")
        // A 7z has no "Folder" line, only attributes: a read-only or hidden folder is "RD" or "HD".
        val listing = item("起動.exe", 2) + "Path = data\nFolder = +\nSize = 0\n\n" + item("data/a.txt", 3) + item("__MACOSX/x", 4) +
            "Path = save\nSize = 0\nAttributes = HD\n\n"
        val parent = temporary.newFolder()
        val result = GameArchiveImport.extract(rar, japanese, parent, sevenZip = sevenZip(listing, "MZabcjunk"))
        assertEquals("game", result.name)
        assertEquals("MZ", File(result, "起動.exe").readText())
        assertEquals("abc", File(result, "data/a.txt").readText())
        assertFalse(File(result, "__MACOSX").exists())
        assertTrue(File(result, "save").isDirectory)
    }

    @Test fun rarProblemsLeaveNothingBehind() {
        val rar = temporary.newFile("bad.rar")
        val parent = temporary.newFolder()
        fun problem(tool: (Array<String>) -> ProcessBuilder) =
            problemOf { GameArchiveImport.extract(rar, japanese, parent, sevenZip = tool) }
        assertEquals(GameArchiveImport.Problem.UNSAFE_PATH, problem(sevenZip(item("..\\out.exe", 1), "x")))
        assertEquals(GameArchiveImport.Problem.UNSAFE_PATH, problem(sevenZip(item("link", 1, "Symbolic Link = /sdcard"), "x")))
        assertEquals(GameArchiveImport.Problem.UNSAFE_PATH, problem(sevenZip(item("link", 1, "Attributes = A lrwxrwxrwx"), "x")))
        assertEquals(GameArchiveImport.Problem.ENCRYPTED, problem(sevenZip("Path = a\nSize = 1\nEncrypted = +\n")))
        assertEquals(GameArchiveImport.Problem.MISSING_PART,
            problem(sevenZip(item("a", 1), "x", 2, "ERROR = Missing volume : bad.part2.rar")))
        // Too little data, too much data, and a checksum error that 7-Zip reports with its exit code.
        assertEquals(GameArchiveImport.Problem.DAMAGED, problem(sevenZip(item("a", 5), "xy")))
        assertEquals(GameArchiveImport.Problem.DAMAGED, problem(sevenZip(item("a", 1), "xy")))
        val crcError = sevenZip(item("a", 1), "x", 2)
        val listed = sevenZip(item("a", 1), "x")
        assertEquals(GameArchiveImport.Problem.DAMAGED, problem { if (it[0] == "l") listed(it) else crcError(it) })
        assertEquals(emptyList<String>(), parent.list()!!.toList())
    }

    @Test fun onlyTheFirstVolumeOfARarIsOffered() {
        for (name in listOf("a.rar", "a.part1.rar", "a.part01.RAR", "a.7z", "a.7z.001"))
            assertTrue(name, GameArchiveImport.isSupported(File(name)))
        for (name in listOf("a.part2.rar", "a.part11.rar", "a.r00", "a.7z.002"))
            assertFalse(name, GameArchiveImport.isSupported(File(name)))
    }
}
