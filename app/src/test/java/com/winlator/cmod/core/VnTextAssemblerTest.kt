package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VnTextAssemblerTest {
    private val lines = ArrayList<VnTextAssembler.Line>()

    private fun run(records: List<String>, japaneseOnly: Boolean = true): VnTextAssembler {
        lines.clear()
        val assembler = VnTextAssembler(japaneseOnly) {
            if (it.replacesPrevious) lines.removeLast()
            lines.add(it)
        }
        records.forEach(assembler::feed)
        assembler.flush()
        return assembler
    }

    /** Excerpts of streams recorded with trial versions in the lab, see research/night/exptext.md. */
    private fun recorded(name: String) =
        javaClass.getResourceAsStream("/vntext/$name.tsv")!!.bufferedReader().readLines()

    private fun dump() = lines.joinToString("\n") { (it.speaker?.let { s -> "[$s] " } ?: "") + it.text }

    /** Records of one glyph-by-glyph or string stream, 50 ms apart. */
    private fun records(kind: Char, texts: List<String>, start: Long = 1000, height: Int = -24, face: String = "MS Gothic",
                        flags: String = if (kind == 'G') "90006" else "80000", pid: Int = 32) =
        texts.mapIndexed { i, t -> "${start + i * 50}\t$pid\t36\t$kind\t1\t$height\t400\t0\t0\t$flags\t$face\t$t" }

    @Test fun recordedKiriKiri() {
        run(recorded("kirikiri"))
        println("kirikiri:\n" + dump())
    }

    @Test fun recordedNScripter() {
        run(recorded("nscripter"))
        println("nscripter:\n" + dump())
    }

    @Test fun recordedMinori() {
        run(recorded("bsf"))
        println("bsf:\n" + dump())
    }

    @Test fun recordedSystem3() {
        run(recorded("system3"))
        println("system3:\n" + dump())
    }

    @Test fun recordedSiglus() {
        val a = run(recorded("siglus"))
        println("siglus: ${a.incomplete}\n" + dump())
    }
}
