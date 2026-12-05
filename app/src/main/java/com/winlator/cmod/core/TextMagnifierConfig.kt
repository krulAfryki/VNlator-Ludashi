package com.winlator.cmod.core

import android.content.Context
import android.graphics.RectF
import com.winlator.cmod.container.Shortcut
import org.json.JSONArray
import org.json.JSONObject

/**
 * Per-game settings of the text magnifier, which finds the game's text on screen (see [TextDetector]) and draws only
 * the text larger, leaving the picture behind it as it is.
 *
 * Stored as JSON in the shortcut extra [EXTRA]; games started without a shortcut use one app-wide copy.
 */
class TextMagnifierConfig {
    /** AUTO: dialogue only (text that appears or changes). ALWAYS: every line that looks like text. */
    enum class Mode { AUTO, ALWAYS, OFF }

    class Region(
        /** Position as fractions of the game view (0..1). */
        val rect: RectF,
        /** true: never look for text here (menus, buttons); false: look for text only in such areas. */
        var ignore: Boolean
    )

    /** Optional search / ignore areas. Without search areas the whole screen is searched. */
    val regions = ArrayList<Region>()
    var mode = Mode.OFF
    /** Largest magnification; less is used when the enlarged text would not fit. */
    var maxZoom = 2f
    /** 1 (strict: fewer false hits) .. 10 (loose: finds faint or short text). */
    var sensitivity = 5
    /** Where dialogue was seen (learned, see TextDetector.Tracker): left, top, height per slot as fractions. */
    var slots = FloatArray(0)

    val isEnabled: Boolean get() = mode != Mode.OFF

    fun toParams(): TextDetector.Params = TextDetector.Params().also { params ->
        params.looseness = sensitivity
        params.areas = flatten(regions.filter { !it.ignore })
        params.ignore = flatten(regions.filter { it.ignore })
    }

    private fun flatten(list: List<Region>) = FloatArray(list.size * 4).also { out ->
        list.forEachIndexed { i, r -> out[i * 4] = r.rect.left; out[i * 4 + 1] = r.rect.top; out[i * 4 + 2] = r.rect.right; out[i * 4 + 3] = r.rect.bottom }
    }

    fun toJson(): String = JSONObject().apply {
        put("version", 2)
        put("mode", mode.name)
        put("maxZoom", maxZoom.toDouble())
        put("sensitivity", sensitivity)
        put("regions", JSONArray().apply {
            regions.forEach { region ->
                put(JSONObject().apply {
                    put("rect", JSONArray(listOf(region.rect.left, region.rect.top, region.rect.right, region.rect.bottom).map { it.toDouble() }))
                    put("ignore", region.ignore)
                })
            }
        })
        put("slots", JSONArray(slots.map { it.toDouble() }))
    }.toString()

    companion object {
        const val EXTRA = "vnTextMagnifier"
        const val MAX_REGIONS = 6
        private const val PREFS = "vn_text_magnifier"

        @JvmStatic
        fun parse(json: String?): TextMagnifierConfig {
            val config = TextMagnifierConfig()
            if (json.isNullOrBlank()) return config
            runCatching {
                val data = JSONObject(json)
                val version = data.optInt("version", 1)
                config.mode = runCatching { Mode.valueOf(data.optString("mode", "AUTO")) }.getOrDefault(Mode.AUTO)
                // Version 1 enlarged the whole box ("always" meant: without checking the box is shown); dialogue-only
                // is the closest match now.
                if (version < 2 && config.mode == Mode.ALWAYS) config.mode = Mode.AUTO
                config.maxZoom = data.optDouble("maxZoom", 2.0).toFloat().coerceIn(1.2f, 4f)
                config.sensitivity = data.optInt("sensitivity", 5).coerceIn(1, 10)
                val list = data.optJSONArray("regions") ?: JSONArray()
                for (i in 0 until minOf(list.length(), MAX_REGIONS)) {
                    val item = list.optJSONObject(i) ?: continue
                    val r = item.optJSONArray("rect") ?: continue
                    if (r.length() != 4) continue
                    val rect = RectF(r.getDouble(0).toFloat(), r.getDouble(1).toFloat(), r.getDouble(2).toFloat(), r.getDouble(3).toFloat())
                    if (rect.width() <= 0.01f || rect.height() <= 0.01f) continue
                    // Version 1 regions were text boxes: they become search areas.
                    config.regions.add(Region(rect, item.optBoolean("ignore", false)))
                }
                data.optJSONArray("slots")?.let { array -> config.slots = FloatArray(array.length()) { array.getDouble(it).toFloat() } }
            }
            return config
        }

        @JvmStatic
        fun load(context: Context, shortcut: Shortcut?): TextMagnifierConfig =
            parse(if (shortcut != null) shortcut.getExtra(EXTRA) else prefs(context).getString(EXTRA, null))

        @JvmStatic
        fun save(context: Context, shortcut: Shortcut?, config: TextMagnifierConfig) {
            val json = config.toJson()
            if (shortcut != null) {
                shortcut.putExtra(EXTRA, json)
                shortcut.saveData()
            } else {
                prefs(context).edit().putString(EXTRA, json).apply()
            }
        }

        private fun prefs(context: Context) = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }
}
