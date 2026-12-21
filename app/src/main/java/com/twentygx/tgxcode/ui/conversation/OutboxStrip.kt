package com.twentygx.tgxcode.ui.conversation

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.twentygx.tgxcode.data.compose.OutboxItem
import com.twentygx.tgxcode.ui.theme.Metrics
import com.twentygx.tgxcode.ui.theme.tgx

/** What the outbox strip says for [count] messages waiting. */
internal fun outboxLabel(count: Int): String =
    if (count == 1) "1 message waiting to send" else "$count messages waiting to send"

/**
 * This session's messages that are waiting for the bridge, above the composer.
 *
 * Retry now tries straight away instead of waiting for the connection to come back.
 * Edit takes the newest one back into the box, the way to change or drop it.
 */
@Composable
fun OutboxStrip(items: List<OutboxItem>, onRetry: () -> Unit, onEdit: (OutboxItem) -> Unit) {
    if (items.isEmpty()) return
    Row(
        Modifier.fillMaxWidth().padding(start = Metrics.ScreenPadding, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            outboxLabel(items.size),
            style = MaterialTheme.typography.labelMedium,
            color = tgx.yellow,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        TextButton(onClick = { onEdit(items.last()) }, contentPadding = PaddingValues(horizontal = 10.dp)) {
            Text("Edit", style = MaterialTheme.typography.labelMedium)
        }
        TextButton(onClick = onRetry, contentPadding = PaddingValues(horizontal = 10.dp)) {
            Text("Retry now", style = MaterialTheme.typography.labelMedium)
        }
    }
}


