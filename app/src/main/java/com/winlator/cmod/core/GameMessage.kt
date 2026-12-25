package com.winlator.cmod.core

import com.winlator.cmod.R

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
        DISC(R.string.vn_message_disc)
    }

    private var text: String? = null
    private var at = 0L

    override fun call(line: String) {
        if (!line.contains(":msgbox:")) return
        val said = VnLogText.wideString(line)?.trim()?.take(MAX_LENGTH)?.ifEmpty { null } ?: return
        synchronized(this) {
            text = said
            at = clock()
        }
    }

    /** What the game said shortly before it ended after [durationMs]; later messages are about saving, quitting and the like. */
    @Synchronized
    fun atEnd(durationMs: Long): String? = text.takeIf { durationMs <= START_MS && clock() - at <= START_MS }

    companion object {
        const val START_MS = 180_000L
        private const val MAX_LENGTH = 300

        private fun regex(pattern: String) = Regex(pattern, setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))

        private val DISC = regex("""\b(insert|put|need|requires?)\b.{0,40}\b(cd|dvd|disc|disk)\b|(ディスク|CD|DVD)(-?ROM)?.{0,12}(挿入|入れて|セット)""")
        private val INSTALL = regex("""\bregistry\b|\bnot\b.{0,12}\binstalled\b|\breinstall\b|レジストリ|インストールされていません|再インストール|インストールして""")
        private val FILE = regex("""\b(cannot|can't|can not|could not|couldn't|unable to|failed to)\b.{0,20}\b(open|find|load|read)\b""" +
            """|\bfile\b.{0,80}\bnot (found|exist)|\bno such file\b""" +
            """|(ファイル|データ|スクリプト|\.[a-z0-9]{2,4}).{0,20}(開けません|オープンできません|見つかりません|みつかりません|ありません|読み込めません|存在しません)""")
        /** Graphics, sound and DLL troubles name files too, but the game's folder is not the reason. */
        private val SYSTEM = regex("""direct ?(x|3d|draw|sound|show|music)|\bd3d|ddraw|dsound|opengl|vulkan|\.dll\b|\.drv\b|codec|font|フォント""")

        fun kindOf(text: String): Kind? = when {
            SYSTEM.containsMatchIn(text) -> null
            DISC.containsMatchIn(text) -> Kind.DISC
            INSTALL.containsMatchIn(text) -> Kind.INSTALL
            FILE.containsMatchIn(text) -> Kind.FILE
            else -> null
        }
    }
}
