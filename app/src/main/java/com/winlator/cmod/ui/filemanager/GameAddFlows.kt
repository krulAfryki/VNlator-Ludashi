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
import com.winlator.cmod.core.NameGuess
import com.winlator.cmod.core.ShortcutCreator
import com.winlator.cmod.core.VnEngine
import com.winlator.cmod.core.VnLogPe
import com.winlator.cmod.ui.ThemedAlertHost
import com.winlator.cmod.ui.ThemedProgressHost
import com.winlator.cmod.ui.library.GameStatsLoader
import com.winlator.cmod.ui.library.LibraryImageCache
import com.winlator.cmod.ui.toast.WinToast
import com.winlator.cmod.vndb.Found
import com.winlator.cmod.vndb.NewGame
import com.winlator.cmod.vndb.VndbAddGame
import com.winlator.cmod.vndb.VndbException
import com.winlator.cmod.vndb.VndbStore
import com.winlator.cmod.vndb.VndbVn
import java.io.File
import java.io.IOException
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
    class Selection(val exe: File, val name: String)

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
    private fun add(container: Container, exe: File, name: String, library: Library): ShortcutCreator.Result {
        if (!host.ensureMapped(container, exe)) throw IllegalStateException(text(R.string.ui_no_free_drive_letter))
        val result = ShortcutCreator.create(
            container.desktopDir, container.id, host.wineHome(container) + "/.wine", exe, name,
            library.existing, library.names
        )
        if (result is ShortcutCreator.Result.Added) {
            library.existing.add(ShortcutCreator.Existing(container.id, ShortcutCreator.exeKey(exe), result.name))
            runCatching { installArtwork(container, exe, result.name) }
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

    // What VNDB is searched for. [typed] is a name the user wrote in the checklist: that one first.
    private fun guesses(exe: File, typed: String?): List<String> {
        val version = VnLogPe.read(exe).version
        val guessed = NameGuess.guess(exe.absolutePath, exe.parentFile?.list().orEmpty().toList(),
            version["ProductName"], version["FileDescription"])
        return (listOfNotNull(typed) + guessed).distinctBy { it.lowercase() }
    }

    // Opens the VNDB dialog for one new game. Without a network the game simply stays as it was added.
    private fun offerEntry(game: NewGame) {
        val context = activity.applicationContext
        lookups.execute {
            var problem: Exception? = null
            val found = try {
                VndbAddGame.find(game.guesses) { VndbAddGame.search(context, it) }
            } catch (e: VndbException) {
                problem = e
                null
            } catch (e: IOException) {
                toast(text(R.string.vnfind_offline), true)
                return@execute
            } catch (e: Exception) {
                problem = e
                null
            }
            problem?.let { toast(it.message ?: it.javaClass.simpleName, true) }
            if (found != null) main.post {
                if (!activity.isFinishing && !activity.isDestroyed) VndbAddGame.show(activity, game, found) { host.reload() }
            }
        }
    }

    // Several new games: search them one by one, then one list.
    private fun offerEntries(games: List<NewGame>) {
        val context = activity.applicationContext
        val cancelled = AtomicBoolean(false)
        val progress = ThemedProgressHost.show(activity, text(R.string.vnfind_searching)) { cancelled.set(true) }
        lookups.execute {
            val found = ArrayList<Pair<NewGame, Found>>()
            var requests = 0
            var problem: String? = null
            try {
                for ((index, game) in games.withIndex()) {
                    if (cancelled.get()) break
                    update(progress, index.toLong(), games.size.toLong(), game.file.nameWithoutExtension)
                    found.add(game to VndbAddGame.find(game.guesses.take(2)) {
                        // VNDB allows 200 requests in 5 minutes.
                        Thread.sleep(if (++requests < 150) 400 else 1600)
                        VndbAddGame.search(context, it)
                    })
                }
            } catch (e: VndbException) {
                problem = e.message
            } catch (e: IOException) {
                problem = text(R.string.vnfind_offline)
            } catch (e: Exception) {
                problem = e.message
            }
            problem?.let { toast(it, true) }
            main.post {
                ThemedProgressHost.dismiss(progress)
                if (found.isNotEmpty() && !cancelled.get() && !activity.isFinishing && !activity.isDestroyed)
                    VndbAddGame.showList(activity, found) { linkAll(it) }
            }
        }
    }

    private fun linkAll(choices: List<Pair<NewGame, VndbVn>>) {
        val context = activity.applicationContext
        val cancelled = AtomicBoolean(false)
        val progress = ThemedProgressHost.show(activity, text(R.string.vnfind_linking)) { cancelled.set(true) }
        work.execute {
            var linked = 0
            for ((index, choice) in choices.withIndex()) {
                if (cancelled.get()) break
                update(progress, index.toLong(), choices.size.toLong(), choice.second.title)
                if (runCatching { VndbAddGame.apply(context, choice.first, choice.second) }.isSuccess) linked++
            }
            main.post {
                ThemedProgressHost.dismiss(progress)
                host.reload()
            }
            toast(text(R.string.vnfind_linked_count, linked, choices.size))
        }
    }

    fun addGame(exe: File, container: Container) {
        work.execute {
            try {
                val guesses = guesses(exe, null)
                val name = guesses.firstOrNull()?.let(ShortcutCreator::sanitizeName) ?: ShortcutCreator.smartName(exe)
                when (val result = add(container, exe, name, library())) {
                    is ShortcutCreator.Result.AlreadyAdded -> toast(text(R.string.vnlib_already_added, result.name), true)
                    is ShortcutCreator.Result.Added -> {
                        if (result.name == name) toast(text(R.string.ui_game_added_to_library))
                        else toast(text(R.string.vnlib_added_as, result.name), true)
                        if (VndbStore.lookupNewGames(activity)) offerEntry(NewGame(container, result.file, guesses))
                    }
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
            val new = ArrayList<NewGame>()
            val lookUp = VndbStore.lookupNewGames(activity)
            try {
                val library = library()
                for ((index, selection) in selections.withIndex()) {
                    if (cancelled.get()) break
                    update(progress, index.toLong(), selections.size.toLong(), selection.name)
                    try {
                        val result = add(container, selection.exe, selection.name, library)
                        if (result is ShortcutCreator.Result.Added) {
                            added++
                            if (lookUp) {
                                // The checklist's name (the folder's, or what was typed) is searched first.
                                new.add(NewGame(container, result.file, guesses(selection.exe, selection.name)))
                            }
                        }
                    } catch (e: Exception) {
                        failed++
                        error = e.message ?: e.javaClass.simpleName
                    }
                }
            } catch (e: Exception) {
                failed = selections.size - added
                error = e.message ?: e.javaClass.simpleName
            }
            main.post {
                ThemedProgressHost.dismiss(progress)
                if (!activity.isFinishing && !activity.isDestroyed) {
                    if (new.size == 1) offerEntry(new[0]) else if (new.isNotEmpty()) offerEntries(new)
                }
            }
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
                val result = GameArchiveImport.extract(archive, charset, cancelled = cancelled::get, sevenZip = sevenZip(activity)) { done, total ->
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
