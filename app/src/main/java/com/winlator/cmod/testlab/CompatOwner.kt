package com.winlator.cmod.testlab

import android.content.Context
import com.winlator.cmod.suite.CompatResult

/** Stand-in: writing to the compatibility list with the owner's key, and keeping a run's results in the library. */
object CompatOwner {
    fun canPublish(context: Context): Boolean = false

    fun publish(context: Context, results: List<CompatResult>, done: (String?) -> Unit) {
        done("publishing is not set up on this phone")
    }

    fun record(context: Context, results: List<CompatResult>) {}
}
