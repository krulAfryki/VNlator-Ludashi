package com.winlator.cmod.reading

import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.DragIndicator
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Menu
import androidx.compose.material.icons.outlined.PlayCircle
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material.icons.outlined.Save
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInteropFilter
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.winlator.cmod.R
import com.winlator.cmod.ui.theme.WinZOverlayTheme
import com.winlator.cmod.ui.theme.WinZShapes
import com.winlator.cmod.ui.theme.controlAccentColor
import com.winlator.cmod.ui.theme.hairlineColor
import com.winlator.cmod.ui.uiStr
import java.util.Locale

enum class BarButton(val icon: ImageVector, val label: Int) {
    SKIP(Icons.Outlined.FastForward, R.string.reading_bar_skip),
    AUTO(Icons.Outlined.PlayCircle, R.string.reading_bar_auto),
    LOG(Icons.Outlined.History, R.string.reading_bar_log),
    HIDE(Icons.Outlined.VisibilityOff, R.string.reading_bar_hide),
    QUICK_SAVE(Icons.Outlined.Save, R.string.reading_bar_qsave),
    QUICK_LOAD(Icons.Outlined.Restore, R.string.reading_bar_qload),
    SCREENSHOT(Icons.Outlined.CameraAlt, R.string.reading_bar_shot);

    fun action(config: ReadingConfig): ReadingAction = when (this) {
        SKIP -> ReadingAction.CTRL_TOGGLE
        AUTO -> config.action(ReadingSlot.BAR_AUTO)
        LOG -> ReadingAction.WHEEL_UP
        HIDE -> config.action(ReadingSlot.BAR_HIDE)
        QUICK_SAVE -> config.action(ReadingSlot.BAR_QUICK_SAVE)
        QUICK_LOAD -> config.action(ReadingSlot.BAR_QUICK_LOAD)
        SCREENSHOT -> ReadingAction.NONE
    }

    companion object {
        /** A button whose key nobody knows is not shown. */
        fun visible(config: ReadingConfig) = entries.filter { it == SCREENSHOT || it.action(config) != ReadingAction.NONE }
    }
}

/** Where the bar is (fractions of the free space) and whether it is folded; stored per game as "x,y,folded". */
data class BarState(val x: Float = 0.5f, val y: Float = 0f, val collapsed: Boolean = false) {
    override fun toString() = String.format(Locale.ROOT, "%.3f,%.3f,%d", x, y, if (collapsed) 1 else 0)

    companion object {
        fun parse(text: String?): BarState {
            val parts = text.orEmpty().split(',')
            val x = parts.getOrNull(0)?.toFloatOrNull()
            val y = parts.getOrNull(1)?.toFloatOrNull()
            return if (x == null || y == null) BarState()
            else BarState(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f), parts.getOrNull(2) == "1")
        }
    }
}

/** The small bar of visual novel buttons over the game. */
@OptIn(ExperimentalLayoutApi::class, ExperimentalComposeUiApi::class)
@Composable
fun QuickBarContent(
    buttons: List<BarButton>, collapsed: Boolean, skipping: Boolean,
    onButton: (BarButton) -> Unit, onCollapse: (Boolean) -> Unit, onDrag: (MotionEvent) -> Unit,
) {
    Surface(
        shape = WinZShapes.Large,
        color = MaterialTheme.colorScheme.surface.copy(alpha = .68f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, hairlineColor()),
    ) {
        FlowRow(Modifier.padding(3.dp), verticalArrangement = Arrangement.spacedBy(2.dp), itemVerticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(width = 26.dp, height = 46.dp).pointerInteropFilter { onDrag(it); true }, contentAlignment = Alignment.Center) {
                Icon(Icons.Outlined.DragIndicator, uiStr(R.string.reading_bar_move), Modifier.size(18.dp))
            }
            if (collapsed) {
                Surface({ onCollapse(false) }, Modifier.size(46.dp), shape = WinZShapes.Medium, color = Color.Transparent) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Menu, uiStr(R.string.reading_bar_open), Modifier.size(22.dp)) }
                }
            } else {
                for (button in buttons) {
                    val on = button == BarButton.SKIP && skipping
                    Surface({ onButton(button) }, Modifier.size(width = 50.dp, height = 46.dp), shape = WinZShapes.Medium,
                        color = if (on) controlAccentColor() else Color.Transparent,
                        contentColor = if (on) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Icon(button.icon, null, Modifier.size(20.dp))
                            Text(uiStr(button.label), Modifier.width(48.dp), fontSize = 9.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
                Surface({ onCollapse(true) }, Modifier.size(width = 30.dp, height = 46.dp), shape = WinZShapes.Medium, color = Color.Transparent) {
                    Box(contentAlignment = Alignment.Center) { Icon(Icons.Outlined.ChevronLeft, uiStr(R.string.reading_bar_fold), Modifier.size(20.dp)) }
                }
            }
        }
    }
}

/** Puts the bar into [root] (a FrameLayout over the game) and keeps it where the user left it. */
class QuickBar(
    activity: AppCompatActivity, private val root: ViewGroup, private val input: ReadingInput,
    private val screenshot: Runnable, state: String?, private val save: (String) -> Unit,
) {
    private var state = BarState.parse(state)
    private var config by mutableStateOf(input.config)
    private var collapsed by mutableStateOf(this.state.collapsed)
    private var skipping by mutableStateOf(input.ctrlLocked)
    private var lastX = 0f
    private var lastY = 0f

    val view: View = ComposeView(activity).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        setContent {
            WinZOverlayTheme {
                QuickBarContent(BarButton.visible(config), collapsed, skipping, ::press, ::fold, ::drag)
            }
        }
    }

    private val relayout = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> place() }

    init {
        input.onCtrlChanged = { skipping = it }
        root.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        view.addOnLayoutChangeListener(relayout)
        root.addOnLayoutChangeListener(relayout)
    }

    fun update() { config = input.config }

    fun setVisible(visible: Boolean) { view.visibility = if (visible) View.VISIBLE else View.GONE }

    fun remove() {
        input.onCtrlChanged = null
        root.removeOnLayoutChangeListener(relayout)
        root.removeView(view)
    }

    private fun press(button: BarButton) {
        if (button == BarButton.SCREENSHOT) screenshot.run() else input.perform(button.action(config))
    }

    private fun fold(folded: Boolean) {
        collapsed = folded
        state = state.copy(collapsed = folded)
        save(state.toString())
    }

    private fun drag(event: MotionEvent) {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> { lastX = event.rawX; lastY = event.rawY }
            MotionEvent.ACTION_MOVE -> {
                val freeX = (root.width - view.width).coerceAtLeast(1)
                val freeY = (root.height - view.height).coerceAtLeast(1)
                state = state.copy(
                    x = (state.x + (event.rawX - lastX) / freeX).coerceIn(0f, 1f),
                    y = (state.y + (event.rawY - lastY) / freeY).coerceIn(0f, 1f),
                )
                lastX = event.rawX
                lastY = event.rawY
                place()
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> save(state.toString())
        }
    }

    private fun place() {
        view.translationX = state.x * (root.width - view.width).coerceAtLeast(0)
        view.translationY = state.y * (root.height - view.height).coerceAtLeast(0)
    }
}
