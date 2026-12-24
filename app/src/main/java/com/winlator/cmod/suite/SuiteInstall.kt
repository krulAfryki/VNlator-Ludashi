package com.winlator.cmod.suite

import com.winlator.cmod.testlab.Json
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

/**
 * The files of the downloaded test suite: which version is installed, fetching another one, and checking it. The
 * suite is code, so nothing is unpacked or loaded that the release's manifest does not name with its SHA-256.
 * Modelled on [com.winlator.cmod.core.VnUpdates]; no Android classes, so it is tested on the host.
 *
 * [root] holds one folder per version ([run] number) and the file "current" naming the one in use.
 */
class SuiteInstall(private val root: File, private val fetch: Fetch = Fetch(::httpsGet)) {
    /** Why an install or a check failed; the settings card has a text for each. */
    enum class Problem { NOT_PUBLISHED, NETWORK, CORRUPT, APP_TOO_OLD, SUITE_TOO_OLD, STORAGE }

    class Failure(val problem: Problem, detail: String, cause: Throwable? = null) : IOException(detail, cause)

    data class Manifest(val api: Int, val run: Long, val commit: String, val size: Long, val sha256: String,
                        val files: Map<String, String>, val json: String)

    /** Writes [url] into [to], at most [max] bytes. */
    fun interface Fetch { fun get(url: String, to: File, max: Long) }

    private val current = File(root, CURRENT)

    /** The version in use, or null. Does not check the files. */
    fun installed(): Pair<File, Manifest>? {
        val name = try { current.readText().trim() } catch (e: IOException) { return null }
        if (!name.matches(Regex("\\d{1,18}"))) return null
        val dir = File(root, name)
        return try { dir to parse(File(dir, MANIFEST).readText()) } catch (e: IOException) { null }
    }

    /** The files of [dir] that are executed still are the ones of the manifest; throws otherwise. */
    fun verify(dir: File, manifest: Manifest) {
        val code = manifest.files.filterKeys { name -> CODE.any { name.endsWith(it) } }
        if (DEX !in code) throw Failure(Problem.CORRUPT, "$DEX is not listed")
        for ((name, sha) in code) {
            val file = File(dir, name)
            if (!file.isFile || !sha(file).equals(sha, true)) throw Failure(Problem.CORRUPT, "$name is changed or missing")
        }
        // Nothing may sit among the libraries that the manifest does not name.
        dir.walkTopDown().filter { it.isFile }.map { it.relativeTo(dir).invariantSeparatorsPath }
            .firstOrNull { name -> CODE.any { name.endsWith(it) } && name !in manifest.files }
            ?.let { throw Failure(Problem.CORRUPT, "unexpected file $it") }
    }

    /** The published version, only if this app can run it. */
    fun check(api: Int = SuiteApi.VERSION): Manifest {
        val temp = tempFile(MANIFEST)
        try {
            get(BASE + REMOTE_MANIFEST, temp, MAX_MANIFEST)
            val manifest = parse(temp.readText())
            if (manifest.api > api) throw Failure(Problem.APP_TOO_OLD, "suite api ${manifest.api}, app api $api")
            if (manifest.api < api) throw Failure(Problem.SUITE_TOO_OLD, "suite api ${manifest.api}, app api $api")
            return manifest
        } finally {
            temp.delete()
        }
    }

    /** True when [remote] is worth downloading: newer, another interface, or the installed files are damaged. */
    fun isUpdate(remote: Manifest): Boolean {
        val (dir, have) = installed() ?: return true
        if (remote.run > have.run || have.api != remote.api) return true
        return remote.run == have.run && try { verify(dir, have); false } catch (e: IOException) { true }
    }

    /**
     * Downloads, verifies and unpacks [manifest], then makes it the current version. Other versions are deleted,
     * except [keep] (the one this process has loaded).
     */
    fun install(manifest: Manifest, keep: File? = null) {
        val zip = tempFile(ZIP)
        val staging = File(root, ".staging")
        try {
            get(BASE + ZIP, zip, manifest.size)
            unpack(zip, manifest, staging)
            var target = File(root, manifest.run.toString())
            // The loaded version of the same number stays where it is.
            if (target == keep) target = File(root, (manifest.run + SAME_RUN).toString())
            if (target.exists() && !target.deleteRecursively()) throw Failure(Problem.STORAGE, "cannot delete $target")
            if (!staging.renameTo(target)) throw Failure(Problem.STORAGE, "cannot rename to $target")
            val next = File(root, "$CURRENT.tmp")
            next.writeText(target.name)
            if (!next.renameTo(current)) throw Failure(Problem.STORAGE, "cannot switch to $target")
            prune(keep)
        } catch (e: Failure) {
            throw e
        } catch (e: IOException) {
            throw Failure(Problem.STORAGE, e.message.orEmpty(), e)
        } finally {
            zip.delete()
            staging.deleteRecursively()
        }
    }

    /** Removes every version but the current one and [keep]. */
    fun prune(keep: File? = null) {
        val name = try { current.readText().trim() } catch (e: IOException) { return }
        root.listFiles().orEmpty().filter { it.isDirectory && it.name != name && it != keep }.forEach { it.deleteRecursively() }
    }

    fun remove() {
        current.delete()
        root.deleteRecursively()
    }

    /** Checks [zip] against [manifest] and writes its files into [target], read only (Android refuses writable dex). */
    fun unpack(zip: File, manifest: Manifest, target: File) {
        if (zip.length() != manifest.size || !sha(zip).equals(manifest.sha256, true))
            throw Failure(Problem.CORRUPT, "the download does not match the manifest")
        target.deleteRecursively()
        if (!target.mkdirs()) throw Failure(Problem.STORAGE, "cannot create $target")
        val seen = HashSet<String>()
        var total = 0L
        ZipInputStream(zip.inputStream().buffered()).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val entry: ZipEntry = input.nextEntry ?: break
                if (entry.isDirectory) continue
                val name = entry.name
                if (!safeName(name)) throw Failure(Problem.CORRUPT, "unexpected entry $name")
                val expected = manifest.files[name] ?: throw Failure(Problem.CORRUPT, "entry not in the manifest: $name")
                if (!seen.add(name)) throw Failure(Problem.CORRUPT, "entry twice: $name")
                val file = File(target, name)
                file.parentFile?.mkdirs()
                val digest = MessageDigest.getInstance("SHA-256")
                FileOutputStream(file).use { out ->
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        total += n
                        if (total > MAX_UNPACKED) throw Failure(Problem.CORRUPT, "too large")
                        out.write(buffer, 0, n)
                        digest.update(buffer, 0, n)
                    }
                }
                if (!hex(digest.digest()).equals(expected, true)) throw Failure(Problem.CORRUPT, "wrong hash: $name")
                file.setReadOnly()
            }
        }
        if (seen.size != manifest.files.size) throw Failure(Problem.CORRUPT, "files are missing from the download")
        if (DEX !in seen) throw Failure(Problem.CORRUPT, "no $DEX")
        File(target, MANIFEST).writeText(manifest.json)
    }

    private fun get(url: String, to: File, max: Long) {
        try {
            fetch.get(url, to, max)
        } catch (e: java.io.FileNotFoundException) {
            throw Failure(Problem.NOT_PUBLISHED, url, e)
        } catch (e: IOException) {
            throw Failure(Problem.NETWORK, e.message.orEmpty(), e)
        }
    }

    private fun tempFile(name: String): File {
        if (!root.isDirectory && !root.mkdirs()) throw Failure(Problem.STORAGE, "cannot create $root")
        return File(root, ".download-$name")
    }

    companion object {
        const val RELEASE_TAG = "suite-latest"
        const val BASE = "https://github.com/krulAfryki/VNlator-Test-Suite/releases/download/$RELEASE_TAG/"
        const val REMOTE_MANIFEST = "vn-test-suite-manifest.json"
        const val ZIP = "vn-test-suite.zip"
        const val DEX = "suite.jar"
        private const val MANIFEST = "manifest.json"
        private const val CURRENT = "current"
        private const val MAX_MANIFEST = 1L shl 20
        private const val MAX_ZIP = 256L shl 20
        private const val MAX_UNPACKED = 512L shl 20
        private const val MAX_FILES = 2000
        /** Folder number for a reinstall of the version that is loaded. */
        private const val SAME_RUN = 1_000_000_000_000L
        private val CODE = listOf(".jar", ".dex", ".so", ".apk")
        private val SHA = Regex("[0-9a-fA-F]{64}")

        /** A relative path without "..", and not one of the files this class writes itself. */
        fun safeName(name: String): Boolean = name.isNotEmpty() && name != MANIFEST && !name.startsWith("/") &&
            '\\' !in name && '\u0000' !in name && name.split('/').none { it.isEmpty() || it == "." || it == ".." }

        fun parse(json: String): Manifest {
            fun bad(what: String): Nothing = throw Failure(Problem.CORRUPT, "manifest: $what")
            val map = try { Json.parse(json) as? Map<*, *> } catch (e: Json.Error) { null } ?: bad("not JSON")
            fun number(key: String) = (map[key] as? Number)?.toLong() ?: bad("no $key")
            if (number("schema") != 1L) bad("unknown schema")
            val run = number("run")
            val size = number("size")
            if (run < 0 || run >= SAME_RUN) bad("run")
            if (size <= 0 || size > MAX_ZIP) bad("size")
            val sha = (map["sha256"] as? String)?.takeIf { SHA.matches(it) } ?: bad("sha256")
            val files = (map["files"] as? Map<*, *> ?: bad("no files")).entries.associate { (name, hash) ->
                if (name !is String || !safeName(name) || hash !is String || !SHA.matches(hash)) bad("file $name")
                name to hash
            }
            if (files.isEmpty() || files.size > MAX_FILES) bad("number of files")
            return Manifest(number("api").toInt(), run, map["commit"] as? String ?: "", size, sha, files, json)
        }

        fun sha(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    val n = input.read(buffer)
                    if (n < 0) break
                    digest.update(buffer, 0, n)
                }
            }
            return hex(digest.digest())
        }

        private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }

        /** github.com and the hosts its release downloads redirect to, over HTTPS only. */
        fun allowed(url: URL): Boolean = url.protocol == "https" &&
            (url.host == "github.com" || url.host.endsWith(".githubusercontent.com"))

        private fun httpsGet(address: String, to: File, max: Long) {
            var url = URL(address)
            repeat(6) {
                if (!allowed(url)) throw IOException("refusing to download from ${url.host}")
                val connection = url.openConnection() as HttpURLConnection
                connection.connectTimeout = 20_000
                connection.readTimeout = 60_000
                connection.instanceFollowRedirects = false
                connection.setRequestProperty("User-Agent", "VNnlator")
                try {
                    val code = connection.responseCode
                    if (code in 300..399) {
                        url = URL(url, connection.getHeaderField("Location") ?: throw IOException("HTTP $code"))
                        return@repeat
                    }
                    if (code == 404) throw java.io.FileNotFoundException(address)
                    if (code != 200) throw IOException("HTTP $code")
                    connection.inputStream.use { input ->
                        to.outputStream().use { out ->
                            val buffer = ByteArray(64 * 1024)
                            var total = 0L
                            while (true) {
                                val n = input.read(buffer)
                                if (n < 0) break
                                total += n
                                if (total > max) throw IOException("download too large")
                                out.write(buffer, 0, n)
                            }
                        }
                    }
                    return
                } finally {
                    connection.disconnect()
                }
            }
            throw IOException("too many redirects")
        }
    }
}
