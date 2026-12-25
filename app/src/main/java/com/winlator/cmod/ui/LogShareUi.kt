package com.winlator.cmod.ui

import android.app.Activity
import android.text.format.Formatter
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.winlator.cmod.R
import com.winlator.cmod.core.LogShare
import com.winlator.cmod.ui.theme.DialogCancelButton
import com.winlator.cmod.ui.theme.ThemedDialogTitle
import com.winlator.cmod.ui.theme.dividerColor
import java.io.File
import java.text.DateFormat
import java.util.Date
import kotlin.concurrent.thread

/** "Share logs": the list of games with logs, and packing one of them for the share sheet. */
object LogShareUi {
    /** Lists what there is and lets the user pick; [done] runs when the picker is up or nothing was found. */
    fun pick(activity: AppCompatActivity, done: () -> Unit) {
        work(activity, { LogShare.targets(activity) }) { targets ->
            done()
            if (targets == null) return@work
            if (targets.isEmpty()) none(activity)
            else ThemedAlertHost.custom(activity, true) { dismiss ->
                LogPicker(targets, dismiss) { dismiss(); share(activity, it) }
            }
        }
    }

    /** One game, from the library or its page. */
    @JvmStatic
    fun share(activity: Activity, name: String, desktop: File?) {
        work(activity, { LogShare.target(activity, name, desktop) }) { if (it != null) share(activity, it) else none(activity) }
    }

    private fun share(activity: Activity, target: LogShare.Target) {
        work(activity, { LogShare.createZip(activity, target) }) { zip ->
            if (zip != null) activity.startActivity(LogShare.shareIntent(activity, zip)) else none(activity)
        }
    }

    private fun none(activity: Activity) =
        Toast.makeText(activity, uiStr(R.string.vn_share_logs_none), Toast.LENGTH_SHORT).show()

    private fun <T> work(activity: Activity, task: () -> T, then: (T?) -> Unit) {
        thread(name = "share-logs") {
            var result: T? = null
            var error: Exception? = null
            try { result = task() }
            catch (e: java.io.IOException) { error = e }
            catch (e: SecurityException) { error = e }
            activity.runOnUiThread {
                if (error != null) Toast.makeText(activity, error.message, Toast.LENGTH_LONG).show()
                if (!activity.isFinishing && !activity.isDestroyed) then(result)
            }
        }
    }
}

@Composable
internal fun ColumnScope.LogPicker(targets: List<LogShare.Target>, cancel: () -> Unit, pick: (LogShare.Target) -> Unit) {
    val context = LocalContext.current
    val time = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
    ThemedDialogTitle(uiStr(R.string.vn_share_logs))
    LazyColumn(Modifier.weight(1f, fill = false).fillMaxWidth()) {
        items(targets) { target ->
            val name = when (target) {
                is LogShare.Target.OfGame -> target.name.ifEmpty { uiStr(R.string.vn_share_logs_loose) }
                is LogShare.Target.Probe -> "VN Probe"
                is LogShare.Target.Crashes -> uiStr(R.string.vn_share_logs_crashes)
            }
            val details = listOfNotNull(
                time.format(Date(target.last)),
                (target as? LogShare.Target.OfGame)?.let { uiStr(R.string.vn_share_logs_sessions, it.game.sessions.size) },
                Formatter.formatShortFileSize(context, target.bytes))
            Column(Modifier.fillMaxWidth().clickable { pick(target) }.padding(horizontal = 4.dp, vertical = 8.dp)) {
                Text(name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(details.joinToString("  •  "), style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            HorizontalDivider(color = dividerColor())
        }
    }
    Spacer(Modifier.height(14.dp))
    Row(Modifier.align(Alignment.End), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        DialogCancelButton(cancel) { Text(uiStr(R.string.cancel)) }
    }
}
