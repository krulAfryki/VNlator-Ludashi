package com.winlator.cmod.core

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.winlator.cmod.container.Container
import com.winlator.cmod.winhandler.WinHandler
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.util.Locale

/**
 * Virtual CD-ROM drive for disc-based installers and games (e.g. Ever17's two-CD installer).
 *
 * Android cannot mount an image without root, so a disc image (.iso, or raw .bin/.img/.mdf) is unpacked once into
 * `files/discs/<id>/` (see [IsoImage]) with `.windows-label`/`.windows-serial` files, which Wine's mountmgr reads as
 * the volume label and serial of a CD drive. A container that used the feature gets a drive (first free letter
 * from E:) of type `cdrom` (`HKLM\Software\Wine\Drives`) whose dosdevices link points at the inserted disc, or at
 * an empty folder when none is inserted.
 *
 * Swapping discs while Wine runs: the link is repointed, then `C:\vnprobe\vndisc.exe` (built with VNprobe) asks
 * mountmgr to redefine the drive (`IOCTL_MOUNTMGR_DEFINE_UNIX_DRIVE`), so the label and serial of the new disc are
 * read; mountmgr otherwise reads them only at start.
 */
object VirtualDiscs {
    private const val TAG = "VirtualDiscs"
    private const val EXTRA_ENABLED = "vnDiscDrive"
    private const val EXTRA_INSERTED = "vnDisc"
    const val HELPER = "C:\\vnprobe\\vndisc.exe"

    class Disc(val id: String, val name: String, val label: String, val bytes: Long, val dir: File)

    /** Status of the running import, or null. */
    var status by mutableStateOf<String?>(null)
        private set
    /** Import progress 0..1, or -1 when not importing. */
    var progress by mutableFloatStateOf(-1f)
        private set
    /** Bumped when the disc list or an inserted disc changes. */
    var revision by mutableIntStateOf(0)
        private set
    @Volatile private var cancelRequested = false
    @Volatile private var importing = false

    fun root(context: Context): File = File(context.filesDir, "discs")
    private fun emptyDir(context: Context): File = File(root(context), ".empty").apply { mkdirs() }

    fun list(context: Context): List<Disc> =
        root(context).listFiles { f -> f.isDirectory && !f.name.startsWith(".") && !f.name.endsWith(".part") }
            ?.mapNotNull { dir ->
                try {
                    val info = JSONObject(File(dir, "info.json").readText())
                    Disc(dir.name, info.optString("name", dir.name), info.optString("label"), info.optLong("bytes"), File(dir, "disc"))
                } catch (e: Exception) { null }
            }?.sortedBy { it.name.lowercase(Locale.ROOT) } ?: emptyList()

    fun driveLetter(container: Container): Char {
        val used = container.drivesIterator().map { it[0].lowercase(Locale.ENGLISH).first() }.toSet()
        return ('e'..'y').first { it !in used }
    }

    fun inserted(container: Container): String = container.getExtra(EXTRA_INSERTED)

    fun isEnabled(container: Container): Boolean = container.getExtra(EXTRA_ENABLED) == "1"

    private fun linkFile(container: Container): File =
        File(container.rootDir, ".wine/dosdevices/${driveLetter(container)}:")

    private fun discDir(context: Context, id: String): File? =
        if (id.isEmpty()) null else File(root(context), "$id/disc").takeIf { it.isDirectory }

    /** Called before Wine starts (after the dosdevices links are rebuilt): drive link and CD-ROM type. */
    @JvmStatic
    fun prepare(context: Context, container: Container) {
        if (!isEnabled(container)) return
        try {
            val letter = driveLetter(container)
            val target = discDir(context, inserted(container)) ?: emptyDir(context)
            FileUtils.symlink(target.absolutePath, linkFile(container).absolutePath)
            WineRegistryEditor(File(container.rootDir, ".wine/system.reg")).use { reg ->
                reg.setCreateKeyIfNotExist(true)
                reg.setStringValue("Software\\Wine\\Drives", "$letter:", "cdrom")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Could not prepare the disc drive", e)
        }
    }

    /**
     * Inserts [discId] (or ejects with null) into [container]'s drive; while Wine runs, [winHandler] runs the
     * helper that makes Wine re-read the drive. Returns a message for the user.
     */
    fun insert(context: Context, container: Container, discId: String?, winHandler: WinHandler?): String {
        val letter = driveLetter(container)
        val target = discId?.let { discDir(context, it) } ?: emptyDir(context)
        container.putExtra(EXTRA_ENABLED, "1")
        container.putExtra(EXTRA_INSERTED, discId ?: "")
        container.saveData()
        FileUtils.symlink(target.absolutePath, linkFile(container).absolutePath)
        revision++
        val helper = File(container.rootDir, ".wine/drive_c/vnprobe/vndisc.exe")
        val drive = letter.uppercaseChar()
        val what = if (discId == null) "Disc ejected from $drive:" else "Disc inserted in $drive:"
        if (winHandler == null) return what
        if (!helper.isFile) return "$what. Update Wine patches & VN Probe so Wine notices the change while running; until then restart the game."
        winHandler.exec("\"$HELPER\" $letter ${target.absolutePath}")
        return what
    }

    fun delete(context: Context, container: Container?, disc: Disc, winHandler: WinHandler?) {
        if (container != null && inserted(container) == disc.id) insert(context, container, null, winHandler)
        FileUtils.delete(File(root(context), disc.id))
        revision++
    }

    fun cancelImport() { cancelRequested = true }

    /** Unpacks the image at [uri] in a background thread; [done] runs on that thread with the new disc or null. */
    fun import(context: Context, uri: Uri, done: (Disc?) -> Unit) {
        if (importing) return
        importing = true
        cancelRequested = false
        val app = context.applicationContext
        status = "Reading disc image…"
        progress = 0f
        Thread({
            var result: Disc? = null
            var part: File? = null
            try {
                val name = displayName(app, uri) ?: "disc"
                app.contentResolver.openFileDescriptor(uri, "r").use { pfd ->
                    requireNotNull(pfd) { "Cannot open $name" }
                    FileInputStream(pfd.fileDescriptor).channel.use { channel ->
                        val iso = IsoImage(channel)
                        val id = name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._ -]"), "_").take(48).trim() +
                            "-" + java.lang.Long.toHexString(channel.size())
                        val dir = File(root(app), id)
                        if (File(dir, "info.json").isFile) {
                            result = list(app).firstOrNull { it.id == id }
                            status = "$name is already added"
                            return@use
                        }
                        val bytes = iso.entries().filter { !it.directory }.sumOf { it.size }
                        root(app).mkdirs()
                        if (root(app).usableSpace < bytes + 64L * 1024 * 1024)
                            throw IllegalStateException("Not enough free space: ${bytes / (1024 * 1024)} MB needed")
                        part = File(root(app), "$id.part").also { FileUtils.delete(it) }
                        val disc = File(part, "disc")
                        iso.extract(disc, { cancelRequested }) { doneBytes, total ->
                            progress = if (total > 0) doneBytes.toFloat() / total else 1f
                            status = "Unpacking $name: ${doneBytes / (1024 * 1024)} / ${total / (1024 * 1024)} MB"
                        }
                        File(disc, ".windows-label").writeText(iso.label + "\n")
                        File(disc, ".windows-serial").writeText(String.format(Locale.ROOT, "%08x\n", iso.serial))
                        File(part, "info.json").writeText(JSONObject()
                            .put("name", name).put("label", iso.label).put("bytes", bytes).toString())
                        FileUtils.delete(dir)
                        if (!part!!.renameTo(dir)) throw IllegalStateException("Cannot store the disc")
                        part = null
                        result = Disc(id, name, iso.label, bytes, File(dir, "disc"))
                        status = "Added $name (${iso.label.ifEmpty { "no label" }})"
                    }
                }
            } catch (e: Throwable) {
                Log.w(TAG, "Disc import failed", e)
                status = if (cancelRequested) "Cancelled" else "Could not add the disc: ${e.message}"
            } finally {
                part?.let { FileUtils.delete(it) }
                progress = -1f
                importing = false
                revision++
            }
            done(result)
        }, "vn-disc-import").start()
    }

    private fun displayName(context: Context, uri: Uri): String? =
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: Exception) { null } ?: uri.lastPathSegment?.substringAfterLast('/')
}
