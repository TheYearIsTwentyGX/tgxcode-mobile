package com.twentygx.tgxcode.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.twentygx.tgxcode.data.repo.ConnState
import com.twentygx.tgxcode.ui.theme.tgx

/** How loud a banner is. Its colours are chosen in [ConnectionBanner]. */
enum class NoticeTone { Info, Warn, Error }

/** One banner's worth of "what the connection is doing", worked out by [connectionNotice]. */
data class ConnectionNotice(
    val text: String,
    val tone: NoticeTone,
    /** A ring rather than a filled dot: the [ConnectionDot]'s drawing for polling. */
    val ring: Boolean = false,
    /** Offer Retry now. Shown only where a fresh attempt could change something. */
    val retry: Boolean = false,
)

/**
 * The banner for a connection state, or null for none.
 *
 * Every state that is not plainly working gets its own words, after the example of
 * T3 Code's connection notices. A dot that only says "something is off" leaves the
 * user guessing whether to wait, retry or go and fix a setting.
 *
 * @param settled the state has held for a moment. Each trouble banner waits for that:
 *   a stream re-opened after a network change goes Connecting → Live, or Polling →
 *   Live, in well under a second, and a banner for that is only a flicker. Until it
 *   settles, the remote banner (or nothing) stays up.
 *
 * Not paired, Access refused and Unconfigured get null. Each has a full screen of its
 * own that says what to fix, and a banner above it would only repeat it.
 */
fun connectionNotice(
    state: ConnState,
    settled: Boolean,
    remote: Boolean,
    host: String?,
): ConnectionNotice? {
    val where = host?.takeIf { it.isNotBlank() } ?: "the bridge"
    val remoteNotice = if (remote) ConnectionNotice("Connected remotely — $where", NoticeTone.Info) else null
    if (!settled) return if (state == ConnState.Live || state == ConnState.Polling || state == ConnState.Connecting) remoteNotice else null
    return when (state) {
        ConnState.Live -> remoteNotice
        ConnState.Polling -> ConnectionNotice(
            "Live stream isn't getting through — checking every few seconds",
            NoticeTone.Info,
            ring = true,
            retry = true,
        )
        ConnState.Connecting -> ConnectionNotice("Reconnecting to $where…", NoticeTone.Warn, retry = true)
        ConnState.Offline -> ConnectionNotice(
            "Can't reach $where. Showing what was last loaded; retrying automatically.",
            NoticeTone.Error,
            retry = true,
        )
        ConnState.NotPaired, ConnState.AccessDenied, ConnState.Unconfigured -> null
    }
}

/**
 * The one banner above the top bar. It owns the status-bar inset when it is up; see
 * `TgxCodeRoot`, which passes that in as [modifier].
 */
@Composable
fun ConnectionBanner(notice: ConnectionNotice, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    val (ground, ink) = when (notice.tone) {
        NoticeTone.Info -> tgx.blueTint to MaterialTheme.colorScheme.primary
        NoticeTone.Warn -> tgx.s2 to tgx.yellow
        NoticeTone.Error -> tgx.s2 to tgx.red
    }
    Row(
        modifier
            .fillMaxWidth()
            .background(ground)
            .padding(start = 14.dp, end = 4.dp)
            .heightIn(min = 30.dp)
            // Read out when it changes: the state it names is the news.
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Dot(ink, notice.ring)
        Text(
            notice.text,
            style = MaterialTheme.typography.labelMedium,
            color = ink,
            modifier = Modifier.weight(1f).padding(start = 8.dp, top = 6.dp, bottom = 6.dp),
        )
        if (notice.retry) {
            TextButton(
                onClick = onRetry,
                contentPadding = PaddingValues(horizontal = 10.dp),
            ) {
                Text("Retry now", style = MaterialTheme.typography.labelMedium, color = ink)
            }
        }
    }
}

@Composable
private fun Dot(color: Color, ring: Boolean) {
    val shape = Modifier.size(7.dp)
    if (ring) {
        Box(shape.border(2.dp, color, CircleShape))
    } else {
        Box(shape.background(color, CircleShape))
    }
}
