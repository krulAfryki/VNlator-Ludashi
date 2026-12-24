package com.winlator.cmod.core

import android.content.Context
import android.content.Intent
import android.os.Environment
import java.io.File
import java.io.RandomAccessFile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/** Reads complete lines appended to a file since the last call. */
class LogTail(private val file: File) {
    private var position = 0L
    private var rest = ByteArray(0)

    fun read(): List<String> {
        val length = file.length()
        if (length < position) {
            position = 0
            rest = ByteArray(0)
        }
        if (length == position) return emptyList()
        val chunk = ByteArray(minOf(length - position, 1L shl 20).toInt())
        RandomAccessFile(file, "r").use {
            it.seek(position)
            it.readFully(chunk)
        }
        position += chunk.size
        val data = rest + chunk
        val end = data.lastIndexOf('\n'.code.toByte())
        rest = data.copyOfRange(end + 1, data.size)
        return if (end < 0) emptyList() else String(data, 0, end, Charsets.UTF_8).split('\n')
    }
}

/**
 * The text of the running game, for the sidebar's "Game text" panel. Off unless the shortcut has [EXTRA] = 1: then the
 * game starts with `WINE_VN_TEXT`, our gdi32 writes what it draws to that file, and a thread here turns it into lines.
 * Nothing leaves the app unless the reader shares or copies a line.
 */
object VnTextCapture {
    const val EXTRA = "captureText"
    const val GUEST_PATH = "C:\\vntext.log"
    private const val HOST_PATH = ".wine/drive_c/vntext.log"
    private const val BACKLOG = 500
    private const val POLL_MS = 300L
    private const val IDLE_MS = 1500L

    /** Oldest first. */
    val lines = CopyOnWriteArrayList<VnTextAssembler.Line>()

    @Volatile var running = false
        private set
    @Volatile var incomplete = false
        private set
    @Volatile var japaneseOnly = true

    /** Called on the reader thread after [lines] changed. */
    @Volatile var onChange: Runnable? = null

    private var thread: Thread? = null

    /** Call before the game starts: drops the previous run's file and follows the new one. */
    @JvmStatic
    fun start(containerDir: File) {
        stop()
        val file = File(containerDir, HOST_PATH)
        file.delete()
        lines.clear()
        incomplete = false
        running = true
        thread = Thread({ follow(file) }, "vn-text").apply {
            isDaemon = true
            start()
        }
    }

    @JvmStatic
    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
        onChange = null
    }

    fun add(line: VnTextAssembler.Line) {
        if (line.replacesPrevious && lines.isNotEmpty()) lines[lines.size - 1] = line else lines.add(line)
        while (lines.size > BACKLOG) lines.removeAt(0)
        onChange?.run()
    }

    private fun follow(file: File) {
        val me = Thread.currentThread()
        var japanese = japaneseOnly
        var assembler = VnTextAssembler(japanese, ::add)
        val tail = LogTail(file)
        var quiet = 0L
        while (running && thread === me) {
            try {
                if (japanese != japaneseOnly) {
                    japanese = japaneseOnly
                    assembler = VnTextAssembler(japanese, ::add)
                }
                val records = tail.read()
                if (records.isNotEmpty()) {
                    records.forEach(assembler::feed)
                    quiet = 0
                } else {
                    quiet += POLL_MS
                    if (quiet in IDLE_MS until IDLE_MS + POLL_MS) assembler.flush()
                }
                if (assembler.incomplete && !incomplete) {
                    incomplete = true
                    onChange?.run()
                }
                Thread.sleep(POLL_MS)
            } catch (e: InterruptedException) {
                return
            } catch (e: java.io.IOException) {
                ProcessHelper.emitDebugLine("[text] cannot read the captured text: ${e.message}")
                return
            }
        }
    }

    fun format(line: VnTextAssembler.Line): String = line.speaker?.let { "$it: ${line.text}" } ?: line.text

    fun shareIntent(text: String): Intent =
        Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)

    /** Dictionaries and translators that register for selected text. */
    fun lookUpIntent(text: String): Intent = Intent.createChooser(
        Intent(Intent.ACTION_PROCESS_TEXT).setType("text/plain")
            .putExtra(Intent.EXTRA_PROCESS_TEXT, text)
            .putExtra(Intent.EXTRA_PROCESS_TEXT_READONLY, true), null)

    /** Appends this session's lines to Documents/VNlator/<game>.txt and returns that path for a message. */
    @Throws(java.io.IOException::class)
    fun save(context: Context, game: String?): String {
        val name = ShortcutCreator.sanitizeName(game?.takeIf { it.isNotBlank() } ?: "Game")
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), "VNlator")
        if (!dir.isDirectory && !dir.mkdirs()) throw java.io.IOException(dir.path)
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date())
        File(dir, "$name.txt").appendText("== $date ==\n" + lines.joinToString("") { format(it) + "\n" })
        return "Documents/VNlator/$name.txt"
    }
}
