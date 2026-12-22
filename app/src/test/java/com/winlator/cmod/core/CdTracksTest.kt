package com.winlator.cmod.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.charset.Charset

class CdTracksTest {
    @get:Rule val tmp = TemporaryFolder()

    /** [size]-byte sectors; every byte of sector n is n. */
    private fun sectors(name: String, range: IntRange, size: Int = 2352, head: ByteArray = ByteArray(0)): File =
        tmp.newFile(name).apply { writeBytes(head + range.map { n -> ByteArray(size) { n.toByte() } }.reduce { a, b -> a + b }) }

    private fun toc(tracks: List<CdTracks.Track>): List<String> {
        val disc = tmp.newFolder("disc" + System.nanoTime())
        CdTracks.write(tracks, disc)
        val dir = File(disc, ".vncdda")
        return File(dir, "toc.txt").readLines().map { line ->
            val name = line.split(' ').getOrNull(3)?.takeIf { it != "-" } ?: return@map line
            val data = File(dir, name).readBytes()
            assertEquals(0, data.size % 2352)
            "$line ${data.first()}..${data.last()}"
        }
    }

    @Test fun oneFileWithGaps() {
        val image = sectors("Game.bin", 0..99)
        File(tmp.root, "other.cue").writeText("FILE \"Other.bin\" BINARY\n  TRACK 01 MODE1/2352\n    INDEX 01 00:00:00\n")
        File(tmp.root, "sheet.cue").writeText("FILE \"game.bin\" BINARY\r\n  TRACK 01 MODE1/2352\r\n    INDEX 01 00:00:00\r\n" +
            "  TRACK 02 AUDIO\r\n    PREGAP 00:02:00\r\n    INDEX 01 00:00:40\r\n" +
            "  TRACK 03 AUDIO\r\n    INDEX 00 00:00:70\r\n    INDEX 01 00:01:05\r\n")
        // Track 2 is 150 sectors further on the disc than in the file; track 3 starts at file sector 80.
        assertEquals(listOf("1 data 0 -", "2 audio 190 track02.bin 40..79", "3 audio 230 track03.bin 80..99", "leadout 250"),
            toc(CdTracks.find(image)))
    }

    @Test fun dataTrackWithShortSectors() {
        val data = sectors("a.bin", 0..9, 2048)
        data.appendBytes(ByteArray(2352) { 50 } + ByteArray(2352) { 51 } + ByteArray(2352) { 52 })
        File(tmp.root, "a.cue").writeText("FILE a.bin BINARY\nTRACK 01 MODE1/2048\nINDEX 01 00:00:00\nTRACK 02 AUDIO\nINDEX 00 00:00:10\nINDEX 01 00:00:11\n")
        assertEquals(listOf("1 data 0 -", "2 audio 11 track02.bin 51..52", "leadout 13"), toc(CdTracks.find(data)))
    }

    @Test fun oneFilePerTrackWithWave() {
        sectors("ゲーム 1.bin", 0..9)
        val wave = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).put("RIFF0000WAVEfmt ".toByteArray()).putInt(16).putShort(1).putShort(2)
            .putInt(44100).putInt(176400).putShort(4).putShort(16).put("data".toByteArray()).putInt(2352 * 5).array()
        sectors("2.wav", 20..24, head = wave)
        val cue = File(tmp.root, "x.cue")
        cue.writeBytes(("FILE \"ゲーム 1.bin\" BINARY\nTRACK 01 MODE1/2352\nINDEX 01 00:00:00\n" +
            "FILE \"2.wav\" WAVE\nTRACK 02 AUDIO\nINDEX 00 00:00:00\nINDEX 01 00:00:02\n").toByteArray(Charset.forName("windows-31j")))
        assertEquals(listOf("1 data 0 -", "2 audio 12 track02.bin 22..24", "leadout 15"), toc(CdTracks.find(cue)))
    }

    @Test fun cloneCd() {
        val image = sectors("d.img", 0..29)
        File(tmp.root, "d.ccd").writeText("[CloneCD]\nVersion=3\n[Entry 0]\nSession=1\nPoint=0xa2\nControl=0x00\nPLBA=30\n" +
            "[Entry 1]\nSession=1\nPoint=0x01\nControl=0x04\nPLBA=0\n[Entry 2]\nSession=1\nPoint=0x02\nControl=0x00\nPLBA=20\n")
        assertEquals(listOf("1 data 0 -", "2 audio 20 track02.bin 20..29", "leadout 30"), toc(CdTracks.find(image)))
    }

    @Test fun alcoholWithSubchannel() {
        val image = sectors("m.mdf", 0..9, 2448)
        val b = ByteBuffer.allocate(0x58 + 0x18 + 2 * 0x50).order(ByteOrder.LITTLE_ENDIAN)
        b.put("MEDIA DESCRIPTOR".toByteArray())
        b.putInt(0x50, 0x58).putInt(0x58 + 4, 10).put(0x58 + 0x0a, 2).putInt(0x58 + 0x14, 0x70)
        fun track(at: Int, mode: Int, n: Int, lba: Int) {
            b.put(at, mode.toByte()).put(at + 4, n.toByte()).putShort(at + 0x10, 2448).putInt(at + 0x24, lba).putLong(at + 0x28, lba * 2448L)
        }
        track(0x70, 0xaa, 1, 0)
        track(0xc0, 0xa9, 2, 6)
        File(tmp.root, "m.mds").writeBytes(b.array())
        assertEquals(listOf("1 data 0 -", "2 audio 6 track02.bin 6..9", "leadout 10"), toc(CdTracks.find(image)))
    }

    @Test fun brokenOrMissingSheets() {
        val image = sectors("b.bin", 0..3)
        assertEquals(0, CdTracks.find(image).size)
        for (text in listOf("", "TRACK 01 AUDIO", "FILE \"b.bin\" BINARY\nTRACK xx AUDIO", "FILE \"gone.bin\" BINARY\nTRACK 01 AUDIO\nINDEX 01 00:00:00",
            "FILE \"b.bin\" BINARY\nTRACK 01 MODE1/2352\nINDEX 01 00:00:00\nTRACK 02 AUDIO\nINDEX 01 00:09:00")) {
            File(tmp.root, "b.cue").writeText(text)
            assertEquals(text, 0, CdTracks.find(image).size)
        }
        // A disc without music gets no track folder.
        File(tmp.root, "b.cue").writeText("FILE \"b.bin\" BINARY\nTRACK 01 MODE1/2352\nINDEX 01 00:00:00")
        val disc = tmp.newFolder("plain")
        assertEquals(0, CdTracks.write(CdTracks.find(image), disc))
        assertArrayEquals(arrayOf<String>(), disc.list())
    }
}
