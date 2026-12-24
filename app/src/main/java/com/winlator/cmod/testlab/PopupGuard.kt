package com.winlator.cmod.testlab

/**
 * During a test run nobody is there to answer a popup: while [sink] is set, [com.winlator.cmod.ui.ThemedAlertHost]
 * hands the text to it and shows nothing (a confirm is not confirmed, a choice is not made).
 */
object PopupGuard {
    @Volatile var sink: ((title: String, message: String) -> Unit)? = null

    /** True when the popup must not be shown. */
    fun swallow(title: String?, message: String?): Boolean {
        val s = sink ?: return false
        s(title.orEmpty(), message.orEmpty())
        return true
    }
}
