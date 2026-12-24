package com.winlator.cmod.ui

import android.hardware.display.DisplayManager
import android.view.Display
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.preference.PreferenceManager
import com.winlator.cmod.R
import com.winlator.cmod.core.PanelRefresh
import kotlin.math.roundToInt

/** Refresh rate of the screen during a game: automatic, or one of the rates this screen has. For all games. */
@Composable
internal fun RefreshRateSlider(modifier: Modifier = Modifier, onChosen: () -> Unit = {}) {
    val context = LocalContext.current
    val preferences = remember { PreferenceManager.getDefaultSharedPreferences(context) }
    val rates = remember {
        PanelRefresh.rates(context.getSystemService(DisplayManager::class.java)?.getDisplay(Display.DEFAULT_DISPLAY))
    }
    RefreshRateSlider(rates, remember { PanelRefresh.chosen(preferences, rates) }, modifier) {
        preferences.edit().putInt(PanelRefresh.PREF_KEY, it).apply()
        onChosen()
    }
}

/** [chosen]: one of [rates] or 0, "automatic", the first stop. The thumb rests on the stops only. */
@Composable
internal fun RefreshRateSlider(rates: IntArray, chosen: Int, modifier: Modifier = Modifier, onChosen: (Int) -> Unit) {
    val stops = remember(rates) { intArrayOf(0) + rates }
    var position by remember { mutableFloatStateOf(stops.indexOf(chosen).coerceAtLeast(0).toFloat()) }
    var saved by remember { mutableFloatStateOf(position) }
    val rate = stops[position.roundToInt()]
    Column(modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.vn_refresh_rate), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Text(if (rate == 0) stringResource(R.string.vn_refresh_auto) else "$rate Hz", style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        // With a single rate there is nothing to choose.
        if (rates.size > 1) Slider(position, { position = it }, onValueChangeFinished = {
            // The screen switches when the finger is lifted, not at every stop on the way.
            if (position != saved) {
                saved = position
                onChosen(stops[position.roundToInt()])
            }
        }, valueRange = 0f..(stops.size - 1).toFloat(), steps = stops.size - 2)
        Text(if (rates.size > 1) stringResource(R.string.vn_refresh_note) else stringResource(R.string.vn_refresh_single),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
