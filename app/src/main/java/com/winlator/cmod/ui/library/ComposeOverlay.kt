package com.winlator.cmod.ui.library

import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.winlator.cmod.ui.bindOverlayOwners
import com.winlator.cmod.ui.theme.WinZOverlayTheme

/** Hosts a Compose dialog on top of the activity's content, for screens that are still Android views. */
internal object ComposeOverlay {
    fun show(activity: ComponentActivity, tag: String, content: @Composable (dismiss: () -> Unit) -> Unit) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content)
        if (root.findViewWithTag<View>(tag) != null) return
        val view = ComposeView(activity)
        view.bindOverlayOwners(activity)
        view.tag = tag
        view.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        val dismiss: () -> Unit = {
            view.disposeComposition()
            root.removeView(view)
        }
        view.setContent { WinZOverlayTheme { content(dismiss) } }
        root.addView(view)
    }
}
