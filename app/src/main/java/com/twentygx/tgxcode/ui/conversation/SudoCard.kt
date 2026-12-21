package com.twentygx.tgxcode.ui.conversation

import android.view.MotionEvent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.twentygx.tgxcode.core.waitingFor
import com.twentygx.tgxcode.data.model.SudoAsk
import com.twentygx.tgxcode.data.sudo.SudoCardState
import com.twentygx.tgxcode.data.sudo.explanation
import com.twentygx.tgxcode.ui.common.AskButton
import com.twentygx.tgxcode.ui.common.AskButtonKind
import com.twentygx.tgxcode.ui.theme.Metrics
import com.twentygx.tgxcode.ui.theme.Pill
import com.twentygx.tgxcode.ui.theme.Radius
import com.twentygx.tgxcode.ui.theme.TgxType
import com.twentygx.tgxcode.ui.theme.tgx
import kotlinx.coroutines.launch

/** The desktop's `clip(ask.context, 1200)`. */
private const val CONTEXT_CLIP = 1200

/** In a compact row, a Bash command this long or shorter starts open; a longer one starts folded. */
private const val CONTEXT_OPEN_UP_TO = 240

/** The desktop's `HOLD_MS`: approving root is a one-second hold, never a tap. */
const val SUDO_HOLD_MILLIS = 1000

/** Everything a sudo card needs from above, so each surface passes one thing. */
class SudoActions(
    /** What this card offers — [com.twentygx.tgxcode.data.sudo.sudoCardState]. */
    val state: (SudoAsk) -> SudoCardState,
    /** Ask ids with an answer in flight. */
    val answering: Set<String>,
    /** Called once a hold completes. Approves with this phone's device key; carries no password. */
    val onApprove: (SudoAsk) -> Unit,
    val onDeny: (SudoAsk) -> Unit,
)

/**
 * A `sudo -A` waiting for approval: `web/transcript/sudo.js`'s card, on a phone.
 *
 * Drawn unlike any other ask, as the desktop draws it: orange, a shield and a solid ROOT
 * pill. It shows what the bridge measured, not what the agent said — the waiting sudo's
 * own command line and each of its arguments, who it runs as, where — and the whole Bash
 * command it is part of, because sudo remembers the password for the rest of it.
 *
 * Approving is a one-second hold ([HoldToApprove]) that sends this phone's device key;
 * the password never reaches the phone. When the phone cannot approve, the card says why
 * and what to do at the computer, and offers Deny, which grants nothing.
 *
 * @param sessionTitle drawn as a fact row when the card is away from its conversation.
 * @param compact a row on a board: a long Bash command starts folded and nothing scrolls.
 */
@Composable
fun SudoCard(
    ask: SudoAsk,
    actions: SudoActions,
    modifier: Modifier = Modifier,
    sessionTitle: String? = null,
    nowMillis: Long? = null,
    compact: Boolean = false,
) {
    SecureWhileShown()

    val colors = tgx
    val state = actions.state(ask)
    val busy = ask.id in actions.answering
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.Lg))
            .background(colors.orangeTint)
            .border(1.dp, colors.orange, RoundedCornerShape(Radius.Lg))
            .drawBehind { drawRect(colors.orange, Offset.Zero, Size(4.dp.toPx(), size.height)) }
            .then(if (compact) Modifier else Modifier.heightIn(max = screenHeight * 0.7f))
            .padding(Metrics.CardPadding),
    ) {
        SudoHead(ask)

        Column(
            (if (compact) Modifier else Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()))
                .padding(top = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SudoBody(ask, sessionTitle, compact)
        }

        Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state == SudoCardState.Approve) {
                HoldToApprove(ask.id, enabled = !busy, busy = busy, onApproved = { actions.onApprove(ask) })
                Text(
                    "Uses the password saved on the computer, through this phone's link. " +
                        "The password never comes to the phone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.textMuted,
                )
            } else {
                state.explanation()?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (state is SudoCardState.NotLinked && state.removed != null ||
                            state == SudoCardState.SavedFailed
                        ) colors.orange else colors.textMuted,
                    )
                }
            }
            AskButton("Deny", { actions.onDeny(ask) }, kind = AskButtonKind.Destructive, enabled = !busy)
            if (nowMillis != null) {
                // Counts up: sudo waits as long as the helper does, and has no deadline.
                Text(
                    waitingFor(ask.askedAt, java.time.Instant.ofEpochMilli(nowMillis)),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.textFaint,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SudoHead(ask: SudoAsk) {
    val colors = tgx
    Row(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
            heading()
            contentDescription = "Root access: sudo wants to run a command as ${ask.runsAs}" +
                if (ask.runsShell) ". It runs a shell." else ""
        },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Shield()
        Text(
            "ROOT",
            style = TgxType.askKind.copy(fontWeight = FontWeight.Bold),
            color = colors.onOrange,
            modifier = Modifier.background(colors.orange, RoundedCornerShape(Radius.Xs)).padding(horizontal = 6.dp, vertical = 1.dp),
        )
        Text("sudo", style = TgxType.askKind, color = colors.orange)
        Text(
            "wants to run as ${ask.runsAs}",
            style = MaterialTheme.typography.bodySmall,
            color = tgx.textMuted,
            modifier = Modifier.weight(1f),
        )
        if (ask.runsShell) Text("RUNS A SHELL", style = TgxType.askKind, color = tgx.red)
    }
}

/** The desktop's shield, drawn: an outline with a filled centre. */
@Composable
private fun Shield() {
    // Read here: the draw lambda below is not composable.
    val orange = tgx.orange
    Canvas(Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.5f, h * 0.04f)
            lineTo(w * 0.9f, h * 0.2f)
            lineTo(w * 0.9f, h * 0.48f)
            cubicTo(w * 0.9f, h * 0.74f, w * 0.72f, h * 0.9f, w * 0.5f, h * 0.97f)
            cubicTo(w * 0.28f, h * 0.9f, w * 0.1f, h * 0.74f, w * 0.1f, h * 0.48f)
            lineTo(w * 0.1f, h * 0.2f)
            close()
        }
        drawPath(path, orange)
    }
}

@Composable
private fun SudoBody(ask: SudoAsk, sessionTitle: String?, compact: Boolean) {
    val colors = tgx
    // What sudo was given, exactly — read from the sudo process, not from the agent.
    CodeBlock(ask.line, MaterialTheme.colorScheme.onSurface)

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Fact("As", ask.runsAs)
        Fact("In", ask.where)
        sessionTitle?.takeIf { it.isNotBlank() }?.let { Fact("Session", it) }
    }

    // Each argument on its own, so a quoted space or an odd character cannot hide.
    if (ask.argv.isNotEmpty()) {
        var open by remember(ask.id) { mutableStateOf(false) }
        Toggle("The exact arguments (${ask.argv.size})", open) { open = !open }
        if (open) {
            CodeBlock(
                ask.argv.withIndex().joinToString("\n") { (i, arg) -> "$i  ${visible(arg)}" },
                colors.textMuted,
            )
        }
    }

    if (ask.runsShell) {
        Text(
            "This starts a shell as ${ask.runsAs}: approving it approves whatever that shell runs, " +
                "which is not shown here.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.red,
        )
    }

    // The cached credential covers the rest of the Bash call, so that is part of what
    // is being approved.
    ask.wholeCommand?.let { whole ->
        var open by remember(ask.id) { mutableStateOf(!compact || whole.length <= CONTEXT_OPEN_UP_TO) }
        Toggle(
            "The whole Bash command. sudo remembers the password for the rest of it, so any later " +
                "sudo in it runs without asking.",
            open,
        ) { open = !open }
        if (open) {
            CodeBlock(
                if (whole.length > CONTEXT_CLIP) whole.take(CONTEXT_CLIP - 1) + "…" else whole,
                MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    if (!ask.savedFailed && ask.attempt > 1) {
        Text(
            "The last password was not accepted. Try ${ask.attempt} of sudo's usual 3.",
            style = MaterialTheme.typography.bodySmall,
            color = colors.orange,
        )
    }
}

/** An argument with its control characters and edge spaces made visible. */
private fun visible(arg: String): String {
    val shown = arg.map { c -> if (c.isISOControl()) "\\u%04x".format(c.code) else c.toString() }.joinToString("")
    return if (arg.isEmpty() || arg.trim() != arg || ' ' in arg) "“$shown”" else shown
}

@Composable
private fun CodeBlock(text: String, color: androidx.compose.ui.graphics.Color) {
    Box(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background, RoundedCornerShape(Radius.Sm))
            .padding(10.dp),
    ) {
        Text(text, style = TgxType.mono125, color = color, softWrap = true)
    }
}

@Composable
private fun Toggle(label: String, open: Boolean, onToggle: () -> Unit) {
    Text(
        label + if (open) " Hide ▴" else " Show ▾",
        style = MaterialTheme.typography.bodySmall,
        color = tgx.textMuted,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = Metrics.TouchTarget)
            .clickable(onClickLabel = if (open) "Hide" else "Show") { onToggle() }
            .padding(vertical = 6.dp),
    )
}

@Composable
private fun Fact(label: String, value: String) {
    Row {
        Text(label, style = MaterialTheme.typography.labelMedium, color = tgx.textFaint, modifier = Modifier.width(64.dp))
        Text(value, style = TgxType.mono12, color = tgx.textMuted, modifier = Modifier.weight(1f))
    }
}

/**
 * Approve, as a one-second press and hold: a tap that lands on the card as it appears,
 * or a touch that passes through, must never approve root. The fill runs the length of
 * the hold and snaps back if you let go, slide off, or the touch is cancelled.
 *
 * A touch the system marks as passing under another app's window
 * (`FLAG_WINDOW_IS_OBSCURED`/`PARTIALLY_OBSCURED`) does not start a hold, so an overlay
 * cannot steer one.
 *
 * TalkBack: double-tap and hold works as the hold does, and the actions menu offers
 * "Approve as root" — a deliberate choice from a menu, not a stray tap.
 */
@Composable
private fun HoldToApprove(askId: String, enabled: Boolean, busy: Boolean, onApproved: () -> Unit) {
    val colors = tgx
    val progress = remember(askId) { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current
    val approve by rememberUpdatedState(onApproved)
    var holding by remember(askId) { mutableStateOf(false) }
    var obscured by remember(askId) { mutableStateOf(false) }

    // Back to empty when it can be held again — after an approval that failed, say.
    LaunchedEffect(askId, enabled) { if (enabled) progress.snapTo(0f) }

    val label = when {
        busy -> "Approving…"
        holding -> "Keep holding…"
        else -> "Hold to approve"
    }
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Metrics.AskButtonHeight)
            .clip(Pill)
            .background(colors.orangeCont)
            .drawBehind {
                drawRect(colors.orange.copy(alpha = 0.35f), size = Size(size.width * progress.value, size.height))
            }
            .semantics(mergeDescendants = true) {
                role = Role.Button
                contentDescription = "Approve as root. Press and hold for one second."
                stateDescription = label
                if (!enabled) disabled()
                customActions = listOf(
                    CustomAccessibilityAction("Approve as root") {
                        if (enabled) approve()
                        enabled
                    },
                )
            }
            .pointerInput(askId, enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val flags = currentEvent.motionEvent?.flags ?: 0
                    if (flags and (MotionEvent.FLAG_WINDOW_IS_OBSCURED or MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED) != 0) {
                        obscured = true
                        return@awaitEachGesture
                    }
                    obscured = false
                    down.consume()
                    holding = true
                    val fill = scope.launch {
                        progress.snapTo(0f)
                        progress.animateTo(1f, tween(SUDO_HOLD_MILLIS, easing = LinearEasing))
                        holding = false
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        approve()
                    }
                    waitForUpOrCancellation()
                    if (fill.isActive) {
                        fill.cancel()
                        holding = false
                        scope.launch { progress.animateTo(0f, tween(150)) }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge, color = colors.orange)
    }
    if (obscured) {
        Text(
            "Another app is drawn over TGXCode, so the hold was ignored. Close it and hold again.",
            style = MaterialTheme.typography.bodySmall,
            color = tgx.red,
        )
    }
}
