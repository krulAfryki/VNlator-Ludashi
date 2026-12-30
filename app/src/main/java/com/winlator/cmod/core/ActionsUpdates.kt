package com.winlator.cmod.core

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipFile

/**
 * App updates from this repository's GitHub Actions builds (no releases yet): the newest
 * "Build debug APK" run with an APK on any work branch (claude/ or ccr-). Work moves between branches,
 * and run numbers count per workflow, so one branch alone would hide newer builds. Artifacts are
 * fetched through nightly.link, so no GitHub credential is embedded.
 */
internal object ActionsUpdates {
    const val REPO = "krulAfryki/VNlator-Ludashi"
    private const val WORKFLOW = "build-apk.yml"
    private const val ARTIFACT_PREFIX = "VNnlator-debug-"
    private const val REPO_ID = 1478418835L
    private val branchPattern = Regex("(claude/|ccr-)[A-Za-z0-9._-]+")
    private const val METADATA = "com.winlator.cmod.ACTIONS_BUILD"
    private const val MAX_BYTES = 2L * 1024 * 1024 * 1024
    private const val RESERVE = 64L * 1024 * 1024
    private val shaPattern = Regex("[0-9a-f]{40}")
    private val digestPattern = Regex("[0-9a-f]{64}")
    private val client = OkHttpClient.Builder().connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS).followSslRedirects(false).build()

    data class Build(val branch: String, val sha: String, val number: Long, val attempt: Long) {
        fun newerThan(other: Build): Boolean =
            number > other.number || (number == other.number && attempt > other.attempt)
        companion object {
            fun parse(value: String?): Build? {
                val parts = value?.split(':') ?: return null
                if (parts.size != 5 || parts[0] != "v1" ||
                    !branchPattern.matches(parts[1]) || !shaPattern.matches(parts[2])) return null
                val number = parts[3].toLongOrNull()?.takeIf { it > 0 } ?: return null
                val attempt = parts[4].toLongOrNull()?.takeIf { it > 0 } ?: return null
                return Build(parts[1], parts[2], number, attempt)
            }
        }
    }

    data class Delta(val id: Long, val size: Long, val digest: String) {
        val url: String get() = "https://nightly.link/" + REPO + "/actions/artifacts/" + id + ".zip"
    }

    data class Artifact(val build: Build, val id: Long, val suiteId: Long, val size: Long, val digest: String, val title: String = "", val delta: Delta? = null) {
        val downloadSize get() = delta?.size ?: size
        val url: String get() = "https://nightly.link/" + REPO + "/actions/artifacts/" + id + ".zip"
    }

    fun installedBuild(info: PackageInfo): Build? =
        Build.parse(info.applicationInfo?.metaData?.getString(METADATA))

    @Suppress("DEPRECATION")
    fun installedBuild(activity: Context): Build? =
        installedBuild(activity.packageManager.getPackageInfo(activity.packageName, PackageManager.GET_META_DATA))

    internal fun parseRun(run: JSONObject): Build? {
        val branch = run.optString("head_branch")
        if (!branchPattern.matches(branch) ||
            run.optString("path") != ".github/workflows/$WORKFLOW" ||
            // The run also holds the X++ host-test job; a failed test job marks the whole run
            // failed although the APK job uploaded its artifact. The artifact is what counts
            // (only a successful APK job uploads it; the APK is checked again before install).
            run.optString("status") != "completed" || run.optString("conclusion") !in listOf("success", "failure") ||
            run.optString("event") !in listOf("push", "workflow_dispatch") ||
            run.optJSONObject("repository")?.optLong("id") != REPO_ID ||
            run.optJSONObject("head_repository")?.optLong("id") != REPO_ID) return null
        val sha = run.optString("head_sha")
        val number = run.optLong("run_number")
        val attempt = run.optLong("run_attempt")
        if (!shaPattern.matches(sha) || number <= 0 || attempt <= 0 ||
            run.optLong("id") <= 0 || run.optLong("check_suite_id") <= 0) return null
        return Build(branch, sha, number, attempt)
    }

    internal fun parseArtifact(entry: JSONObject, run: JSONObject, build: Build): Artifact? {
        val expectedName = ARTIFACT_PREFIX + build.number
        val origin = entry.optJSONObject("workflow_run") ?: return null
        if (entry.optString("name") != expectedName || entry.optBoolean("expired", true) ||
            origin.optLong("id") != run.optLong("id") ||
            origin.optLong("repository_id") != REPO_ID || origin.optLong("head_repository_id") != REPO_ID ||
            origin.optString("head_branch") != build.branch || origin.optString("head_sha") != build.sha) return null
        val digest = entry.optString("digest").removePrefix("sha256:")
        val size = entry.optLong("size_in_bytes")
        val id = entry.optLong("id")
        if (!entry.optString("digest").startsWith("sha256:") || !digestPattern.matches(digest) ||
            size !in 1..MAX_BYTES || id <= 0) return null
        return Artifact(build, id, run.getLong("check_suite_id"), size, digest,
            commitTitle(run.optJSONObject("head_commit")?.optString("message")))
    }

    internal fun commitTitle(message: String?): String =
        message.orEmpty().lineSequence().firstOrNull()?.trim()?.take(240).orEmpty()

    private fun jsonBody(path: String): String {
        val request = Request.Builder().url("https://api.github.com/repos/" + REPO + "/" + path)
            .header("Accept", "application/vnd.github+json")
            .header("User-Agent", "VNnlator-Updater").build()
        return client.newCall(request).execute().use { response ->
            check(response.code != 403 && response.code != 429) { "GitHub allows only a few checks per hour from one address. Try again later." }
            check(response.isSuccessful) { "GitHub update check failed (HTTP " + response.code + ")" }
            response.body?.string() ?: error("Empty GitHub response")
        }
    }

    private fun json(path: String): JSONObject = JSONObject(jsonBody(path))

    internal data class DeltaMetadata(val title: String, val level: String, val message: String)

    internal fun matchesDeltaMetadata(annotations: List<DeltaMetadata>, runId: Long, attempt: Long,
                                      artifactId: Long, installedHash: String): Boolean {
        if (!digestPattern.matches(installedHash)) return false
        val expected = "v1:$runId:$attempt:$artifactId:$installedHash"
        val prefix = "v1:$runId:$attempt:$artifactId:"
        val records = annotations.filter {
            it.title == "Ludashi delta metadata" && it.level == "notice" && it.message.startsWith(prefix)
        }.map { it.message }
        return records.singleOrNull() == expected
    }

    private fun compactDeltaMatches(run: JSONObject, build: Build, delta: Delta, installedHash: String): Boolean {
        // Metadata is a public check annotation, not another downloadable artifact.
        // Missing, ambiguous or unavailable metadata must fall back to the full APK.
        return runCatching {
            val runId = run.getLong("id")
            val jobs = json("actions/runs/$runId/attempts/${build.attempt}/jobs?per_page=100").getJSONArray("jobs")
            val job = (0 until jobs.length()).mapNotNull { jobs.optJSONObject(it) }.singleOrNull {
                it.optString("name") == "android-apk" && it.optLong("run_id") == runId &&
                    it.optString("head_sha") == build.sha && it.optString("conclusion") == "success"
            } ?: return@runCatching false
            val prefix = "https://api.github.com/repos/$REPO/check-runs/"
            val url = job.optString("check_run_url")
            if (!url.startsWith(prefix)) return@runCatching false
            val checkId = url.removePrefix(prefix).toLongOrNull()?.takeIf { it > 0 } ?: return@runCatching false
            val annotations = JSONArray(jsonBody("check-runs/$checkId/annotations?per_page=100"))
            val metadata = (0 until annotations.length()).mapNotNull { index ->
                annotations.optJSONObject(index)?.let {
                    DeltaMetadata(it.optString("title"), it.optString("annotation_level"), it.optString("message"))
                }
            }
            matchesDeltaMetadata(metadata, runId, build.attempt, delta.id, installedHash)
        }.getOrDefault(false)
    }

    fun latest(current: Build?, installedHash: String? = null, fetch: (String) -> JSONObject = ::json): Artifact? {
        val runs = fetch("actions/workflows/$WORKFLOW/runs?status=completed&per_page=50").getJSONArray("workflow_runs")
        val candidates = (0 until runs.length()).mapNotNull { i ->
            val run = runs.getJSONObject(i)
            parseRun(run)?.let { run to it }
        }.sortedWith(compareByDescending<Pair<JSONObject, Build>> { it.second.number }
            .thenByDescending { it.second.attempt })
        for ((run, build) in candidates) {
            if (current != null && !build.newerThan(current)) continue
            val entries = fetch("actions/runs/" + run.getLong("id") + "/artifacts?per_page=100").getJSONArray("artifacts")
            val matches = (0 until entries.length()).mapNotNull { parseArtifact(entries.getJSONObject(it), run, build) }
            if (matches.size == 1) {
                val full = matches.single()
                val name = "Ludashi-Delta-" + build.number + "-r" + build.attempt
                val delta = if (installedHash != null && digestPattern.matches(installedHash)) {
                    fun findDelta(artifactName: String): Delta? =
                        (0 until entries.length()).mapNotNull { i ->
                            val e = entries.getJSONObject(i)
                            if (e.optString("name") != artifactName) null else {
                                val copy = JSONObject(e.toString()).put("name",
                                    ARTIFACT_PREFIX + build.number)
                                parseArtifact(copy, run, build)?.takeIf { it.size < full.size }
                                    ?.let { Delta(it.id, it.size, it.digest) }
                            }
                        }.singleOrNull()
                    // Older builds encoded the full base hash in the artifact name.
                    findDelta("$name-$installedHash") ?: findDelta(name)?.takeIf {
                        compactDeltaMatches(run, build, it, installedHash)
                    }
                } else null
                return full.copy(delta = delta)
            }
        }
        return null
    }

    /** The artifact holds exactly one APK (app-debug.apk from the debug build). */
    private fun apkEntry(archive: ZipFile) = archive.entries().asSequence().singleOrNull()
        ?.takeIf { !it.isDirectory && it.name.endsWith(".apk") && !it.name.contains('/') }

    private fun checkCancelled(cancelled: AtomicBoolean) = check(!cancelled.get()) { "Cancelled" }

    internal fun extract(zip: File, out: File, limit: Long, cancelled: AtomicBoolean) {
        out.delete()
        try {
            ZipFile(zip).use { archive ->
                check(archive.size() == 1) { "Unexpected update archive contents" }
                val entry = apkEntry(archive) ?: error("APK missing from artifact")
                check(!entry.isDirectory && entry.size in 1..limit) { "Invalid APK size" }
                archive.getInputStream(entry).use { input ->
                    out.outputStream().use { output ->
                        val buffer = ByteArray(128 * 1024)
                        var copied = 0L
                        while (true) {
                            checkCancelled(cancelled)
                            val n = input.read(buffer)
                            if (n == -1) break
                            copied += n
                            check(copied <= entry.size && copied <= limit) { "APK exceeds expected size" }
                            output.write(buffer, 0, n)
                        }
                        check(copied == entry.size) { "Incomplete APK" }
                    }
                }
            }
        } catch (e: Exception) { out.delete(); throw e }
    }

    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): Set<String> =
        info.signingInfo?.apkContentsSigners.orEmpty().map {
            MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).joinToString("") { b ->
                "%02x".format(b.toInt() and 255)
            }
        }.toSet()

    internal fun acceptableVersion(installedCode: Long, nextCode: Long, current: Build?, next: Build): Boolean =
        // Same signing key is checked separately; a build without CI identity (local) may move to any CI build.
        nextCode >= installedCode && (current == null || next.newerThan(current))

    @Suppress("DEPRECATION")
    private fun validateApk(activity: Context, apk: File, artifact: Artifact) {
        val pm = activity.packageManager
        val flags = PackageManager.GET_SIGNING_CERTIFICATES or PackageManager.GET_META_DATA
        val installed = pm.getPackageInfo(activity.packageName, flags)
        val next = pm.getPackageArchiveInfo(apk.path, flags) ?: error("Invalid APK")
        check(next.packageName == installed.packageName) { "This APK is for a different app variant" }
        val signers = signerDigests(installed)
        check(signers.isNotEmpty() && signerDigests(next) == signers) { "This APK uses a different signing key" }
        check(installedBuild(next) == artifact.build) { "APK does not match the selected Actions build" }
        check(acceptableVersion(installed.longVersionCode, next.longVersionCode, installedBuild(installed), artifact.build)) {
            "This build is not newer than the installed APK"
        }
    }

    private const val DOWNLOADED = "actions-update.done"

    /** After the update was installed its APK, hundreds of MB, is of no more use. */
    fun cleanUp(context: Context) {
        val directory = File(context.cacheDir, "upstream-update")
        val marker = File(directory, DOWNLOADED)
        val lines = runCatching { marker.readLines() }.getOrNull() ?: return
        val number = lines.getOrNull(2)?.toLongOrNull() ?: return
        val attempt = lines.getOrNull(3)?.toLongOrNull() ?: return
        val installed = installedBuild(context) ?: return
        if (number > installed.number || number == installed.number && attempt > installed.attempt) return
        File(directory, "actions-update.apk").delete()
        marker.delete()
    }

    fun download(activity: Context, artifact: Artifact, cancelled: AtomicBoolean,
                 progress: (Long, Long) -> Unit, status: (String) -> Unit,
                 verify: (File) -> Unit = { validateApk(activity, it, artifact) }): File {
        // Only private APK staging files are changed; running Wine sessions are unaffected.
        val directory = File(activity.cacheDir, "upstream-update")
        val parts = File(directory, "actions-parts")
        val key = artifact.id.toString() + "-" + artifact.digest
        val work = File(parts, key)
        val zip = File(work, "artifact.zip")
        val apk = File(directory, "actions-update.apk")
        // Android may have ended the app since the download finished: use that file instead of fetching it again.
        val marker = File(directory, DOWNLOADED)
        fun markerText() = "$key\n${apk.length()}\n${artifact.build.number}\n${artifact.build.attempt}\n"
        if (apk.isFile && runCatching { marker.readText() }.getOrNull() == markerText() &&
            runCatching { verify(apk) }.isSuccess) return apk
        marker.delete()
        var success = false
        var invalid = false
        try {
            check(work.isDirectory || work.mkdirs()) { "Could not create update directory" }
            parts.listFiles()?.filter { it.name != key }?.forEach { it.deleteRecursively() }
            apk.delete()
            artifact.delta?.let { delta ->
                val deltaWork = File(work, "delta-" + delta.id)
                val archive = File(deltaWork, "delta.zip")
                val patch = File(deltaWork, "update.ldu")
                try {
                    check(deltaWork.isDirectory || deltaWork.mkdirs())
                    status("Downloading update…")
                    ActionsArtifactTransfer.download(client, delta.url, delta.size, deltaWork, archive, cancelled, progress)
                    check(ApkPatcher.sha256(archive).equals(delta.digest, true))
                    ZipFile(archive).use { z ->
                        check(z.size() == 1)
                        val entry = z.getEntry("update.ldu") ?: error("Delta missing")
                        check(!entry.isDirectory && entry.size in 1..MAX_BYTES && entry.size < artifact.size)
                        z.getInputStream(entry).use { input ->
                            patch.outputStream().use { output ->
                                val buf = ByteArray(128 * 1024)
                                var copied = 0L
                                while (true) {
                                    checkCancelled(cancelled)
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    copied += n
                                    check(copied <= entry.size)
                                    output.write(buf, 0, n)
                                }
                                check(copied == entry.size)
                            }
                        }
                    }
                    status("Rebuilding APK…")
                    check(ContentApkDelta.apply(File(activity.applicationInfo.sourceDir), patch, apk, cancelled) { _, _ -> checkCancelled(cancelled) })
                    verify(apk)
                    checkCancelled(cancelled)
                    marker.writeText(markerText())
                    success = true
                    return apk
                } catch (e: Exception) {
                    checkCancelled(cancelled)
                    android.util.Log.w("ActionsUpdates", "Incremental update failed; downloading full APK", e)
                    deltaWork.deleteRecursively()
                    apk.delete()
                    status("Downloading full APK…")
                }
            }
            val existing = work.listFiles()?.sumOf { it.length() } ?: 0L
            check(directory.usableSpace + existing >= artifact.size * 2 + RESERVE) { "Not enough free space for the update" }
            status("Downloading build #" + artifact.build.number + "…")
            ActionsArtifactTransfer.download(client, artifact.url, artifact.size, work, zip, cancelled, progress)
            checkCancelled(cancelled)
            status("Verifying archive…")
            if (!ApkPatcher.sha256(zip).equals(artifact.digest, true)) {
                invalid = true
                error("Artifact checksum does not match GitHub")
            }
            status("Extracting APK…")
            val unpacked = ZipFile(zip).use { apkEntry(it)?.size ?: -1L }
            check(unpacked in 1..MAX_BYTES && directory.usableSpace >= unpacked + RESERVE) { "Invalid APK size or insufficient storage" }
            extract(zip, apk, MAX_BYTES, cancelled)
            status("Verifying APK…")
            verify(apk)
            checkCancelled(cancelled)
            marker.writeText(markerText())
            success = true
            return apk
        } finally {
            if (success || invalid) work.deleteRecursively()
            if (!success) apk.delete()
        }
    }
}
