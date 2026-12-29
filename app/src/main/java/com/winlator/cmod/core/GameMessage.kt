package com.winlator.cmod.core

import com.winlator.cmod.R
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset

/**
 * Remembers the last message box of a program: a game that says itself why it closes needs no other emulator setting.
 * Wine reports message boxes with every log switched off. No Android code besides the texts. [clock] in milliseconds.
 */
class GameMessage(private val clock: () -> Long) : Callback<String> {
    enum class Kind(val advice: Int) {
        /** A file of the game is not there, e.g. the exe in a patch folder was started. */
        FILE(R.string.vn_message_file),
        /** The game looks for what its installer writes. */
        INSTALL(R.string.vn_message_install),
        DISC(R.string.vn_message_disc),
        /** An RPG Maker XP, VX or VX Ace game without the maker's run time package. */
        RTP(R.string.vn_message_rtp)
    }

    private var text: String? = null
    private var at = 0L
    private var garbled: String? = null

    override fun call(line: String) {
        if (!line.contains(":msgbox:")) return
        val said = VnLogText.wideString(line)?.trim()?.take(MAX_LENGTH)?.ifEmpty { null } ?: return
        synchronized(this) {
            text = said
            at = clock()
            if (garbled == null) garbled = said.takeIf { readable(it) != null }
        }
    }

    /** The first Japanese message that was shown as Western characters, at any time of the session. */
    @Synchronized
    fun garbled(): String? = garbled

    /** What the game said shortly before it ended after [durationMs]; later messages are about saving, quitting and the like. */
    @Synchronized
    fun atEnd(durationMs: Long): String? = text.takeIf { durationMs <= START_MS && clock() - at <= START_MS }

    companion object {
        const val START_MS = 180_000L
        private const val MAX_LENGTH = 300

        private fun regex(pattern: String) = Regex(pattern, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

        private val RTP = regex("""\bRTP\b.{0,60}(\bnot\b.{0,12}\b(found|installed)\b|\brequired\b|見つかりません|ありません|インストール)""")
        private val DISC = regex("""\b(insert|put|need|requires?)\b.{0,40}\b(cd|dvd|disc|disk)\b|(ディスク|CD|DVD)(-?ROM)?.{0,12}(挿入|入れて|セット)""")
        private val INSTALL = regex("""\bregistry\b|\bnot\b.{0,12}\binstalled\b|\breinstall\b|レジストリ|インストールされていません|再インストール|インストールして""")
        private val FILE = regex("""\b(cannot|can't|can not|could not|couldn't|unable to|failed to)\b.{0,20}\b(open|find|load|read)\b""" +
            """|\bfile\b.{0,80}\bnot (found|exist)|\bno such file\b""" +
            """|(ファイル|データ|スクリプト|\.[a-z0-9]{2,4}).{0,20}(開けません|オープンできません|見つかりません|みつかりません|ありません|読み込めません|存在しません)""")
        /** Graphics, sound and DLL troubles name files too, but the game's folder is not the reason. */
        private val SYSTEM = regex("""direct ?(x|3d|draw|sound|show|music)|\bd3d|ddraw|dsound|opengl|vulkan|\.dll\b|\.drv\b|codec|font|フォント""")

        private val WESTERN = Charset.forName("windows-1252")
        private val JAPANESE = Charset.forName("windows-31j")

        /**
         * The Japanese text behind [text] when a Shift-JIS message was read as Western characters ("ƒtƒ@ƒCƒ‹" is "ファイル"): the
         * program needs the Japanese locale. Null for every other text.
         */
        fun readable(text: String): String? {
            if (text.none { it == '\u0192' || it == '\u201A' }) return null // the first bytes of kana
            val bytes = ByteArray(text.length)
            val encoder = WESTERN.newEncoder()
            for ((i, c) in text.withIndex()) bytes[i] = when {
                // Windows leaves the five bytes without a character as they are.
                c.code < 0x100 -> c.code.toByte()
                encoder.canEncode(c) -> encoder.encode(CharBuffer.wrap(charArrayOf(c))).get()
                else -> return null
            }
            // A long text is cut, maybe in the middle of a character.
            for (length in listOf(bytes.size, bytes.size - 1)) try {
                return JAPANESE.newDecoder().decode(ByteBuffer.wrap(bytes, 0, length)).toString()
                    .takeIf { said -> said.count { it in '\u3041'..'\u30FE' } >= 2 }
            } catch (e: CharacterCodingException) { continue }
            return null
        }

        fun kindOf(text: String): Kind? = when {
            readable(text) != null -> null
            RTP.containsMatchIn(text) -> Kind.RTP
            SYSTEM.containsMatchIn(text) -> null
            DISC.containsMatchIn(text) -> Kind.DISC
            INSTALL.containsMatchIn(text) -> Kind.INSTALL
            FILE.containsMatchIn(text) -> Kind.FILE
            else -> null
        }
    }
}
