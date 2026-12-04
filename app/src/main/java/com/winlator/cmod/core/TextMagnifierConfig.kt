package com.winlator.cmod.core

import android.content.Context
import android.graphics.RectF
import com.winlator.cmod.container.Shortcut
import org.json.JSONArray
import org.json.JSONObject

/**
 * Per-game settings of the text box magnifier: the text box regions the player marked and, for each, a snapshot of
 * what the region looks like while the text box is shown (used to show the magnifier only while the box is there).
 *
 * Stored as JSON in the shortcut extra [EXTRA]; games started without a shortcut use one app-wide copy.
 */
class TextMagnifierConfig {
    enum class Mode { AUTO, ALWAYS, OFF }

    class Region(
        /** Position as fractions of the game view (0..1). */
        val rect: RectF,
        /** Signature of the region with the text box visible (see TextMagnifierSignature). */
        var reference: FloatArray?
    )

    val regions = ArrayList<Region>()
    var mode = Mode.AUTO
    /** Largest magnification; the strip is never wider than the screen. */
    var maxZoom = 3f
    /** 1 (strict) .. 10 (loose): how different from the snapshot the region may look and still count as "box shown". */
    var sensitivity = 5

    val isUsable: Boolean get() = mode != Mode.OFF && regions.isNotEmpty()

    fun toJson(): String = JSONObject().apply {
        put("mode", mode.name)
        put("maxZoom", maxZoom.toDouble())
        put("sensitivity", sensitivity)
        put("regions", JSONArray().apply {
            regions.forEach { region ->
                put(JSONObject().apply {
                    put("rect", JSONArray(listOf(region.rect.left, region.rect.top, region.rect.right, region.rect.bottom).map { it.toDouble() }))
                    region.reference?.let { ref -> put("reference", JSONArray(ref.map { it.toDouble() })) }
                })
            }
        })
    }.toString()

    companion object {
        const val EXTRA = "vnTextMagnifier"
        const val MAX_REGIONS = 3
        private const val PREFS = "vn_text_magnifier"

        @JvmStatic
        fun parse(json: String?): TextMagnifierConfig {
            val config = TextMagnifierConfig()
            if (json.isNullOrBlank()) return config
            runCatching {
                val data = JSONObject(json)
                config.mode = runCatching { Mode.valueOf(data.optString("mode", "AUTO")) }.getOrDefault(Mode.AUTO)
                config.maxZoom = data.optDouble("maxZoom", 3.0).toFloat().coerceIn(1.2f, 4f)
                config.sensitivity = data.optInt("sensitivity", 5).coerceIn(1, 10)
                val list = data.optJSONArray("regions") ?: JSONArray()
                for (i in 0 until minOf(list.length(), MAX_REGIONS)) {
                    val item = list.optJSONObject(i) ?: continue
                    val r = item.optJSONArray("rect") ?: continue
                    if (r.length() != 4) continue
                    val rect = RectF(r.getDouble(0).toFloat(), r.getDouble(1).toFloat(), r.getDouble(2).toFloat(), r.getDouble(3).toFloat())
                    if (rect.width() <= 0.01f || rect.height() <= 0.01f) continue
                    val ref = item.optJSONArray("reference")?.let { array -> FloatArray(array.length()) { array.getDouble(it).toFloat() } }
                    config.regions.add(Region(rect, ref?.takeIf { it.size == TextMagnifierSignature.SIZE }))
                }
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
