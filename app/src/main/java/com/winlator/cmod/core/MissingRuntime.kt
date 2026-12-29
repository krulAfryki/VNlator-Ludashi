package com.winlator.cmod.core

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.winlator.cmod.components.ComponentCatalog
import com.winlator.cmod.components.OfflineComponentInstaller
import com.winlator.cmod.container.Container
import java.io.File

/**
 * Games that import a Microsoft redistributable DLL Wine does not ship (mfc140u.dll for
 * Muv-Luv, msvbvm60.dll, ...) just do not start. Wine reports it on its loader channel:
 *   err:module:import_dll Library mfc140u.dll (which is needed by L"D:\\...\\game.exe") not found
 * WINEDEBUG keeps `err+module` on for this (see VnMediaDebug.wineDebug). [Detector] watches the
 * guest output for such lines and reports a [Suggestion] once per DLL; [installAfterExit]
 * installs the matching catalog component as soon as the container's Wine session has ended.
 */
object MissingRuntime {
    private const val TAG = "MissingRuntime"
    private const val INSTALLS_PREFS = "component_installs"
    private val IMPORT_FAILED = Regex("""import_dll Library (\S+) \(which is needed by L"([^"]+)"\) not found""")

    data class Suggestion(val dll: String, val neededBy: String, val component: String, val label: String)

    private fun entry(pattern: String, component: String, label: String) =
        Triple(Regex(pattern, RegexOption.IGNORE_CASE), component, label)

    /**
     * True when the app cannot install it, so the user has to run the game's (or Microsoft's) installer:
     * an empty component (no catalog package holds the DLL) or an entry that is not installable offline.
     */
    @JvmStatic
    fun isManual(component: String): Boolean = component.isEmpty() || component == "vbrun6"

    /**
     * DLL name pattern -> (catalog component, what it is). Only redistributables Wine lacks, and only
     * components whose package really holds the DLL (checked against the archives, see
     * tools/vnlab/research/05-dll-audit.md). "" = no package holds it.
     * Side-by-side (manifest) programs need no extra line: Wine ignores the failed dependency and
     * then reports the import.
     */
    private val MAP: List<Triple<Regex, String, String>> = listOf(
        // No ATL DLL exists for 2013/2015+, and the catalog's "2012" package is Microsoft's 2010 one.
        entry("^atl1[24]0", "", "Visual C++ ATL runtime"),
        entry("^(mfcm?110|vcamp110|vccorlib110)", "", "Visual C++ 2012 runtime"),
        entry("^(mfcm?7[01]|atl7[01])", "", "Visual C++ .NET (MFC/ATL 7) runtime"),
        entry("^msvbvm50\\.dll$", "", "Visual Basic 5 runtime"),
        // The small "_dll" packages hold only msvcp/msvcr (2022: everything); MFC comes with the full installer.
        entry("^(mfcm?140|msvcp140|vcruntime140|concrt140|vcomp140|vccorlib140|vcamp140)", "vcredist2022_dll", "Visual C++ 2015-2022 runtime"),
        entry("^(mfcm?120|vcomp120|vcamp120|vccorlib120)", "vcredist2013", "Visual C++ 2013 runtime"),
        entry("^(msvcp120|msvcr120)", "vcredist2013_dll", "Visual C++ 2013 runtime"),
        entry("^(msvcp110|msvcr110)", "vcredist2012_dll", "Visual C++ 2012 runtime"),
        entry("^(mfcm?100|vcomp100|atl100)", "vcredist2010", "Visual C++ 2010 runtime"),
        entry("^(msvcp100|msvcr100)", "vcredist2010_dll", "Visual C++ 2010 runtime"),
        entry("^(mfcm?90|vcomp90|atl90)", "vcredist2008", "Visual C++ 2008 runtime"),
        entry("^(msvcp90|msvcr90)", "vcredist2008_dll", "Visual C++ 2008 runtime"),
        entry("^(mfcm?80|atl80|vcomp\\.)", "vcredist2005", "Visual C++ 2005 runtime"),
        entry("^(msvcp80|msvcr80)", "vcredist2005_dll", "Visual C++ 2005 runtime"),
        // [ComponentCatalog.withFixes] makes this one hold the ANSI mfc42.dll too.
        entry("^mfc42", "mfc42", "MFC 4.2 runtime"),
        entry("^mfc40", "mfc40", "MFC 4.0 runtime"),
        entry("^msvbvm60\\.dll$", "vbrun6", "Visual Basic 6 runtime"),
        entry("^openal32\\.dll$", "oalinst_dll", "OpenAL"),
        entry("^physxloader\\.dll$", "physx", "PhysX runtime"),
        entry("^xlive\\.dll$", "XLiveRedist", "Games for Windows Live runtime"),
    )

    /** What makes two suggestions the same one: the component, or the DLL when there is none. */
    private fun id(component: String, dll: String) = component.ifEmpty { dll.lowercase() }

    /** True when [dll] is in one of the prefix's system folders. */
    private fun inSystem(container: Container, dll: String): Boolean =
        listOf("syswow64", "system32").any { dir ->
            File(container.rootDir, ".wine/drive_c/windows/$dir").list()?.any { it.equals(dll, ignoreCase = true) } == true
        }

    /** Wine's own replacements for .NET and Internet Explorer, which a new container does not have. */
    private fun matchAddon(line: String): Suggestion? = when {
        line.contains("Wine Mono is not installed") -> Suggestion("Wine Mono", ".NET", "mono-10.4.1", "Wine Mono (.NET)")
        line.contains("Could not find Wine Gecko") -> Suggestion("Wine Gecko", "HTML", "gecko", "Wine Gecko (HTML)")
        else -> null
    }

    fun match(line: String): Suggestion? {
        matchAddon(line)?.let { return it }
        val m = IMPORT_FAILED.find(line) ?: return null
        val dll = m.groupValues[1]
        val exe = m.groupValues[2].replace("\\\\", "\\").substringAfterLast('\\')
        val entry = MAP.firstOrNull { it.first.containsMatchIn(dll) } ?: return null
        return Suggestion(dll, exe, entry.second, entry.third)
    }

    private const val PENDING_PREFS = "missing_components"

    /** Remembers what a game asked for so the shortcut editor's Advanced tab can offer it. */
    @JvmStatic
    fun record(context: Context, container: Container, s: Suggestion) {
        val prefs = context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
        val key = "c${container.id}"
        val entry = listOf(s.component, s.label, s.dll, s.neededBy).joinToString("|")
        val old = prefs.getStringSet(key, emptySet()).orEmpty().filterNot {
            val p = it.split('|')
            p.size >= 4 && id(p[0], p[2]) == id(s.component, s.dll)
        }
        prefs.edit().putStringSet(key, (old + entry).toSet()).commit()
    }

    /** Components games of this container asked for that are not installed yet. */
    @JvmStatic
    fun pending(context: Context, container: Container): List<Suggestion> =
        context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
            .getStringSet("c${container.id}", emptySet()).orEmpty().mapNotNull {
                val p = it.split('|')
                if (p.size < 4 || alreadyInstalled(context, container, p[0])
                    // What the user installs by hand is only known by its file.
                    || isManual(p[0]) && inSystem(container, p[2])) null
                else Suggestion(p[2], p[3], p[0], p[1])
            }.sortedBy { it.label }

    private fun clearPending(context: Context, container: Container, component: String) {
        val prefs = context.getSharedPreferences(PENDING_PREFS, Context.MODE_PRIVATE)
        val key = "c${container.id}"
        prefs.edit().putStringSet(key, prefs.getStringSet(key, emptySet()).orEmpty().filterNot { it.substringBefore('|') == component }.toSet()).commit()
    }

    @JvmStatic
    fun alreadyInstalled(context: Context, container: Container, component: String): Boolean =
        context.getSharedPreferences(INSTALLS_PREFS, Context.MODE_PRIVATE)
            .getStringSet("c${container.id}", emptySet()).orEmpty().contains(component) &&
            // Installed before the package held the ANSI DLL: offer it again.
            (component != "mfc42" || inSystem(container, "mfc42.dll"))

    /** Guest-output watcher (a ProcessHelper debug callback). Reports each component once per session. */
    class Detector(private val onSuggestion: (Suggestion) -> Unit) : Callback<String> {
        private val reported = HashSet<String>()
        override fun call(line: String) {
            if (!line.contains("import_dll") && !line.contains("Wine Mono") && !line.contains("Wine Gecko")) return
            val s = match(line) ?: return
            synchronized(reported) { if (!reported.add(id(s.component, s.dll))) return }
            onSuggestion(s)
        }
    }

    /**
     * Installs [component] into [container] once its Wine session has ended (installs are refused
     * while a session holds the prefix, and wineserver writes the registry back on exit).
     * Runs on its own thread; reports the result with a toast.
     */
    @JvmStatic
    fun installAfterExit(context: Context, container: Container, component: String, label: String, onDone: (() -> Unit)? = null) {
        val app = context.applicationContext
        val main = Handler(Looper.getMainLooper())
        fun toast(text: String) = main.post { Toast.makeText(app, text, Toast.LENGTH_LONG).show() }
        Thread({
            try {
                // Wait for the game's session to end (up to 2 minutes).
                var leased = false
                for (i in 0 until 240) {
                    if (ContainerSessionGate.edit(container.id)) { leased = true; break }
                    Thread.sleep(500)
                }
                if (!leased) { toast("Could not install $label: the container is still running."); return@Thread }
                try {
                    // wineserver flushes the registry when it exits; let it finish first.
                    for (i in 0 until 30) { if (!wineserverRunning()) break; Thread.sleep(500) }
                    toast("Installing $label…")
                    val catalog = ComponentCatalog.load()
                    val c = catalog.firstOrNull { it.name == component }
                    val error = when {
                        catalog.isEmpty() -> "could not load the component catalog (no connection?)"
                        c == null -> "$component is not in the component catalog"
                        else -> OfflineComponentInstaller.install(app, container, c)
                    }
                    if (error == null) {
                        val prefs = app.getSharedPreferences(INSTALLS_PREFS, Context.MODE_PRIVATE)
                        val key = "c${container.id}"
                        prefs.edit().putStringSet(key, prefs.getStringSet(key, emptySet()).orEmpty() + component).commit()
                        clearPending(app, container, component)
                        toast("$label installed. Start the game again.")
                    } else toast("Could not install $label: $error")
                } finally {
                    ContainerSessionGate.edited(container.id)
                    onDone?.let { main.post(it) }
                }
            } catch (e: Exception) {
                Log.e(TAG, "install $component", e)
                toast("Could not install $label: ${e.message ?: e.javaClass.simpleName}")
            }
        }, "MissingRuntimeInstall").start()
    }

    private fun wineserverRunning(): Boolean {
        val procs = File("/proc").listFiles() ?: return false
        for (p in procs) {
            if (!p.name.all { it.isDigit() }) continue
            val cmd = try { File(p, "cmdline").readText() } catch (e: Exception) { continue }
            if (cmd.substringBefore('\u0000').endsWith("wineserver")) return true
        }
        return false
    }
}
