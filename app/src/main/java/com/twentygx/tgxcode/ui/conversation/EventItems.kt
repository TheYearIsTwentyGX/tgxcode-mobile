package com.twentygx.tgxcode.ui.conversation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.twentygx.tgxcode.core.toolDisplayText
import com.twentygx.tgxcode.data.model.AgentDoneEvent
import com.twentygx.tgxcode.data.model.AssistantEvent
import com.twentygx.tgxcode.data.model.CompactEvent
import com.twentygx.tgxcode.data.model.HandoffEvent
import com.twentygx.tgxcode.data.model.OrchestratorInboxEvent
import com.twentygx.tgxcode.data.model.OrchestratorMessageEvent
import com.twentygx.tgxcode.data.model.PeerMessageEvent
import com.twentygx.tgxcode.data.model.SuggestionDecision
import com.twentygx.tgxcode.data.model.SuggestionEvent
import com.twentygx.tgxcode.data.model.SystemEvent
import com.twentygx.tgxcode.data.model.ThinkingEvent
import com.twentygx.tgxcode.data.model.ToolEvent
import com.twentygx.tgxcode.data.model.TranscriptEvent
import com.twentygx.tgxcode.data.model.UserEvent
import com.twentygx.tgxcode.ui.markdown.MarkdownText
import com.twentygx.tgxcode.ui.markdown.userMarkdown
import com.twentygx.tgxcode.ui.tasks.TaskActions
import com.twentygx.tgxcode.ui.tasks.TaskCard
import com.twentygx.tgxcode.ui.theme.Metrics
import com.twentygx.tgxcode.ui.theme.Radius
import com.twentygx.tgxcode.ui.theme.TgxType
import com.twentygx.tgxcode.ui.theme.UserBubbleShape
import com.twentygx.tgxcode.ui.theme.tgx

/**
 * Everything an inline suggestion needs that the event itself cannot supply.
 *
 * [sessionId] most of all: a `suggestion` event knows only the tail it arrived on, so
 * the id every decision route takes has to come from the screen. This is
 * `taskSessionId` in `web/app.js:2039`, made explicit.
 */
data class SuggestionSlot(
    val sessionId: String,
    val decisions: Map<String, SuggestionDecision>,
    val acting: Set<String>,
    val actions: TaskActions,
)

/**
 * Doing one of your own earlier turns over, from its long-press menu.
 *
 * **Edit and resend** puts the text back to send as the next turn; nothing is undone.
 * **Edit and branch** sends the edit to a *copy* cut back to just before that turn.
 */
data class UserTurnActions(
    val onEditResend: (UserEvent) -> Unit,
    val onEditBranch: (UserEvent) -> Unit,
)

/** Dispatch. An unknown kind renders nothing, matching mobile.js. */
@Composable
fun EventItem(
    event: TranscriptEvent,
    expanded: Boolean,
    onToggleTool: (String) -> Unit,
    modifier: Modifier = Modifier,
    suggestions: SuggestionSlot? = null,
    userActions: UserTurnActions? = null,
    onOpenAgent: ((toolUseId: String, title: String?) -> Unit)? = null,
    thinkingExpanded: Boolean = true,
) {
    val padded = modifier
        .fillMaxWidth()
        .padding(horizontal = Metrics.ScreenPadding)
        .padding(bottom = 14.dp)

    when (event) {
        is UserEvent -> UserBubble(event, padded, userActions, expanded) { onToggleTool(event.id) }
        is AssistantEvent -> {
            val text = event.text.orEmpty()
            MessageActions(
                markdown = text,
                modifier = padded,
                selectable = { MarkdownText(text) },
            ) {
                MarkdownText(text, Modifier.fillMaxWidth())
            }
        }
        // [expanded] is "the reader tapped it", which for thinking means "the other way
        // from the setting" — one set, so it survives scrolling like a tool's does.
        is ThinkingEvent -> ThinkingBlock(
            event,
            open = thinkingOpen(thinkingExpanded, expanded),
            onToggle = { onToggleTool(event.id) },
            modifier = padded,
        )
        is ToolEvent -> ToolRow(
            event,
            expanded,
            { onToggleTool(event.id) },
            padded,
            // Only a call that spawned an agent with a transcript on disk has
            // anywhere to go; a background shell reports through the same field.
            onOpenAgent = onOpenAgent?.takeIf { event.agent?.hasTranscript == true }?.let { open ->
                { open(event.id, event.agent?.description ?: event.agent?.agentType) }
            },
        )
        is SystemEvent -> SystemChip(event, padded)
        is AgentDoneEvent -> {
            val text = "Subagent ${event.status ?: "finished"}" +
                (event.summary?.takeIf { it.isNotBlank() }?.let { " — ${toolDisplayText(it)}" } ?: "")
            val toolUseId = event.toolUseId
            if (onOpenAgent != null && event.hasTranscript && toolUseId != null) {
                CentredNote(
                    "$text · open ›",
                    padded.clickable { onOpenAgent(toolUseId, event.summary) },
                    color = MaterialTheme.colorScheme.primary,
                )
            } else {
                CentredNote(text, padded)
            }
        }
        is PeerMessageEvent -> FromElsewhere(
            heading = "Message from ${event.fromName ?: event.from ?: "another session"}",
            text = event.text.orEmpty(),
            modifier = padded,
        )
        is HandoffEvent -> FromElsewhere(
            heading = "Handed over from " +
                (event.fromTitle ?: "another session") +
                (event.fromProject?.let { " · $it" } ?: ""),
            text = listOfNotNull(event.title, event.text).joinToString("\n\n"),
            modifier = padded,
        )
        // The bridge waking an idle orchestrator, not anybody typing: one muted line.
        is OrchestratorInboxEvent -> CentredNote(
            com.twentygx.tgxcode.ui.orchestrator.inboxNudgeText(event.count, event.counts, event.summary),
            padded,
        )
        is OrchestratorMessageEvent -> FromElsewhere(
            heading = "From your orchestrator" + (event.fromTitle?.let { ", $it" } ?: ""),
            text = event.text.orEmpty(),
            modifier = padded,
        )
        // The event carries its own text, but the web client discards it and says
        // this instead — what matters is that it happened, not what was dropped.
        is CompactEvent -> CentredNote("Conversation compacted", padded)

        // The desktop lifts these out of the stream and draws them in a panel beside
        // the transcript; there is no beside on a phone, so they stay where they
        // happened. The Tasks tab is the collected view.
        //
        // Reuses the tool-expansion set: both are "a row the reader chose to open",
        // and one set means an offer cannot be open on one screen and shut on another.
        is SuggestionEvent -> suggestions?.let { slot ->
            TaskCard(
                task = event.toTask(slot.sessionId, slot.decisions[event.id]),
                expanded = expanded,
                busy = event.id in slot.acting,
                onToggle = { onToggleTool(event.id) },
                actions = slot.actions,
                modifier = padded,
            )
        } ?: Unit

        else -> Unit
    }
}

/**
 * A blue bubble, indented from the left, with one flat corner pointing at the
 * sender. Text is drawn as [UserText] draws it; attached images are under it, files
 * listed.
 */
@Composable
private fun UserBubble(
    event: UserEvent,
    modifier: Modifier = Modifier,
    actions: UserTurnActions? = null,
    /** The reader opened a folded prompt. Keyed by event id, in the set tools use. */
    unfolded: Boolean = false,
    onToggleFold: () -> Unit = {},
) {
    // An origin that is not `human` means an agent sent this, which the prefix says
    // — otherwise the transcript reads as if the user typed it.
    val text = event.displayText()
    // Only your own turns can be done over: a peer's message or an agent's prompt is
    // not a turn `fromUuid` will cut at, and resending it would put words in your mouth.
    val extra = if (actions != null && event.fromHuman) {
        listOf(
            MessageAction("Edit and resend") { actions.onEditResend(event) },
            MessageAction("Edit and branch") { actions.onEditBranch(event) },
        )
    } else {
        emptyList()
    }

    Row(modifier, horizontalArrangement = Arrangement_End) {
        MessageActions(
            markdown = text,
            modifier = Modifier.padding(start = 28.dp),
            extra = extra,
            selectable = { UserText(text) },
        ) {
            Column(
                Modifier
                    .background(tgx.blueCont, UserBubbleShape)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
            ) {
                // Empty for a message that was only files.
                if (text.isNotEmpty()) FoldedPrompt(text, unfolded, onToggleFold)
                MessageAttachments(
                    images = event.images,
                    files = event.files,
                    modifier = if (text.isNotEmpty()) Modifier.padding(top = 6.dp) else Modifier,
                )
            }
        }
    }
}

/**
 * What you typed: markdown when there is formatting in it, otherwise the characters
 * exactly as sent. No fill-width, so the bubble still hugs a short message.
 */
@Composable
private fun UserText(text: String) {
    val markdown = remember(text) { userMarkdown(text) }
    if (markdown == null) {
        Text(text, style = MaterialTheme.typography.bodyMedium)
    } else {
        MarkdownText(markdown, keepLineBreaks = true)
    }
}

/**
 * [UserText], clipped to about twelve lines with a fade and a Show more toggle when
 * [shouldFoldPrompt] says it is long. A short prompt is drawn exactly as before.
 */
@Composable
private fun FoldedPrompt(text: String, unfolded: Boolean, onToggle: () -> Unit) {
    val fold = remember(text) { shouldFoldPrompt(text) }
    if (!fold) {
        UserText(text)
        return
    }
    val bubble = tgx.blueCont
    Column {
        Box(
            if (unfolded) Modifier else Modifier
                .heightIn(max = FOLDED_PROMPT_HEIGHT)
                .clipToBounds()
                .drawWithContent {
                    drawContent()
                    drawRect(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, bubble),
                            startY = size.height - FADE_HEIGHT.toPx(),
                            endY = size.height,
                        ),
                    )
                },
        ) { UserText(text) }
        Text(
            if (unfolded) "Show less" else "Show more",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier
                .clickable(
                    onClickLabel = if (unfolded) "Show less of this message" else "Show the whole message",
                    onClick = onToggle,
                )
                .heightIn(min = Metrics.TouchTarget)
                .padding(top = 10.dp),
        )
    }
}

private val FOLDED_PROMPT_HEIGHT = 240.dp
private val FADE_HEIGHT = 48.dp

private val Arrangement_End = androidx.compose.foundation.layout.Arrangement.End

/**
 * Whether a thinking block is open: the "Expand thinking" setting, flipped if the
 * reader has tapped this block.
 */
fun thinkingOpen(expandByDefault: Boolean, toggled: Boolean): Boolean = expandByDefault != toggled

/**
 * Italic, faint, behind a left rule. Deliberately not markdown.
 *
 * Folded, it is one line — so a long transcript with the setting off lays out no
 * thinking text at all, only the preview.
 */
@Composable
private fun ThinkingBlock(
    event: ThinkingEvent,
    open: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val rule = tgx.outlineSoft
    val text = event.text.orEmpty()
    Column(
        modifier
            .clickable(onClickLabel = if (open) "Fold thinking" else "Show thinking", onClick = onToggle)
            .drawBehind {
                drawRect(rule, Offset.Zero, Size(2.dp.toPx(), size.height))
            }
            .padding(start = 10.dp),
    ) {
        if (open) {
            Text(text, style = TgxType.thinking, color = tgx.textFaint)
        } else {
            Text(
                "Thinking ▸ " + firstLine(text.trimStart(), 120),
                style = TgxType.thinking,
                color = tgx.textFaint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/**
 * A system line. Red when it is an error.
 *
 * Rendered as plain text rather than through the markdown block renderer: the web
 * client uses its *inline* pass here, so a line beginning with `#` is a line
 * beginning with `#`, not an H1 in the middle of a conversation.
 */
@Composable
private fun SystemChip(event: SystemEvent, modifier: Modifier = Modifier) {
    Box(
        modifier
            .background(tgx.s1, RoundedCornerShape(Radius.Sm))
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            toolDisplayText(event.text.orEmpty()),
            style = TgxType.mono125,
            color = if (event.isError) tgx.red else tgx.textMuted,
        )
    }
}

@Composable
private fun CentredNote(
    text: String,
    modifier: Modifier = Modifier,
    color: androidx.compose.ui.graphics.Color = tgx.textFaint,
) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
        color = color,
        textAlign = TextAlign.Center,
        modifier = modifier,
    )
}

/**
 * A message that came from another session — over the peer socket, or as a handoff.
 *
 * On the left and in a card, not in the blue bubble: the bubble means "you typed this",
 * and a transcript that drew another session's words there would read as though you had.
 */
@Composable
private fun FromElsewhere(heading: String, text: String, modifier: Modifier = Modifier) {
    Column(
        modifier
            .padding(end = 28.dp)
            .background(tgx.s2, RoundedCornerShape(Radius.Lg))
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(heading, style = MaterialTheme.typography.labelMedium, color = tgx.peach)
        if (text.isNotBlank()) {
            MessageActions(
                markdown = text,
                modifier = Modifier.padding(top = 4.dp),
                selectable = { MarkdownText(text) },
            ) { MarkdownText(text, Modifier.fillMaxWidth()) }
        }
    }
}

/**
 * The single biggest departure from the desktop: a tool call is **one tappable
 * line**, not an inline block.
 *
 * The reason is concrete — on a 390px screen an expanded Bash result buries the
 * sentence you opened the phone to read.
 *
 * The row's three parts translate mobile.css's flexbox rules, and getting them
 * backwards is what causes the horizontal-scroll bug its comments describe:
 * the name is `flex: 0 1 auto` (sized by content, shrinks only when it must) and the
 * description is `flex: 1 1 0` (takes the remainder rather than competing for it).
 *
 * Expansion state lives *outside* the event list, in the ViewModel. That is a
 * deliberate improvement on the web client: `patchTool` there replaces the DOM node
 * wholesale, so an expanded tool collapses the instant its result arrives — exactly
 * the moment you wanted to read it. Here the result fills in underneath your finger.
 */
@Composable
private fun ToolRow(
    event: ToolEvent,
    expanded: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenAgent: (() -> Unit)? = null,
) {
    val colors = tgx
    val status = toolStatusChip(event)
    val description = remember(event.id, event.input) { toolDescription(event.input) }

    Column(modifier) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(colors.s1, RoundedCornerShape(Radius.Sm))
                .clickable(onClick = onToggle)
                .heightIn(min = Metrics.ToolRowHeight)
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                toolLabel(event.name),
                style = TgxType.mono125,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            if (description.isNotBlank()) {
                Text(
                    description,
                    style = TgxType.mono125,
                    color = colors.textMuted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f).padding(start = 8.dp),
                )
            } else {
                Box(Modifier.weight(1f))
            }
            if (status.isNotBlank()) {
                Text(
                    status,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (event.isError) colors.red else colors.textFaint,
                    modifier = Modifier.padding(start = 8.dp),
                )
            }
        }

        if (onOpenAgent != null) {
            Text(
                if (event.isRunning) "Watch the subagent ›" else "Open the subagent's transcript ›",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier
                    .clickable(onClick = onOpenAgent)
                    .heightIn(min = Metrics.TouchTarget)
                    .padding(horizontal = 10.dp, vertical = 12.dp),
            )
        }

        if (expanded) {
            // Built only when open: a 1,800-event transcript must never format
            // 1,200 tool bodies nobody looks at.
            val body = remember(event.id, event.status, event.result) { toolBody(event) }
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 4.dp)
                    .background(MaterialTheme.colorScheme.background, RoundedCornerShape(Radius.Sm))
                    .heightIn(max = 320.dp)
                    .horizontalScroll(rememberScrollState())
                    .padding(10.dp),
            ) {
                SelectionContainer {
                    Text(body, style = TgxType.mono12, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
