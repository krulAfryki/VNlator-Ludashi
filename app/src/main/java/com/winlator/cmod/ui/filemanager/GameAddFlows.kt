package com.winlator.cmod.ui.filemanager

import android.content.Context
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.core.ExeIconExtractor
import com.winlator.cmod.core.FileUtils
import com.winlator.cmod.core.GameArchiveImport
import com.winlator.cmod.core.GameScanner
import com.winlator.cmod.core.ShortcutCreator
import com.winlator.cmod.core.VnEngine
import com.winlator.cmod.ui.ThemedAlertHost
import com.winlator.cmod.ui.ThemedProgressHost
import com.winlator.cmod.ui.library.GameStatsLoader
import com.winlator.cmod.ui.library.LibraryImageCache
import com.winlator.cmod.ui.toast.WinToast
import com.winlator.cmod.vndb.VndbLinks
import com.winlator.cmod.vndb.VndbStore
import com.winlator.cmod.vndb.autoLink
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** Adding games to the library: one exe, every game in a folder, or out of an archive. */
class GameAddFlows(private val activity: AppCompatActivity, private val host: Host) {
    interface Host {
        /** Gives the container a drive that reaches [file]; false when no drive letter is free. */
        fun ensureMapped(container: Container, file: File): Boolean
        fun wineHome(container: Container): String
        /** Shows the current folder again. */
        fun reload()
    }

    private class Library(val existing: MutableList<ShortcutCreator.Existing>) {
        val names get() = existing.map { it.name }
    }

    /** A game ticked in the checklist. */
    class Selection(val folder: File, val exe: File, val name: String)

    private val main = Handler(Looper.getMainLooper())

    private fun toast(text: String, long: Boolean = false) {
        main.post { WinToast.show(activity, text, if (long) Toast.LENGTH_LONG else Toast.LENGTH_SHORT) }
    }

    private fun text(id: Int, vararg args: Any) = activity.getString(id, *args)

    private fun library(): Library = Library(ContainerManager(activity).loadShortcuts().mapTo(ArrayList()) { shortcut ->
        ShortcutCreator.Existing(
            shortcut.container.id,
            GameStatsLoader.resolveExeFile(shortcut)?.let(ShortcutCreator::exeKey),
            shortcut.file.nameWithoutExtension
        )
    })

    // Writes one entry and its icon. Runs on [work], which also keeps two adds from picking the same name.
    private fun add(container: Container, exe: File, name: String, library: Library, folder: File?): ShortcutCreator.Result {
        if (!host.ensureMapped(container, exe)) throw IllegalStateException(text(R.string.ui_no_free_drive_letter))
        val result = ShortcutCreator.create(
            container.desktopDir, container.id, host.wineHome(container) + "/.wine", exe, name,
            library.existing, library.names
        )
        if (result is ShortcutCreator.Result.Added) {
            library.existing.add(ShortcutCreator.Existing(container.id, ShortcutCreator.exeKey(exe), result.name))
            runCatching { installArtwork(container, exe, result.name) }
            lookUp(container, result, exe, name, folder)
        }
        return result
    }

    private fun installArtwork(container: Container, exe: File, name: String) {
        val iconDir = container.getIconsDir(64)
        iconDir.mkdirs()
        val icon = File(iconDir, "$name.png")
        val extracted = ExeIconExtractor.extractIcon(exe, icon)
        val storage = File(Environment.getExternalStorageDirectory(), "Winlator")
        val icons = File(storage, "icons").apply { mkdirs() }
        // A new library entry starts with clean artwork: nothing left from an earlier game of this name.
        File(icons, "$name.user.png").delete()
        val userIcon = File(icons, "$name.png")
        if (extracted && !userIcon.exists()) runCatching { FileUtils.copy(icon, userIcon) }
        val covers = File(storage, "covers").apply { mkdirs() }
        File(covers, "$name.png").delete()
        File(covers, "$name.gen.png").delete()
        File(storage, "banners/$name.png").delete()
        LibraryImageCache.notifyArtworkChanged()
    }

    private fun lookUp(container: Container, added: ShortcutCreator.Result.Added, exe: File, wanted: String, folder: File?) {
        val context = activity.applicationContext
        if (!VndbStore.lookupNewGames(context)) return
        val gameDir = folder ?: VnEngine.gameDirOf(exe)?.takeUnless { isBroad(it) }
        // The folder says more than the exe (AdvHD, cs2, BGI...); a name typed in the checklist says most.
        val names = listOfNotNull(wanted.takeIf { folder != null }, gameDir?.name, exe.nameWithoutExtension.takeIf { it.length > 3 })
        lookups.execute {
            runCatching { VndbLinks.autoLink(container, added.file, names, VndbStore.account(context)?.token) }
        }
    }

    private fun isBroad(dir: File) = dir == Environment.getExternalStorageDirectory() ||
        dir == Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)

    fun addGame(exe: File, container: Container) {
        work.execute {
            try {
                when (val result = add(container, exe, ShortcutCreator.smartName(exe), library(), null)) {
                    is ShortcutCreator.Result.AlreadyAdded -> toast(text(R.string.vnlib_already_added, result.name), true)
                    is ShortcutCreator.Result.Added ->
                        if (result.name == ShortcutCreator.smartName(exe)) toast(text(R.string.ui_game_added_to_library))
                        else toast(text(R.string.vnlib_added_as, result.name), true)
                }
            } catch (e: Exception) {
                toast(text(R.string.vnlib_add_failed, e.message ?: e.javaClass.simpleName), true)
            }
        }
    }

    private fun containersOrWarn(): List<Container>? {
        val containers = ContainerManager(activity).containers
        if (containers.isEmpty()) {
            toast(text(R.string.ui_create_a_container_first))
            return null
        }
        return lastUsedFirst(activity, containers)
    }

    fun addAllGames(folder: File) = findGames(folder, single = false)

    private fun findGames(folder: File, single: Boolean) {
        val containers = containersOrWarn() ?: return
        val cancelled = AtomicBoolean(false)
        val progress = ThemedProgressHost.show(activity, text(R.string.vnlib_scanning)) { cancelled.set(true) }
        work.execute {
            try {
                val games = if (single || VnEngine.isGameFolder(folder)) listOfNotNull(GameScanner.scanGame(folder, cancelled::get))
                else GameScanner.scanFolder(folder, cancelled::get) { done, total -> update(progress, done.toLong(), total.toLong(), "$done / $total") }
                val inLibrary = library().existing.mapNotNullTo(HashSet()) { it.exeKey }
                val new = games.filter { game -> game.candidates.none { ShortcutCreator.exeKey(it) in inLibrary } }
                val known = games.size - new.size
                main.post {
                    ThemedProgressHost.dismiss(progress)
                    if (cancelled.get() || activity.isFinishing) return@post
                    if (new.isEmpty()) {
                        ThemedAlertHost.info(activity, text(R.string.vnlib_add_all), text(R.string.vnlib_no_games, known))
                    } else {
                        showGameChecklist(activity, new, known, containers) { selections, container -> addSelected(selections, container) }
                    }
                }
            } catch (e: Exception) {
                main.post { ThemedProgressHost.dismiss(progress) }
                toast(text(R.string.vnlib_add_failed, e.message ?: e.javaClass.simpleName), true)
            }
        }
    }

    private fun addSelected(selections: List<Selection>, container: Container) {
        rememberContainer(activity, container)
        val cancelled = AtomicBoolean(false)
        val progress = ThemedProgressHost.show(activity, text(R.string.vnlib_adding)) { cancelled.set(true) }
        work.execute {
            var added = 0
            var failed = 0
            var error = ""
            try {
                val library = library()
                for ((index, selection) in selections.withIndex()) {
                    if (cancelled.get()) break
                    update(progress, index.toLong(), selections.size.toLong(), selection.name)
                    try {
                        if (add(container, selection.exe, selection.name, library, selection.folder) is ShortcutCreator.Result.Added) added++
                    } catch (e: Exception) {
                        failed++
                        error = e.message ?: e.javaClass.simpleName
                    }
                }
            } catch (e: Exception) {
                failed = selections.size - added
                error = e.message ?: e.javaClass.simpleName
            }
            main.post { ThemedProgressHost.dismiss(progress) }
            if (failed > 0) toast(text(R.string.vnlib_added_count_failed, added, failed, error), true)
            else toast(text(R.string.vnlib_added_count, added))
        }
    }

    private fun update(progress: View, done: Long, total: Long, status: String) {
        val percent = if (total > 0) (done * 100 / total).toInt().coerceIn(0, 100) else 0
        main.post { ThemedProgressHost.update(progress, percent, status) }
    }

    fun extractArchive(archive: File) {
        showArchiveDialog(activity, archive) { charset -> extract(archive, charset) }
    }

    private fun extract(archive: File, charset: GameArchiveImport.NameCharset) {
        val cancelled = AtomicBoolean(false)
        val progress = ThemedProgressHost.show(activity, text(R.string.vnlib_extracting)) { cancelled.set(true) }
        work.execute {
            try {
                var shown = 0L
                val result = GameArchiveImport.extract(archive, charset, cancelled = cancelled::get) { done, total ->
                    val now = System.currentTimeMillis()
                    if (now - shown >= 150) {
                        shown = now
                        update(progress, done, total, sizeProgress(done, total))
                    }
                }
                main.post {
                    ThemedProgressHost.dismiss(progress)
                    if (activity.isFinishing) return@post
                    host.reload()
                    ThemedAlertHost.confirm(
                        activity, text(R.string.vnlib_extracted_title), text(R.string.vnlib_extracted_message, result.name),
                        text(R.string.vnlib_add_to_library), { findGames(result, single = true) })
                }
            } catch (e: Exception) {
                main.post {
                    ThemedProgressHost.dismiss(progress)
                    host.reload()
                }
                toast(archiveError(activity, e), true)
            }
        }
    }

    private fun sizeProgress(done: Long, total: Long) =
        android.text.format.Formatter.formatShortFileSize(activity, done) + " / " +
            android.text.format.Formatter.formatShortFileSize(activity, total)

    companion object {
        private val work = Executors.newSingleThreadExecutor()
        private val lookups = Executors.newSingleThreadExecutor()
        private const val PREFS = "vn_library"
        private const val LAST_CONTAINER = "last_container"

        @JvmStatic
        fun lastContainerId(context: Context): Int =
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(LAST_CONTAINER, -1)

        @JvmStatic
        fun rememberContainer(context: Context, container: Container) {
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(LAST_CONTAINER, container.id).apply()
        }

        @JvmStatic
        fun lastUsedFirst(context: Context, containers: List<Container>): List<Container> {
            val last = lastContainerId(context)
            return containers.sortedBy { if (it.id == last) 0 else 1 }
        }
    }
}
