package com.winlator.cmod.core

import java.io.File

/**
 * Documents a game opens (a "manual" or "web page" button) that Wine cannot show: PDF, HTML and pictures. They are
 * associated with vnopen.exe (tools/vnprobe/vnopen), which sends the Windows path to [WineRequestHandler]; this
 * maps it to the Android file. A guest program can only name files inside the container's drives.
 */
object GuestFiles {
    enum class Kind { PAGE, PDF }

    private const val PROG_ID = "VNlator.Document"
    private const val COMMAND = "\"C:\\vnprobe\\vnopen.exe\" \"%1\""
    private val PAGES = setOf("htm", "html", "jpg", "jpeg", "png", "bmp", "gif")
    private val EXTENSIONS = PAGES + "pdf"

    fun kind(file: File): Kind? = when (file.extension.lowercase()) {
        "pdf" -> Kind.PDF
        in PAGES -> Kind.PAGE
        else -> null
    }

    /** The container's drives from dosdevices. Z: is left out: it is the whole system image, not the user's files. */
    fun drives(dosDevices: File): Map<Char, File> =
        (dosDevices.listFiles() ?: emptyArray())
            .filter { it.name.length == 2 && it.name[1] == ':' && it.name[0].lowercaseChar() in 'a'..'y' }
            .associate { it.name[0].lowercaseChar() to it }

    /** True when [file] (links resolved) is below one of the drive folders. */
    fun isInside(file: File, drives: Collection<File>): Boolean {
        val path = file.canonicalPath
        return drives.any { drive ->
            val root = drive.canonicalPath
            root != File.separator && path.startsWith(root + File.separator)
        }
    }

    /**
     * The existing file of a full Windows path ("D:\Game\manual.pdf"), matched without regard to case like Windows
     * does, or null: not a document we show, no such file, or outside the drives.
     */
    fun resolve(windowsPath: String, drives: Map<Char, File>): File? {
        if (windowsPath.length < 4 || windowsPath[1] != ':' || windowsPath[2] != '\\') return null
        var file = drives[windowsPath[0].lowercaseChar()] ?: return null
        for (name in windowsPath.substring(3).split('\\', '/')) {
            if (name.isEmpty()) continue
            if (name == "." || name == "..") return null
            val exact = File(file, name)
            file = if (exact.exists()) exact
            else file.listFiles()?.firstOrNull { it.name.equals(name, ignoreCase = true) } ?: return null
        }
        if (!file.isFile || kind(file) == null) return null
        // The check is on the link target: a link below a drive may point anywhere.
        return file.canonicalFile.takeIf { isInside(it, drives.values) && kind(it) != null }
    }

    /**
     * Makes vnopen.exe the program for the document types, once it is installed in the prefix. [wineDir] is the
     * prefix (".wine").
     */
    fun register(wineDir: File) {
        if (!File(wineDir, "drive_c/vnprobe/vnopen.exe").isFile) return
        val registry = File(wineDir, "system.reg")
        if (!registry.isFile) return
        WineRegistryEditor(registry).use { editor ->
            editor.setCreateKeyIfNotExist(true)
            val command = "Software\\Classes\\$PROG_ID\\shell\\open\\command"
            if (editor.getStringValue(command, null) != COMMAND) editor.setStringValue(command, null, COMMAND)
            for (extension in EXTENSIONS) {
                val key = "Software\\Classes\\.$extension"
                if (editor.getStringValue(key, null) != PROG_ID) editor.setStringValue(key, null, PROG_ID)
            }
        }
    }
}
