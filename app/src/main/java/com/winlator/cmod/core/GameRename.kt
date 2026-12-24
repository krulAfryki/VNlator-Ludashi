package com.winlator.cmod.core

import android.content.Context
import android.content.SharedPreferences
import com.winlator.cmod.container.ContainerManager
import com.winlator.cmod.container.Shortcut
import java.io.File

/** Play time, reading history and save backups are stored under the game's name: renaming a game takes them along. */
object GameRename {
    private val STATS = listOf("_playtime", "_play_count")

    /** Where the backups of [shortcut] are now. Call before the shortcut file is renamed. */
    fun saveFolders(shortcut: Shortcut): List<File> = listOf(GameSaveManager.getGameDir(shortcut), GameSaveManager.defaultGameDir(shortcut))

    /** Call after the file of [before] (still holding the old name) became [renamed]. */
    fun move(context: Context, before: Shortcut, oldFolders: List<File>, renamed: File) {
        val after = Shortcut(before.container, renamed)
        // Another game with the old name keeps the shared statistics.
        val shared = runCatching { ContainerManager(context).loadShortcuts().any { it.name == before.name } }.getOrDefault(true)
        if (!shared) {
            moveStats(
                context.getSharedPreferences("playtime_stats", Context.MODE_PRIVATE),
                context.getSharedPreferences(com.winlator.cmod.reading.ReadingStats.PREFS, Context.MODE_PRIVATE),
                before.name, after.name
            )
        }
        oldFolders.zip(saveFolders(after)).forEach { (from, to) -> moveFolder(from, to, renamed) }
    }

    /** Moves the statistics of [old] to [new], adding to what [new] already has. */
    fun moveStats(playtime: SharedPreferences, reading: SharedPreferences, old: String, new: String) {
        val edit = playtime.edit()
        for (suffix in STATS) {
            val value = playtime.all[old + suffix] ?: continue
            when (value) {
                is Long -> edit.putLong(new + suffix, value + playtime.getLong(new + suffix, 0L))
                is Int -> edit.putInt(new + suffix, value + playtime.getInt(new + suffix, 0))
                else -> continue
            }
            edit.remove(old + suffix)
        }
        edit.apply()
        val days = reading.edit()
        for ((key, value) in reading.all) {
            val parts = key.split('|', limit = 3)
            if (value !is Long || parts.size < 3 || parts[2] != old) continue
            val target = "${parts[0]}|${parts[1]}|$new"
            days.putLong(target, value + reading.getLong(target, 0L)).remove(key)
        }
        days.apply()
    }

    /** Never replaces a folder that exists. */
    fun moveFolder(from: File, to: File, shortcutFile: File) {
        if (from == to || !from.isDirectory || to.exists() || !from.renameTo(to)) return
        val owner = File(to, ".owner")
        if (owner.isFile) FileUtils.writeString(owner, shortcutFile.absolutePath)
    }
}
