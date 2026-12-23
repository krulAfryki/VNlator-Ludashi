package com.winlator.cmod.ui.theme

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

/**
 * The app's dialog with the parameters of Material's AlertDialog: use this one, so that every popup looks like the
 * ones of ThemedAlertHost. The body does not scroll by itself (it may hold a LazyColumn).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ThemedAlertDialog(
    onDismissRequest: () -> Unit,
    confirmButton: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    dismissButton: (@Composable () -> Unit)? = null,
    icon: (@Composable () -> Unit)? = null,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null
) {
    ThemedDialog(onDismissRequest, modifier) {
        if (title != null || icon != null) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                icon?.invoke()
                if (icon != null) Spacer(Modifier.width(10.dp))
                ProvideTextStyle(MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.SemiBold)) { title?.invoke() }
            }
            HorizontalDivider(Modifier.padding(vertical = 12.dp), color = dividerColor())
        }
        if (text != null) Box(Modifier.weight(1f, fill = false)) {
            ProvideTextStyle(MaterialTheme.typography.bodyMedium) { text() }
        }
        Spacer(Modifier.height(18.dp))
        FlowRow(
            Modifier.align(androidx.compose.ui.Alignment.End),
            horizontalArrangement = Arrangement.spacedBy(10.dp, androidx.compose.ui.Alignment.End)
        ) {
            dismissButton?.invoke()
            confirmButton()
        }
    }
}

/** The filled button that carries out what a dialog offers. */
@Composable
fun DialogConfirmButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    destructive: Boolean = false,
    content: @Composable RowScope.() -> Unit
) = Button(
    onClick, modifier, enabled,
    colors = ButtonDefaults.buttonColors(
        containerColor = if (destructive) destructiveColor() else controlAccentColor(),
        contentColor = if (destructive) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
    ),
    content = content
)

/** The outlined button that leaves things as they are. */
@Composable
fun DialogCancelButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit
) = OutlinedButton(
    onClick, modifier, enabled,
    colors = ButtonDefaults.outlinedButtonColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface
    ),
    border = BorderStroke(1.dp, hairlineColor()),
    content = content
)
