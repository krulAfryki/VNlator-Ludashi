package com.winlator.cmod.core

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.winlator.cmod.R
import com.winlator.cmod.container.Container
import com.winlator.cmod.winhandler.WinHandler
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.util.Locale

/**
 * Virtual CD-ROM drives for disc-based installers and games (e.g. Ever17's or School Days' multi-CD installers).
 *
 * Android cannot mount an image without root, so a disc image (.iso, or raw .bin/.img/.mdf) is unpacked once into
 * `files/discs/<id>/` (see [IsoImage]) with `.windows-label`/`.windows-serial` files, which Wine's mountmgr reads as
 * the volume label and serial of a CD drive. Every mounted disc gets its own drive (free letters from E:) of type
 * `cdrom` (`HKLM\Software\Wine\Drives`), so a two-disc installer finds disc 2 in F: without swapping.
 *
 * A drive never changes while Wine runs: swapping the disc of a defined drive makes mountmgr delete and recreate its
 * device (`IoDeleteDevice`), which crashed Wine while an installer had the drive open. Mounting while Wine runs only
 * defines a new letter (`C:\vnprobe\vndisc.exe`, `IOCTL_MOUNTMGR_DEFINE_UNIX_DRIVE`); unmounting takes effect at
 * the next start.
 */
object VirtualDiscs {
    private const val TAG = "VirtualDiscs"
    private const val EXTRA_DRIVES = "vnDiscs"
    private const val EXTRA_OLD_ENABLED = "vnDiscDrive"
    private const val EXTRA_OLD_INSERTED = "vnDisc"
    const val HELPER = "C:\\vnprobe\\vndisc.exe"
    /** First line of the request file; a vndisc.exe that reads request files contains this string. */
    const val REQUEST_MARKER = "vndisc-request-v2"

    class Disc(val id: String, val name: String, val label: String, val bytes: Long, val dir: File)

    /** Status of the running import, or null. */
    var status by mutableStateOf<String?>(null)
        private set
    /** Import progress 0..1, or -1 when not importing. */
    var progress by mutableFloatStateOf(-1f)
        private set
    /** Bumped when the disc list or a mounted disc changes. */
    var revision by mutableIntStateOf(0)
        private set
    @Volatile private var cancelRequested = false
    @Volatile private var importing = false
    /** Letters defined in the running Wine session (per container), kept until the next start. */
    private val sessionLetters = HashMap<Int, MutableSet<Char>>()

    fun root(context: Context): File = File(context.filesDir, "discs")
    private fun emptyDir(context: Context): File = File(root(context), ".empty").apply { mkdirs() }

    fun list(context: Context): List<Disc> {
        cleanStaleImports(context)
        return root(context).listFiles { f -> f.isDirectory && !f.name.startsWith(".") && !f.name.endsWith(".part") }
            ?.mapNotNull { dir ->
                try {
                    val info = JSONObject(File(dir, "info.json").readText())
                    Disc(dir.name, info.optString("name", dir.name), info.optString("label"), info.optLong("bytes"), File(dir, "disc"))
                } catch (e: Exception) { null }
            }?.sortedBy { it.name.lowercase(Locale.ROOT) } ?: emptyList()
    }

    /** Mounted discs: drive letter -> disc id, in letter order. */
    fun mounted(container: Container): Map<Char, String> {
        val value = container.getExtra(EXTRA_DRIVES)
        val map = sortedMapOf<Char, String>()
        if (value.isNotEmpty()) {
            for (item in value.split(',')) {
                val letter = item.substringBefore(':', "").singleOrNull() ?: continue
                val id = item.substringAfter(':', "")
                if (letter in 'e'..'y' && id.isNotEmpty()) map[letter] = id
            }
        } else if (container.getExtra(EXTRA_OLD_ENABLED) == "1" && container.getExtra(EXTRA_OLD_INSERTED).isNotEmpty()) {
            firstFree(container, emptySet())?.let { map[it] = container.getExtra(EXTRA_OLD_INSERTED) }
        }
        return moveOffTakenLetters(map, containerLetters(container))
    }

    /** A container drive added later at a disc's letter would hide the disc: give the disc another letter. */
    internal fun moveOffTakenLetters(map: Map<Char, String>, taken: Set<Char>): Map<Char, String> {
        val out = sortedMapOf<Char, String>()
        map.filterKeys { it !in taken }.forEach { out[it.key] = it.value }
        for ((letter, id) in map) {
            if (letter !in taken) continue
            val free = ('e'..'y').firstOrNull { it !in taken && it !in map.keys && it !in out.keys } ?: continue
            out[free] = id
        }
        return out
    }

    private fun serialize(map: Map<Char, String>) = map.entries.joinToString(",") { "${it.key}:${it.value}" }

    private fun store(container: Container, map: Map<Char, String>) {
        container.putExtra(EXTRA_DRIVES, serialize(map))
        container.putExtra(EXTRA_OLD_ENABLED, null)
        container.putExtra(EXTRA_OLD_INSERTED, null)
        container.saveData()
    }

    private fun containerLetters(container: Container): Set<Char> =
        container.drivesIterator().map { it[0].lowercase(Locale.ENGLISH).first() }.toSet()

    private fun firstFree(container: Container, taken: Set<Char>): Char? {
        val used = containerLetters(container)
        return ('e'..'y').firstOrNull { it !in used && it !in taken }
    }

    private fun linkFile(container: Container, letter: Char): File = File(container.rootDir, ".wine/dosdevices/$letter:")

    private fun discDir(context: Context, id: String): File? =
        if (id.isEmpty()) null else File(root(context), "$id/disc").takeIf { it.isDirectory }

    /** Called before Wine starts (after the dosdevices links are rebuilt): one CD-ROM drive per mounted disc. */
    @JvmStatic
    fun prepare(context: Context, container: Container) {
        synchronized(sessionLetters) { sessionLetters.remove(container.id) }
        cleanStaleImports(context)
        try {
            val map = mounted(container).filterValues { discDir(context, it) != null }
            val own = containerLetters(container)
            WineRegistryEditor(File(container.rootDir, ".wine/system.reg")).use { reg ->
                reg.setCreateKeyIfNotExist(true)
                for (letter in 'e'..'y') {
                    val id = map[letter]
                    if (id != null && letter !in own) {
                        FileUtils.symlink(discDir(context, id)!!.absolutePath, linkFile(container, letter).absolutePath)
                        reg.setStringValue("Software\\Wine\\Drives", "$letter:", "cdrom")
                    } else if (letter !in own && reg.getStringValue("Software\\Wine\\Drives", "$letter:") == "cdrom") {
                        reg.removeValue("Software\\Wine\\Drives", "$letter:")
                    }
                }
            }
            if (serialize(map) != container.getExtra(EXTRA_DRIVES) || container.getExtra(EXTRA_OLD_ENABLED).isNotEmpty())
                store(container, map)
            synchronized(sessionLetters) { sessionLetters[container.id] = map.keys.toMutableSet() }
        } catch (e: Exception) {
            Log.w(TAG, "Could not prepare the disc drives", e)
        }
    }

    /**
     * Mounts [discId] in a new drive of [container]; while Wine runs, [winHandler] runs the helper that defines the
     * drive. Returns a message for the user.
     */
    fun mount(context: Context, container: Container, discId: String, winHandler: WinHandler?): String {
        val dir = discDir(context, discId) ?: return "Disc not found"
        val map = mounted(container).toMutableMap()
        map.entries.firstOrNull { it.value == discId }?.let { return "Already in ${it.key.uppercaseChar()}:" }
        val reserved = synchronized(sessionLetters) { sessionLetters[container.id]?.toSet() } ?: emptySet()
        val letter = firstFree(container, map.keys + reserved) ?: return "No free drive letter"
        map[letter] = discId
        store(container, map)
        revision++
        val drive = letter.uppercaseChar()
        if (winHandler == null) return "Disc mounted in $drive:"
        synchronized(sessionLetters) { sessionLetters.getOrPut(container.id) { mutableSetOf() }.add(letter) }
        val later = context.getString(R.string.vn_guest_disc_next_start, "$drive:")
        val helper = File(container.rootDir, ".wine/drive_c/vnprobe/vndisc.exe")
        if (!supportsRequestFile(helper)) return later
        // The path goes through a file: a winhandler command is limited to a few dozen bytes.
        try {
            File(helper.parentFile, "vndisc-$letter.txt").writeText("$REQUEST_MARKER\n${dir.absolutePath}\n")
        } catch (e: IOException) {
            Log.w(TAG, "Could not write the mount request", e)
            return later
        }
        FileUtils.symlink(dir.absolutePath, linkFile(container, letter).absolutePath)
        return if (winHandler.exec("\"$HELPER\" $letter")) "Disc mounted in $drive:" else later
    }

    /** An older vndisc.exe only takes the path as an argument and would ignore the request silently. */
    internal fun supportsRequestFile(helper: File): Boolean =
        helper.isFile && helper.length() < 4L * 1024 * 1024 &&
            String(helper.readBytes(), Charsets.ISO_8859_1).contains(REQUEST_MARKER)

    private val cleanupLock = Any()

    /** Removes the unpacked parts of imports that were killed (the app died); they can take gigabytes. */
    fun cleanStaleImports(context: Context) {
        if (importing) return
        val parts = root(context).listFiles { f -> f.isDirectory && f.name.endsWith(".part") } ?: return
        if (parts.isEmpty()) return
        Thread({
            synchronized(cleanupLock) { if (!importing) parts.forEach { FileUtils.delete(it) } }
        }, "vn-disc-cleanup").start()
    }

    /**
     * Puts [discId] into the existing drive [letter] (disc swap, e.g. "Please insert Disk 2" in the same drive). Only
     * the drive's link changes: Wine resolves it on every file open, so the installer sees the new files at once. The
     * drive is not redefined in mountmgr (that deletes its device and crashed Wine), so the volume label/serial stay
     * those of the previous disc until the next start.
     */
    fun swap(context: Context, container: Container, letter: Char, discId: String, running: Boolean): String {
        val dir = discDir(context, discId) ?: return "Disc not found"
        val map = mounted(container).toMutableMap()
        if (letter !in map) return "No drive ${letter.uppercaseChar()}:"
        map.entries.removeAll { it.value == discId && it.key != letter }
        map[letter] = discId
        store(container, map)
        FileUtils.symlink(dir.absolutePath, linkFile(container, letter).absolutePath)
        revision++
        val drive = letter.uppercaseChar()
        return if (running) "Disc in $drive: swapped. Press OK/Retry in the installer (the volume label updates at the next start)."
            else "Disc in $drive: swapped"
    }

    /** Unmounts [discId]; the drive disappears at the next start (changing a defined drive can crash Wine). */
    fun unmount(container: Container, discId: String, running: Boolean): String {
        val map = mounted(container).toMutableMap()
        val letter = map.entries.firstOrNull { it.value == discId }?.key ?: return ""
        map.remove(letter)
        store(container, map)
        revision++
        val drive = letter.uppercaseChar()
        return if (running) "$drive: is removed when the game is restarted" else "$drive: removed"
    }

    fun delete(context: Context, container: Container?, disc: Disc) {
        if (container != null) unmount(container, disc.id, false)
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
                val picked = displayName(app, uri) ?: "disc"
                // Music tracks are described in the .cue/.ccd/.mds file next to the image, which only a file path reaches.
                val local = localFile(app, uri)
                val tracks = local?.let { CdTracks.find(it) } ?: emptyList()
                var name = picked
                var source = uri
                if (CdTracks.isSheet(picked)) {
                    val image = tracks.firstOrNull { !it.audio }?.file ?: throw IOException(app.getString(R.string.vn_guest_disc_pick_image, picked))
                    name = local?.name ?: picked
                    source = Uri.fromFile(image)
                }
                app.contentResolver.openFileDescriptor(source, "r").use { pfd ->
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
                        val dataBytes = iso.entries().filter { !it.directory }.sumOf { it.size }
                        val bytes = dataBytes + CdTracks.audioBytes(tracks)
                        root(app).mkdirs()
                        if (root(app).usableSpace < bytes + 64L * 1024 * 1024)
                            throw IllegalStateException("Not enough free space: ${bytes / (1024 * 1024)} MB needed")
                        synchronized(cleanupLock) { part = File(root(app), "$id.part").also { FileUtils.delete(it) } }
                        val disc = File(part, "disc")
                        iso.extract(disc, { cancelRequested }) { doneBytes, _ -> unpacked(name, doneBytes, bytes) }
                        val music = CdTracks.write(tracks, disc, { cancelRequested }) { unpacked(name, dataBytes + it, bytes) }
                        File(disc, ".windows-label").writeText(iso.label + "\n")
                        File(disc, ".windows-serial").writeText(String.format(Locale.ROOT, "%08x\n", iso.serial))
                        File(part, "info.json").writeText(JSONObject()
                            .put("name", name).put("label", iso.label).put("bytes", bytes).toString())
                        FileUtils.delete(dir)
                        if (!part!!.renameTo(dir)) throw IllegalStateException("Cannot store the disc")
                        part = null
                        result = Disc(id, name, iso.label, bytes, File(dir, "disc"))
                        status = "Added $name (${iso.label.ifEmpty { "no label" }})" +
                            if (music > 0) app.getString(R.string.vn_guest_disc_music, music) else ""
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

    private fun unpacked(name: String, done: Long, total: Long) {
        progress = if (total > 0) done.toFloat() / total else 1f
        status = "Unpacking $name: ${done / (1024 * 1024)} / ${total / (1024 * 1024)} MB"
    }

    /** The file behind a picked document, when the app may read its folder. */
    private fun localFile(context: Context, uri: Uri): File? {
        val path = when {
            uri.scheme == "file" -> uri.path
            !DocumentsContract.isDocumentUri(context, uri) -> null
            else -> {
                val id = DocumentsContract.getDocumentId(uri)
                val rest = id.substringAfter(':', "")
                when (val volume = id.substringBefore(':')) {
                    "raw" -> rest
                    "primary" -> File(Environment.getExternalStorageDirectory(), rest).path
                    else -> "/storage/$volume/$rest"
                }
            }
        }
        return path?.let { File(it) }?.takeIf { it.isFile && it.canRead() }
    }

    private fun displayName(context: Context, uri: Uri): String? =
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
        } catch (e: Exception) { null } ?: uri.lastPathSegment?.substringAfterLast('/')
}
