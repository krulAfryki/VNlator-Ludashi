package com.winlator.cmod.core

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/** Which build is offered, and that a finished download survives the app being closed by Android. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28], application = android.app.Application::class)
class ActionsLatestTest {
    private val sha = "a".repeat(40)
    private val repo = 1478418835L

    private fun run(number: Long, conclusion: String) = JSONObject()
        .put("head_branch", "claude/topic").put("path", ".github/workflows/build-apk.yml").put("status", "completed")
        .put("conclusion", conclusion).put("event", "push").put("head_sha", sha).put("run_number", number)
        .put("run_attempt", 1).put("id", number).put("check_suite_id", 6)
        .put("repository", JSONObject().put("id", repo)).put("head_repository", JSONObject().put("id", repo))

    private fun apk(number: Long) = JSONObject().put("name", "VNnlator-debug-$number").put("expired", false)
        .put("id", number * 10).put("size_in_bytes", 5).put("digest", "sha256:" + "b".repeat(64))
        .put("workflow_run", JSONObject().put("id", number).put("repository_id", repo).put("head_repository_id", repo)
            .put("head_branch", "claude/topic").put("head_sha", sha))

    @Test fun aCancelledRunIsNeverOfferedEvenWithAnArtifact() {
        fun latest(vararg runs: JSONObject) = ActionsUpdates.latest(null) { path ->
            if (path.startsWith("actions/workflows")) JSONObject().put("workflow_runs", JSONArray(runs.toList()))
            else JSONObject().put("artifacts", JSONArray().put(apk(path.split('/')[2].toLong())))
        }
        assertEquals(127L, latest(run(126, "cancelled"), run(127, "success"), run(125, "success"))?.build?.number)
        assertEquals(125L, latest(run(126, "cancelled"), run(125, "success"))?.build?.number)
        assertNull(latest(run(126, "cancelled")))
    }

    @Test fun aFinishedDownloadIsUsedAgain() {
        val context = RuntimeEnvironment.getApplication()
        val artifact = ActionsUpdates.Artifact(ActionsUpdates.Build("claude/topic", sha, 127, 1), 1270, 6, 5, "b".repeat(64))
        val directory = File(context.cacheDir, "upstream-update").apply { mkdirs() }
        val apk = File(directory, "actions-update.apk").apply { writeText("apk!!") }
        File(directory, "actions-update.done").writeText("1270-" + "b".repeat(64) + "\n5\n127\n1\n")
        val result = ActionsUpdates.download(context, artifact, AtomicBoolean(true), { _, _ -> }, {}, verify = {})
        assertEquals(apk, result)
        assertEquals("apk!!", apk.readText())
    }
}
