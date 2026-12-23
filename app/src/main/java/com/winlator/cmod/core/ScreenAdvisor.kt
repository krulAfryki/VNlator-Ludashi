package com.winlator.cmod.core

import com.winlator.cmod.container.Shortcut

/**
 * Many visual novels have a 1024x768 or 1280x960 window or full-screen mode, larger than the default 1280x720 screen: the
 * window is cut off at the bottom, the mode does not exist. The user32 VN patch prints
 * `vnscreen: mode|window|framed <w>x<h> desktop <w>x<h>`, and the user is offered a fitting screen size or "Fit game window" for that game.
 * "framed": the game's picture fits, but its caption pushes the bottom of it off the screen (a 1280x720 window on 1280x720).
 */
object ScreenAdvisor {
    data class Size(val width: Int, val height: Int) {
        override fun toString() = "${width}x$height"
        fun holds(other: Size) = width >= other.width && height >= other.height
    }

    private val LINE = Regex("""vnscreen: (mode|window|framed) (\d+)x(\d+) desktop (\d+)x(\d+)""")
    private const val ASKED = "screenAsked"

    /** Shortcut extra: this game's own "Fit game window" setting (1 on, 0 off, empty: the global one). */
    const val FIT_WINDOW = "fitGameWindow"
    private val SCREENS = listOf(Size(1024, 768), Size(1152, 864), Size(1280, 960), Size(1600, 900), Size(1440, 1080), Size(1920, 1080))
    private val LARGEST = Size(1920, 1200)

    /** What does not fit: a full-screen mode, a window's picture, or only the frame around a picture that fits. */
    enum class Kind { MODE, WINDOW, FRAMED }

    fun kind(line: String): Kind? = when (LINE.find(line)?.groupValues?.get(1)) {
        "mode" -> Kind.MODE
        "window" -> Kind.WINDOW
        "framed" -> Kind.FRAMED
        else -> null
    }

    /** The screen for a program that printed [line], null when it needs none (or something no phone should draw). */
    fun parse(line: String): Size? {
        val (kind, w, h, dw, dh) = LINE.find(line)?.destructured ?: return null
        val wanted = Size(w.toInt(), h.toInt())
        val desktop = Size(dw.toInt(), dh.toInt())
        if (kind != "framed" && desktop.holds(wanted) || !LARGEST.holds(wanted)) return null
        // A full-screen mode fills a screen of exactly its size.
        return if (kind == "mode") wanted else forWindow(wanted).takeUnless { desktop.holds(it) }
    }

    /** The window's frame, caption and menu must fit as well; a window as large as the largest screen is played full screen. */
    fun forWindow(client: Size): Size = SCREENS.firstOrNull { it.holds(Size(client.width + 8, client.height + 60)) } ?: client

    @JvmStatic
    fun shouldAsk(shortcut: Shortcut?, screen: String): Boolean = shortcut != null && screen !in shortcut.getExtra(ASKED).split(' ')

    @JvmStatic
    fun markAsked(shortcut: Shortcut, screen: String) {
        shortcut.putExtra(ASKED, (shortcut.getExtra(ASKED) + " " + screen).trim())
        shortcut.saveData()
    }

    @JvmStatic
    fun apply(shortcut: Shortcut, screen: String, kind: Kind) {
        shortcut.putExtra("screenSize", screen)
        // On the larger screen only the game's window is shown, enlarged.
        if (kind != Kind.MODE) shortcut.putExtra(FIT_WINDOW, "1")
        shortcut.saveData()
    }

    /** QLIE looks for its mode in the list and gives up without asking for it, so the patch never sees it. */
    @JvmStatic
    fun forEngine(engine: String?, screen: String): String? {
        if (engine != "qlie") return null
        val (w, h) = Regex("""(\d+)x(\d+)""").find(screen)?.destructured ?: return null
        return if (Size(w.toInt(), h.toInt()).holds(Size(1024, 768))) null else "1280x960"
    }

    class Detector(private val onLarger: (String, Kind) -> Unit) : Callback<String> {
        private var done = false
        override fun call(line: String) {
            if (done || !line.contains("vnscreen: ")) return
            val screen = parse(line) ?: return
            done = true
            onLarger(screen.toString(), kind(line) ?: return)
        }
    }
}
