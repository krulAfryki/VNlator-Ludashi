package com.winlator.cmod.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Robolectric only for the real org.json. */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [35])
class ActionsRunFilterTest {
    private val sha = "a".repeat(40)

    @Test fun buildsOfEveryWorkBranchCount() {
        fun run(branch: String, conclusion: String = "success", event: String = "push") = org.json.JSONObject()
            .put("head_branch", branch).put("path", ".github/workflows/build-apk.yml").put("status", "completed")
            .put("conclusion", conclusion).put("event", event).put("head_sha", sha).put("run_number", 76)
            .put("run_attempt", 1).put("id", 5).put("check_suite_id", 6)
            .put("repository", org.json.JSONObject().put("id", 1478418835L))
            .put("head_repository", org.json.JSONObject().put("id", 1478418835L))
        assertEquals("ccr-1234-abc", ActionsUpdates.parseRun(run("ccr-1234-abc", event = "workflow_dispatch"))?.branch)
        assertEquals(76L, ActionsUpdates.parseRun(run("claude/topic"))?.number)
        assertNull(ActionsUpdates.parseRun(run("someone/patch")))
        assertNull(ActionsUpdates.parseRun(run("claude/topic", conclusion = "cancelled")))
        assertNull(ActionsUpdates.parseRun(run("claude/topic", event = "pull_request")))
        val fork = run("claude/topic").put("head_repository", org.json.JSONObject().put("id", 1L))
        assertNull(ActionsUpdates.parseRun(fork))
    }
}
