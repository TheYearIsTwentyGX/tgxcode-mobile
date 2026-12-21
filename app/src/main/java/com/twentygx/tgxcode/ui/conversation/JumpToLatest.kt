package com.twentygx.tgxcode.ui.conversation

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.twentygx.tgxcode.ui.theme.Metrics
import com.twentygx.tgxcode.ui.theme.TgxType
import com.twentygx.tgxcode.ui.theme.tgx

/**
 * What the jump button says: how much landed below while you were reading, and
 * whether the session is still going. With nothing new and nothing running, it
 * only names where it goes.
 */
internal fun jumpLabel(newEvents: Int, working: Boolean): String {
    val news = when {
        newEvents <= 0 -> null
        newEvents == 1 -> "1 new"
        else -> "$newEvents new"
    }
    return when {
        news != null && working -> "$news · working…"
        news != null -> news
        working -> "Working…"
        else -> "Latest"
    }
}

/**
 * The way back to the end once you have scrolled up and the transcript stopped
 * following. Tapping it re-pins, and the pin effect in [ConversationScreen] does
 * the actual scroll, so there is one path to the bottom rather than two.
 */
@Composable
internal fun JumpToLatest(
    visible: Boolean,
    newEvents: Int,
    working: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn() + slideInVertically { it / 2 },
        exit = fadeOut() + slideOutVertically { it / 2 },
        modifier = modifier,
    ) {
        val label = jumpLabel(newEvents, working)
        Surface(
            onClick = onClick,
            shape = RoundedCornerShape(50),
            color = tgx.s3,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            shadowElevation = 4.dp,
            modifier = Modifier
                .padding(bottom = 10.dp)
                .semantics { contentDescription = "Jump to latest. $label" },
        ) {
            Row(
                Modifier.heightIn(min = Metrics.TouchTarget).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("↓  $label", style = TgxType.mono12)
            }
        }
    }
}
