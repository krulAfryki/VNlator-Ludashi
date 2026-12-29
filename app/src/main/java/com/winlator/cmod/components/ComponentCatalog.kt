package com.winlator.cmod.components

import com.winlator.cmod.components.ComponentDownloads as Downloader
import org.json.JSONArray
import org.json.JSONObject

/** One install step from a Bottles-format dependency manifest (action + its raw fields). */
class ComponentStep(val action: String, val obj: JSONObject) {
    fun str(key: String, def: String = ""): String = obj.optString(key, def)
    fun bundle(): JSONArray? = obj.optJSONArray("bundle")
}

data class Component(
    val name: String,
    val description: String,
    val provider: String,
    val status: String,            // ready | needs-upstream | pending-manual
    val dependencies: List<String>,
    val steps: List<ComponentStep>,
    /** A recording of what the component's own installer leaves in a prefix (component-snapshots release), or "". */
    val snapshot: String = "",
) {
    val ready: Boolean get() = status == "ready"
}


object ComponentCatalog {
    const val URL = "https://raw.githubusercontent.com/Other-backup/winlator-imagefs-v2/ludashi-components/components.json"

    /** The last catalog [load] read, by name: what an install looks dependencies up in. */
    @Volatile
    var byName: Map<String, Component> = emptyMap()
        private set

    fun load(): List<Component> {
        val json = Downloader.downloadString(URL) ?: return emptyList()
        val arr = JSONObject(json).optJSONArray("components") ?: return emptyList()
        val out = ArrayList<Component>(arr.length())
        for (i in 0 until arr.length()) {
            val c = arr.getJSONObject(i)
            val stepsArr = c.optJSONArray("steps") ?: JSONArray()
            val steps = ArrayList<ComponentStep>(stepsArr.length())
            for (j in 0 until stepsArr.length()) {
                val s = stepsArr.getJSONObject(j)
                steps.add(ComponentStep(s.optString("action", ""), s))
            }
            val deps = ArrayList<String>()
            c.optJSONArray("dependencies")?.let { d -> for (k in 0 until d.length()) deps.add(d.optString(k)) }
            out.add(
                Component(
                    name = c.optString("name"),
                    description = c.optString("description"),
                    provider = c.optString("provider"),
                    status = c.optString("status", "ready"),
                    dependencies = deps,
                    steps = steps,
                    snapshot = c.optString("snapshot", ""),
                )
            )
        }
        val fixed = withFixes(out)
        if (fixed.isNotEmpty()) byName = fixed.associateBy { it.name }
        return fixed
    }

    /**
     * The catalog's "mfc42" holds only the Unicode mfc42u.dll; games import mfc42.dll. The archive of
     * "vcredist6" holds both, but that component also replaces Wine's msvcrt and oleaut32. So "mfc42"
     * takes just the two MFC DLLs from that archive.
     */
    fun withFixes(list: List<Component>): List<Component> {
        val archive = list.firstOrNull { it.name == "vcredist6" && it.ready }
            ?.steps?.firstOrNull { it.action == "archive_extract" } ?: return list
        val dlls = listOf("mfc42", "mfc42u")
        fun step(action: String, vararg fields: Pair<String, String>) =
            ComponentStep(action, JSONObject(mapOf("action" to action, *fields)))
        return list.map { c ->
            if (c.name != "mfc42" || c.steps.any { it.str("file_name").equals("mfc42.dll", ignoreCase = true) }) c
            else c.copy(steps = listOf(archive) +
                dlls.map { step("copy_dll", "file_name" to "$it.dll", "dest" to "win32") } +
                dlls.map { step("override_dll", "dll" to it, "type" to "native,builtin") })
        }
    }
}
