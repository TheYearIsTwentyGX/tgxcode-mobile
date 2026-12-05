package com.twentygx.tgxcode.ui.common

import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.twentygx.tgxcode.ui.theme.Metrics
import com.twentygx.tgxcode.ui.theme.Pill
import com.twentygx.tgxcode.ui.theme.TgxType
import com.twentygx.tgxcode.ui.theme.tgx

/** One dev server, as something to tap. The target is 44dp; the pill drawn in it is smaller. */
@Composable
fun PreviewChip(port: Int, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .heightIn(min = Metrics.TouchTarget)
            .clip(Pill)
            .clickable(onClickLabel = "Open the preview", role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            "Preview :$port",
            style = TgxType.mono12,
            color = MaterialTheme.colorScheme.primary,
            maxLines = 1,
            modifier = Modifier
                .border(1.dp, tgx.outlineSoft, Pill)
                .padding(horizontal = 10.dp, vertical = 5.dp),
        )
    }
}

/** A session's dev servers in a line, scrolling sideways. Draws nothing for none. */
@Composable
fun PreviewChips(ports: List<Int>, onOpen: (Int) -> Unit, modifier: Modifier = Modifier) {
    if (ports.isEmpty()) return
    Row(
        modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ports.forEach { port -> PreviewChip(port, onClick = { onOpen(port) }) }
    }
}
