package com.twentygx.tgxcode.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.twentygx.tgxcode.data.repo.ConnState
import com.twentygx.tgxcode.data.sudo.SudoLinkState
import com.twentygx.tgxcode.ui.theme.Metrics
import com.twentygx.tgxcode.ui.theme.tgx

/** How a Settings section stands, which decides whether it opens folded. */
enum class SectionHealth {
    /** Nothing set up yet: the form is the point, so it is open. */
    Unconfigured,

    /** Set up and working: folded to a one-line summary. */
    Configured,

    /** Set up and not working — pairing refused, Access failing: open, and stays open. */
    Error,

    /** Set up but not confirmed right now (still connecting, offline): open until it is. */
    Unverified,
}

/**
 * Which Settings sections start folded.
 *
 * A configured section is the one nobody needs to look at again, and each one folded
 * is a screenful less to scroll past on the way to what is still being set up. Only
 * [SectionHealth.Configured] folds; a section that is unconfigured, broken or not yet
 * proven stays open so the problem is in front of you.
 *
 * Pure, so it is pinned by tests without a screen.
 */
object SectionRules {

    /** The desktop pairing: linked means the bridge answered with this token. */
    fun desktop(connection: ConnState): SectionHealth = when (connection) {
        ConnState.Live, ConnState.Polling -> SectionHealth.Configured
        ConnState.Unconfigured -> SectionHealth.Unconfigured
        ConnState.NotPaired -> SectionHealth.Error
        // Nothing proven either way: the edge refused before the bridge could answer,
        // or the connection is still being made or is down.
        ConnState.AccessDenied, ConnState.Connecting, ConnState.Offline -> SectionHealth.Unverified
    }

    /** Cloudflare Access: both halves set and not refused. One half set never works. */
    fun access(accessId: String, accessSecret: String, connection: ConnState): SectionHealth = when {
        accessId.isBlank() && accessSecret.isBlank() -> SectionHealth.Unconfigured
        accessId.isBlank() != accessSecret.isBlank() -> SectionHealth.Error
        connection == ConnState.AccessDenied -> SectionHealth.Error
        else -> SectionHealth.Configured
    }

    /**
     * Sudo: linked, unless something about the link needs a look — this phone locked
     * out, or phone approval switched off on the computer so it can only deny.
     */
    fun sudo(state: SudoLinkState, allowRemote: Boolean?): SectionHealth = when {
        state.link == null ->
            if (state.dropped != null || state.otherBridge != null) SectionHealth.Error else SectionHealth.Unconfigured
        state.device?.lockedUntil != null || allowRemote == false -> SectionHealth.Error
        else -> SectionHealth.Configured
    }

    /**
     * Whether the section is open: what the person chose by tapping its header, else
     * what its [health] says. An error always shows, whatever was chosen. The choice
     * lives only as long as the screen — it is never saved.
     */
    fun expanded(health: SectionHealth, chosen: Boolean?): Boolean = when {
        health == SectionHealth.Error -> true
        chosen != null -> chosen
        else -> health != SectionHealth.Configured
    }
}

/**
 * A Settings section whose header folds it to a one-line [summary].
 *
 * The header is one button for the whole row, with the state read out ("Expanded" /
 * "Collapsed") rather than left to the chevron. An error section has no button: it
 * cannot be folded, so it does not pretend to be able to.
 */
@Composable
fun CollapsibleSection(
    title: String,
    summary: String,
    health: SectionHealth,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        val foldable = health != SectionHealth.Error
        val header = Modifier
            .fillMaxWidth()
            .heightIn(min = Metrics.TouchTarget)
            .let {
                if (foldable) {
                    it.clickable(
                        role = Role.Button,
                        onClickLabel = if (expanded) "Collapse $title" else "Expand $title",
                        onClick = onToggle,
                    ).semantics(mergeDescendants = true) {
                        stateDescription = if (expanded) "Expanded" else "Collapsed"
                    }
                } else {
                    it
                }
            }
        Row(header, verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyLarge)
                if (!expanded) {
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = tgx.textMuted,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (foldable) {
                // The state is on the row; the icon is only the picture of it.
                Icon(
                    if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                    contentDescription = null,
                    tint = tgx.textMuted,
                )
            }
        }
        if (expanded) content()
    }
}

/** `https://tgxcode.com/pair?token=…` → `tgxcode.com`, for the folded summary. */
internal fun hostOf(origin: String): String =
    origin.trim().removePrefix("https://").removePrefix("http://").substringBefore('/').ifBlank { origin.trim() }
