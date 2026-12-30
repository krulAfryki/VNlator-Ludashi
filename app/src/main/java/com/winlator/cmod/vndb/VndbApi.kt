package com.winlator.cmod.vndb

import com.winlator.cmod.core.NameGuess
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.concurrent.TimeUnit

/** One VNDB tag attached to a visual novel. */
data class VndbTag(val id: String, val name: String, val rating: Double, val spoiler: Int, val category: String)

/** A visual novel as returned by the VNDB "Kana" API. Everything but id/title may be missing. */
data class VndbVn(
    val id: String,
    val title: String,
    val altTitle: String? = null,
    val originalLanguage: String? = null,
    val devStatus: Int = 2,
    val released: String? = null,
    val languages: List<String> = emptyList(),
    val platforms: List<String> = emptyList(),
    val imageUrl: String? = null,
    val thumbnailUrl: String? = null,
    val imageSexual: Double = 0.0,
    val imageViolence: Double = 0.0,
    val length: Int? = null,
    val lengthMinutes: Int? = null,
    val rating: Double? = null,
    val voteCount: Int = 0,
    val description: String? = null,
    val developers: List<String> = emptyList(),
    val tags: List<VndbTag> = emptyList(),
    val aliases: List<String> = emptyList(),
    val officialTitles: List<String> = emptyList()
) {
    /** Every name the entry is known by. */
    val names: List<String> get() = titles + aliases

    private val titles: List<String> get() = listOfNotNull(title, altTitle) + officialTitles

    /** The title in the language the game was searched in with [queries] ("If My Heart Had Wings"), else the main one. */
    fun titleFor(queries: List<String>): String =
        queries.firstNotNullOfOrNull { query -> titles.firstOrNull { NameGuess.strong(query, listOf(it)) } } ?: title

    /** The cover is flagged sexual/violent by the VNDB image voters (averages on a 0..2 scale). */
    val coverIsExplicit: Boolean get() = imageSexual >= 0.5 || imageViolence >= 0.5
}

/** A label on a user's list (Playing, Finished, ...). Ids 1..6 are the built-in labels. */
data class VndbLabel(val id: Int, val label: String)

/** One row of the logged-in user's list. */
data class VndbListEntry(
    val vn: VndbVn,
    val vote: Int?,
    val labels: List<VndbLabel>,
    val started: String?,
    val finished: String?,
    val notes: String?,
    val lastModified: Long
)

data class VndbPage<T>(val items: List<T>, val more: Boolean)

data class VndbUser(val id: String, val username: String, val canReadList: Boolean, val canWriteList: Boolean)

/** All the filters the vndb.org search page offers that the API exposes for visual novels. */
data class VndbFilters(
    val query: String = "",
    val languages: Set<String> = emptySet(),
    val originalLanguages: Set<String> = emptySet(),
    val platforms: Set<String> = emptySet(),
    val lengths: Set<Int> = emptySet(),
    val devStatuses: Set<Int> = emptySet(),
    val releasedFrom: String = "",
    val releasedTo: String = "",
    val minRating: Int? = null,
    val minVotes: Int? = null,
    val tags: List<VndbTag> = emptyList(),
    val excludedTags: List<VndbTag> = emptyList(),
    val hasScreenshot: Boolean = false,
    val hasReview: Boolean = false,
    val hasAnime: Boolean = false,
    val sort: String = "",
    val descending: Boolean = true
) {
    val isDefault: Boolean get() = this == VndbFilters()

    val effectiveSort: String get() = when {
        sort.isNotEmpty() -> sort
        query.isNotBlank() -> "searchrank"
        else -> "popularity"
    }
    // Without an explicit sort: best match first when searching, most popular first otherwise.
    val effectiveReverse: Boolean get() = if (sort.isEmpty()) query.isBlank() else descending
}

class VndbException(message: String, val code: Int = 0) : IOException(message)

object VndbApi {
    private const val BASE = "https://api.vndb.org/kana"
    private val JSON = "application/json; charset=utf-8".toMediaType()

    /** VN fields used for search results, the detail sheet and covers. */
    const val VN_FIELDS = "id,title,alttitle,olang,devstatus,released,languages,platforms," +
        "image.url,image.thumbnail,image.sexual,image.violence,length,length_minutes," +
        "rating,votecount,description,developers.name,tags.name,tags.rating,tags.spoiler,tags.category,aliases,titles.title,titles.latin"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    private fun builder(path: String, token: String?): Request.Builder = Request.Builder()
        .url("$BASE$path")
        .header("User-Agent", "Winlator-Ludashi-VN")
        .apply { if (!token.isNullOrBlank()) header("Authorization", "Token $token") }

    private fun execute(request: Request): String {
        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val message = when (response.code) {
                    401 -> "Invalid or expired VNDB token"
                    403 -> "This VNDB token lacks the permission for that action"
                    404 -> "Not found on VNDB"
                    429 -> "VNDB rate limit reached, try again in a moment"
                    else -> body.trim().ifEmpty { "VNDB error ${response.code}" }.take(200)
                }
                throw VndbException(message, response.code)
            }
            return body
        }
    }

    private fun post(path: String, body: JSONObject, token: String? = null): JSONObject =
        JSONObject(execute(builder(path, token).post(body.toString().toRequestBody(JSON)).build()))

    private fun get(path: String, token: String? = null): JSONObject =
        JSONObject(execute(builder(path, token).get().build()))

    // ---------------------------------------------------------------- login

    /** Checks a token typed in by the user; the account is whatever the token belongs to. */
    fun authenticate(token: String): VndbUser {
        val json = get("/authinfo", token.trim())
        val permissions = json.optJSONArray("permissions")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        return VndbUser(
            id = json.getString("id"),
            username = json.optString("username"),
            canReadList = "listread" in permissions,
            canWriteList = "listwrite" in permissions
        )
    }

    // --------------------------------------------------------------- search

    /** Builds the Kana filter expression for [filters]; null when no filter is set. */
    fun buildFilter(filters: VndbFilters): JSONArray? {
        val parts = ArrayList<Any>()
        fun cmp(field: String, op: String, value: Any) = JSONArray().put(field).put(op).put(value)
        // Several values of one field are alternatives ("or"), different fields all must match.
        fun anyOf(field: String, values: Collection<Any>) {
            when (values.size) {
                0 -> {}
                1 -> parts.add(cmp(field, "=", values.first()))
                else -> parts.add(JSONArray().put("or").also { or -> values.forEach { or.put(cmp(field, "=", it)) } })
            }
        }
        if (filters.query.isNotBlank()) parts.add(cmp("search", "=", filters.query.trim()))
        anyOf("lang", filters.languages)
        anyOf("olang", filters.originalLanguages)
        anyOf("platform", filters.platforms)
        anyOf("length", filters.lengths)
        anyOf("devstatus", filters.devStatuses)
        normalizeDate(filters.releasedFrom)?.let { parts.add(cmp("released", ">=", it)) }
        normalizeDate(filters.releasedTo)?.let { parts.add(cmp("released", "<=", it)) }
        filters.minRating?.let { parts.add(cmp("rating", ">=", it * 10)) }
        filters.minVotes?.let { parts.add(cmp("votecount", ">=", it)) }
        // A tag filter must match every selected tag (like the website), spoiler-free tags only.
        filters.tags.forEach { parts.add(cmp("tag", "=", it.id)) }
        filters.excludedTags.forEach { parts.add(cmp("tag", "!=", it.id)) }
        if (filters.hasScreenshot) parts.add(cmp("has_screenshot", "=", 1))
        if (filters.hasReview) parts.add(cmp("has_review", "=", 1))
        if (filters.hasAnime) parts.add(cmp("has_anime", "=", 1))
        return when (parts.size) {
            0 -> null
            1 -> parts[0] as JSONArray
            else -> JSONArray().put("and").also { and -> parts.forEach { and.put(it) } }
        }
    }

    /** vndb accepts "2021", "2021-04" and "2021-04-30". Anything else is ignored. */
    private fun normalizeDate(raw: String): String? {
        val value = raw.trim()
        return value.takeIf { Regex("""\d{4}(-\d{2}(-\d{2})?)?""").matches(it) }
    }

    fun search(filters: VndbFilters, page: Int, token: String? = null, pageSize: Int = 25): VndbPage<VndbVn> {
        val body = JSONObject()
            .put("fields", VN_FIELDS)
            .put("sort", filters.effectiveSort)
            .put("reverse", filters.effectiveReverse)
            .put("results", pageSize)
            .put("page", page)
        buildFilter(filters)?.let { body.put("filters", it) }
        val json = post("/vn", body, token)
        return VndbPage(parseVnList(json.optJSONArray("results")), json.optBoolean("more"))
    }

    /** Accepts "v17", "17", or a https://vndb.org/v17 link. */
    fun parseVnId(input: String): String? {
        // The whole input: a title with a number in it ("Steins;Gate 0") or a release link (r123) is not an id.
        val match = Regex("""(?:(?:https?://)?(?:www\.)?vndb\.org/v|v?)(\d+)(?:[/?#.].*)?""", RegexOption.IGNORE_CASE)
            .matchEntire(input.trim()) ?: return null
        return "v" + match.groupValues[1]
    }

    fun vnById(id: String, token: String? = null): VndbVn? {
        val body = JSONObject().put("fields", VN_FIELDS).put("filters", cmp("id", "=", id)).put("results", 1)
        return parseVnList(post("/vn", body, token).optJSONArray("results")).firstOrNull()
    }

    private fun cmp(field: String, op: String, value: Any) = JSONArray().put(field).put(op).put(value)

    /** Tag lookup for the filter sheet (the website's tag autocomplete). */
    fun searchTags(query: String): List<VndbTag> {
        val body = JSONObject()
            .put("filters", cmp("search", "=", query))
            .put("fields", "name,category")
            .put("sort", "searchrank")
            .put("results", 15)
        val results = post("/tag", body).optJSONArray("results") ?: return emptyList()
        return (0 until results.length()).mapNotNull { index ->
            val o = results.optJSONObject(index) ?: return@mapNotNull null
            VndbTag(o.optString("id"), o.optString("name"), 0.0, 0, o.optString("category"))
        }
    }

    // ------------------------------------------------------------ user list

    fun userLabels(user: String, token: String): List<VndbLabel> {
        val labels = get("/ulist_labels?user=$user", token).optJSONArray("labels") ?: return emptyList()
        return (0 until labels.length()).mapNotNull {
            labels.optJSONObject(it)?.let { o -> VndbLabel(o.optInt("id"), o.optString("label")) }
        }
    }

    /** One page of the user's list, newest change first. [labelId] filters to one label. */
    fun userList(user: String, token: String, page: Int, labelId: Int? = null, sort: String = "lastmod"): VndbPage<VndbListEntry> {
        val body = JSONObject()
            .put("user", user)
            .put("fields", "id,vote,started,finished,notes,lastmod,labels.id,labels.label," +
                "vn.title,vn.alttitle,vn.olang,vn.released,vn.image.url,vn.image.thumbnail,vn.image.sexual,vn.image.violence,vn.rating,vn.length,vn.length_minutes")
            .put("sort", sort)
            .put("reverse", sort == "lastmod" || sort == "vote")
            .put("results", 50)
            .put("page", page)
        if (labelId != null) body.put("filters", cmp("label", "=", labelId))
        val json = post("/ulist", body, token)
        val results = json.optJSONArray("results")
        val items = (0 until (results?.length() ?: 0)).mapNotNull { index ->
            val o = results!!.optJSONObject(index) ?: return@mapNotNull null
            val vn = parseVn(o.optJSONObject("vn") ?: JSONObject(), o.optString("id")) ?: return@mapNotNull null
            VndbListEntry(
                vn = vn,
                vote = o.optInt("vote", 0).takeIf { it > 0 },
                labels = parseLabels(o.optJSONArray("labels")),
                started = o.optString("started").takeIf { it.isNotBlank() && it != "null" },
                finished = o.optString("finished").takeIf { it.isNotBlank() && it != "null" },
                notes = o.optString("notes").takeIf { it.isNotBlank() && it != "null" },
                lastModified = o.optLong("lastmod")
            )
        }
        return VndbPage(items, json.optBoolean("more"))
    }

    /** The entry for one VN on the user's list, or null when the VN isn't on it. */
    fun userEntry(user: String, token: String, vnId: String): VndbListEntry? {
        val body = JSONObject()
            .put("user", user)
            .put("fields", "id,vote,started,finished,notes,lastmod,labels.id,labels.label,vn.title,vn.image.url,vn.image.thumbnail")
            .put("filters", cmp("id", "=", vnId))
            .put("results", 1)
        val results = post("/ulist", body, token).optJSONArray("results")
        val o = results?.optJSONObject(0) ?: return null
        val vn = parseVn(o.optJSONObject("vn") ?: JSONObject(), o.optString("id")) ?: return null
        return VndbListEntry(
            vn = vn,
            vote = o.optInt("vote", 0).takeIf { it > 0 },
            labels = parseLabels(o.optJSONArray("labels")),
            started = o.optString("started").takeIf { it.isNotBlank() && it != "null" },
            finished = o.optString("finished").takeIf { it.isNotBlank() && it != "null" },
            notes = o.optString("notes").takeIf { it.isNotBlank() && it != "null" },
            lastModified = o.optLong("lastmod")
        )
    }

    /**
     * What to change on a list entry. A null field is left alone; clear* resets it to unset.
     * Labels are sent as a diff ([labelsAdd]/[labelsRemove]); [labelsAll] is the full set, used as a fallback.
     */
    data class ListUpdate(
        val labelsAll: List<Int>? = null,
        val labelsAdd: List<Int> = emptyList(),
        val labelsRemove: List<Int> = emptyList(),
        val vote: Int? = null,
        val clearVote: Boolean = false,
        val started: String? = null,
        val clearStarted: Boolean = false,
        val finished: String? = null,
        val clearFinished: Boolean = false,
        val notes: String? = null
    )

    /** Adds the VN to the list when missing, otherwise updates it (the API's PATCH does both). */
    fun updateListEntry(token: String, vnId: String, update: ListUpdate) {
        fun send(useDiff: Boolean) {
            val body = JSONObject()
            if (useDiff) {
                if (update.labelsAdd.isNotEmpty()) body.put("labels_set", JSONArray(update.labelsAdd))
                if (update.labelsRemove.isNotEmpty()) body.put("labels_unset", JSONArray(update.labelsRemove))
            } else {
                update.labelsAll?.let { body.put("labels", JSONArray(it)) }
            }
            when {
                update.clearVote -> body.put("vote", JSONObject.NULL)
                update.vote != null -> body.put("vote", update.vote.coerceIn(10, 100))
            }
            when {
                update.clearStarted -> body.put("started", JSONObject.NULL)
                update.started != null -> body.put("started", update.started)
            }
            when {
                update.clearFinished -> body.put("finished", JSONObject.NULL)
                update.finished != null -> body.put("finished", update.finished)
            }
            update.notes?.let { body.put("notes", it) }
            execute(builder("/ulist/$vnId", token).patch(body.toString().toRequestBody(JSON)).build())
        }
        try {
            send(useDiff = true)
        } catch (e: VndbException) {
            // An API revision that doesn't know the diff members rejects them with a 400: send the full set instead.
            if (e.code != 400 || update.labelsAll == null) throw e
            send(useDiff = false)
        }
    }

    fun removeListEntry(token: String, vnId: String) {
        execute(builder("/ulist/$vnId", token).delete().build())
    }

    // -------------------------------------------------------------- parsing

    private fun parseLabels(array: JSONArray?): List<VndbLabel> =
        (0 until (array?.length() ?: 0)).mapNotNull { i ->
            val l = array!!.optJSONObject(i) ?: return@mapNotNull null
            val name = l.optString("label")
            var id = l.optInt("id", -1)
            if (id < 0) id = DEFAULT_LABELS.firstOrNull { it.label.equals(name, true) }?.id ?: (if (name.equals("Voted", true)) 7 else -1)
            if (id < 0) null else VndbLabel(id, name)
        }

    private fun parseVnList(results: JSONArray?): List<VndbVn> =
        (0 until (results?.length() ?: 0)).mapNotNull { parseVn(results!!.optJSONObject(it) ?: return@mapNotNull null, null) }

    private fun parseVn(o: JSONObject, fallbackId: String?): VndbVn? {
        val id = o.optString("id").ifEmpty { fallbackId.orEmpty() }
        if (id.isEmpty()) return null
        val image = o.optJSONObject("image")
        fun strings(key: String): List<String> = o.optJSONArray(key)?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty()
        return VndbVn(
            id = id,
            title = o.optString("title").ifEmpty { id },
            altTitle = o.optString("alttitle").takeIf { it.isNotBlank() && it != "null" },
            originalLanguage = o.optString("olang").takeIf { it.isNotBlank() },
            devStatus = o.optInt("devstatus", 2),
            released = o.optString("released").takeIf { it.isNotBlank() && it != "null" },
            languages = strings("languages"),
            platforms = strings("platforms"),
            imageUrl = image?.optString("url")?.takeIf { it.isNotBlank() && it != "null" },
            thumbnailUrl = image?.optString("thumbnail")?.takeIf { it.isNotBlank() && it != "null" },
            imageSexual = image?.optDouble("sexual", 0.0) ?: 0.0,
            imageViolence = image?.optDouble("violence", 0.0) ?: 0.0,
            length = if (o.has("length") && !o.isNull("length")) o.optInt("length") else null,
            lengthMinutes = if (o.has("length_minutes") && !o.isNull("length_minutes")) o.optInt("length_minutes") else null,
            rating = if (o.has("rating") && !o.isNull("rating")) o.optDouble("rating") else null,
            voteCount = o.optInt("votecount", 0),
            description = o.optString("description").takeIf { it.isNotBlank() && it != "null" },
            developers = o.optJSONArray("developers")?.let { a ->
                (0 until a.length()).mapNotNull { a.optJSONObject(it)?.optString("name")?.takeIf { n -> n.isNotBlank() } }
            }.orEmpty(),
            tags = o.optJSONArray("tags")?.let { a ->
                (0 until a.length()).mapNotNull {
                    a.optJSONObject(it)?.let { t ->
                        VndbTag(t.optString("id"), t.optString("name"), t.optDouble("rating"), t.optInt("spoiler"), t.optString("category"))
                    }
                }
            }.orEmpty(),
            aliases = strings("aliases"),
            officialTitles = o.optJSONArray("titles")?.let { a ->
                (0 until a.length()).flatMap { i ->
                    listOf("title", "latin").mapNotNull { key -> a.optJSONObject(i)?.takeUnless { it.isNull(key) }?.optString(key) }
                }
            }.orEmpty()
        )
    }

    /** VNDB descriptions use BBCode ([url=..]text[/url], [spoiler]...) which the UI shows as plain text. */
    fun plainDescription(raw: String): String = raw
        .replace(Regex("""\[spoiler][\s\S]*?\[/spoiler]""", RegexOption.IGNORE_CASE), "[spoiler hidden]")
        .replace(Regex("""\[url=[^\]]*]([\s\S]*?)\[/url]""", RegexOption.IGNORE_CASE), "$1")
        .replace(Regex("""\[/?(?:b|i|u|s|quote|raw|code)]""", RegexOption.IGNORE_CASE), "")
        .trim()

    val LENGTH_LABELS = mapOf(1 to "Very short (< 2h)", 2 to "Short (2 - 10h)", 3 to "Medium (10 - 30h)", 4 to "Long (30 - 50h)", 5 to "Very long (> 50h)")
    val DEV_STATUS_LABELS = mapOf(0 to "Finished", 1 to "In development", 2 to "Cancelled")
    val SORT_OPTIONS = listOf("Relevance / popularity" to "", "Title" to "title", "Release date" to "released", "Rating" to "rating", "Votes" to "votecount")
    val LANGUAGES = listOf(
        "en" to "English", "ja" to "Japanese", "zh-Hans" to "Chinese (simplified)", "zh-Hant" to "Chinese (traditional)",
        "ko" to "Korean", "ru" to "Russian", "es" to "Spanish", "fr" to "French", "de" to "German", "pt-br" to "Portuguese (Brazil)",
        "it" to "Italian", "pl" to "Polish", "tr" to "Turkish", "vi" to "Vietnamese", "id" to "Indonesian", "uk" to "Ukrainian"
    )
    val PLATFORMS = listOf(
        "win" to "Windows", "lin" to "Linux", "mac" to "macOS", "and" to "Android", "ios" to "iOS",
        "swi" to "Switch", "ps4" to "PS4", "ps5" to "PS5", "psv" to "PS Vita", "psp" to "PSP", "ps3" to "PS3",
        "ps2" to "PS2", "drc" to "Dreamcast", "sat" to "Saturn", "web" to "Web", "dvd" to "DVD Player"
    )
    /** Labels the user can toggle: the built-in 1..6 and custom ones (10+). 0 "No label" and 7 "Voted" are automatic. */
    fun isSettable(label: VndbLabel) = label.id in 1..6 || label.id >= 10

    val DEFAULT_LABELS = listOf(VndbLabel(1, "Playing"), VndbLabel(2, "Finished"), VndbLabel(3, "Stalled"), VndbLabel(4, "Dropped"), VndbLabel(5, "Wishlist"), VndbLabel(6, "Blacklist"))
}
