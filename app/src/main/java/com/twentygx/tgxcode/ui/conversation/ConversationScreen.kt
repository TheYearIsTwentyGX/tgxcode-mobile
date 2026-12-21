package com.twentygx.tgxcode.ui.conversation

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.DragInteraction
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListLayoutInfo
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import com.twentygx.tgxcode.data.model.ImageAnchor
import com.twentygx.tgxcode.data.model.PermissionRequestBody
import com.twentygx.tgxcode.data.model.earlierStartFor
import com.twentygx.tgxcode.data.model.PrDetail
import com.twentygx.tgxcode.data.repo.Conversation
import com.twentygx.tgxcode.ui.common.EmptyState
import com.twentygx.tgxcode.ui.common.PrGlyph
import com.twentygx.tgxcode.ui.common.PreviewChip
import com.twentygx.tgxcode.ui.common.prFade
import com.twentygx.tgxcode.ui.common.prLookOf
import com.twentygx.tgxcode.ui.common.prTint
import com.twentygx.tgxcode.ui.tasks.TaskActions
import com.twentygx.tgxcode.ui.theme.Metrics
import com.twentygx.tgxcode.ui.theme.TgxType
import com.twentygx.tgxcode.ui.theme.tgx

/**
 * The one screen that is not a plain scroller: a scrolling log, a pinned ask slot,
 * and a pinned composer.
 */
@Composable
fun ConversationScreen(
    conversation: Conversation?,
    expandedTools: Set<String>,
    /** The "Expand thinking" setting: how a thinking block opens until it is tapped. */
    thinkingExpanded: Boolean = true,
    onToggleTool: (String) -> Unit,
    draft: String,
    onDraftChanged: (String) -> Unit,
    mode: String,
    modes: List<String>,
    onModeChanged: (String) -> Unit,
    sending: Boolean,
    answering: Boolean,
    nowMillis: Long,
    onSend: () -> Unit,
    onStop: () -> Unit,
    onAnswer: (PermissionRequestBody) -> Unit,
    onLoadAll: () -> Unit,
    /** Hand a pull request's URL to whatever opens links. */
    onOpenUrl: (String) -> Unit = {},
    modifier: Modifier = Modifier,
    starting: Boolean = false,
    /** Absent only in a preview; a real conversation always has one. */
    suggestionActions: TaskActions? = null,
    acting: Set<String> = emptySet(),
    controls: ComposerControls = ComposerControls(),
    userActions: UserTurnActions? = null,
    onDropQueued: (String) -> Unit = {},
    onMoveQueued: (String, Int) -> Unit = { _, _ -> },
    /** Load the stretch above the window: from a turn offset, or null for the next few turns. */
    onLoadEarlier: (Long?) -> Unit = { onLoadAll() },
    /** Open the transcript of the subagent a tool call spawned. */
    onOpenAgent: ((toolUseId: String, title: String?) -> Unit)? = null,
    turnsOpen: Boolean = false,
    onTurnsOpenChanged: (Boolean) -> Unit = {},
    /** This session's scheduled messages, for the strip above the composer. */
    later: List<com.twentygx.tgxcode.data.model.LaterMessage> = emptyList(),
    onOpenLater: () -> Unit = {},
    /** This session's messages waiting for the bridge. */
    outbox: List<com.twentygx.tgxcode.data.compose.OutboxItem> = emptyList(),
    onRetryOutbox: () -> Unit = {},
    onEditQueued: (com.twentygx.tgxcode.data.compose.OutboxItem) -> Unit = {},
    /** Where an image appeared, from the Images sheet's Jump to message; taken once. */
    jumpToAnchor: ImageAnchor? = null,
    onAnchorTaken: () -> Unit = {},
    /** A passing line for the snackbar — a jump that has nowhere to land. */
    onNotice: (String) -> Unit = {},
    /** Answers a sudo ask; absent only in a preview. */
    sudo: SudoActions? = null,
    /** Answers a secret ask; absent only in a preview. */
    secret: SecretActions? = null,
    /** The session's dev servers that answer as HTTP, for the header. */
    previewPorts: List<Int> = emptyList(),
    onPreview: (Int) -> Unit = {},
    /** "Haptic tick while Claude writes": a light tick as new text or events arrive. */
    hapticTick: Boolean = false,
) {
    if (conversation == null) {
        // A just-created session is not readable until Claude Code has written its
        // transcript — a few seconds. Saying "Starting…" is the difference between a
        // wait that looks deliberate and one that looks broken.
        if (starting) {
            EmptyState(
                headline = "Starting the session…",
                detail = "It appears here as soon as it writes its first line.",
                modifier = modifier,
            )
        } else {
            EmptyState("Loading…", modifier = modifier)
        }
        return
    }

    val listState = rememberLazyListState()
    var queueOpen by rememberSaveable(conversation.sessionId) { mutableStateOf(false) }

    /**
     * LazyColumn row space, named once.
     *
     * The "load all" button is row 0 when it exists, so event *i* is row
     * *i + headerCount* — and because every open uses `tail = 120`, the header is
     * present in the ordinary case, not the exotic one. A target computed as
     * `events.lastIndex` therefore lands one event short of the end, every single
     * time. Hence a val, rather than a `+ 1` at each use site to get wrong.
     */
    val headerCount = if (conversation.hasEarlier) 1 else 0
    val rowCount = headerCount + conversation.events.size

    /**
     * Whether we are following the end of the transcript.
     *
     * Separating this *intent* from the proximity test below is the whole fix.
     * mobile.js only ever needs the proximity test, because a div is already at the
     * top when it appears and `scrollTop = scrollHeight` always works. A LazyColumn has
     * to be told — and "am I near the end?" cannot answer "should I go there in the
     * first place?", because on a fresh open we are as far from the end as it is
     * possible to be, and that is exactly when we must move.
     *
     * `rememberSaveable`, keyed on the session: rotating while reading back through
     * history must not be answered by a jump to the end. A different session id
     * re-arms it. Process death rebuilds this screen from scratch and re-arms it too,
     * which is the wanted behaviour there — the tail it refetches may not be the one
     * the position was saved against.
     */
    var pinned by rememberSaveable(conversation.sessionId) { mutableStateOf(true) }

    /**
     * The event that was oldest before "load all" ran, so the transcript can grow
     * *upward* from where you were reading. See the button below.
     */
    var resumeAt by rememberSaveable(conversation.sessionId) { mutableStateOf<String?>(null) }

    /** Where the window began when [resumeAt] was set; a change is what says the load landed. */
    var resumeFrom by rememberSaveable(conversation.sessionId) { mutableStateOf(-1L) }

    /** A turn picked in the turn sheet, to scroll to once it is loaded. */
    var jumpTo by rememberSaveable(conversation.sessionId) { mutableStateOf<String?>(null) }

    /** Where [jumpTo] lands if it never turns up as a row: its turn. Set with an anchor. */
    var jumpFallback by remember(conversation.sessionId) { mutableStateOf<String?>(null) }

    val nearEndSlopPx = with(LocalDensity.current) { Metrics.StickToBottomSlop.roundToPx() }
    val distanceFromEnd by remember { derivedStateOf { listState.layoutInfo.distanceFromEnd() } }

    /**
     * A drag is the one unambiguous "I am reading, leave me alone" — it is what stops a
     * tool result landing mid-sentence from yanking the transcript to the end. The
     * fling that follows needs no signal of its own; the pin is already off. And a
     * programmatic scroll emits nothing here, which is what makes this safe: only
     * gestures reach the scrollable's interaction source.
     */
    LaunchedEffect(listState) {
        listState.interactionSource.interactions.collect { interaction ->
            if (interaction is DragInteraction.Start) pinned = false
        }
    }

    /**
     * …and coming to rest near the end re-arms it.
     *
     * [Metrics.StickToBottomSlop] earns its 120.dp here rather than in the test below.
     * This is the forgiving question — "did you mean to be at the bottom?" — where
     * mobile.js's own tolerance applies and where being generous costs nothing. Waiting
     * for the scroll to settle lets a fling that ends near the bottom re-pin without
     * rubber-banding out from under the finger. (It was previously compared against
     * *pixels*, which made it about 40dp on a 3x phone.)
     */
    LaunchedEffect(listState) {
        snapshotFlow { listState.isScrollInProgress }.collect { scrolling ->
            if (!scrolling && distanceFromEnd <= nearEndSlopPx) pinned = true
        }
    }

    /**
     * Assert the pin against the layout, not against `events.size`.
     *
     * Three deliberate choices, each of them a bug that was in here:
     *
     * - **`requestScrollToItem`, not `scrollToItem`.** It is applied by whichever
     *   measure pass comes next instead of racing the first one, so it lands whether
     *   this effect runs before the LazyColumn has ever been measured or after. Which
     *   of those happens is genuinely undefined, and it is why a session opened at the
     *   top only *sometimes*.
     * - **Keyed on the layout, not the event count.** A tool result patches a row in
     *   place, so `events.size` does not change when the transcript grows under it; and
     *   the keyboard and the ask slot shrink the viewport without touching the events at
     *   all. All three move the end away from us and none of them changes a count.
     * - **`rows - 1`, in row space.** See [headerCount].
     *
     * It takes two steps because a row anchor cannot express "the bottom". Landing on a
     * row positions its *top*, and a LazyColumn only back-fills to the end when the
     * remaining content is shorter than the viewport. A final assistant message three
     * screens tall — routine here — would therefore be anchored two screens from its
     * end, which is the same complaint in a smaller shape. So: jump to the row when it
     * is not in the layout at all, then close the exact remainder. That reaches the
     * same place `mobile.js` does with `scrollTop = scrollHeight`.
     *
     * It cannot spin, because each step strictly reduces the distance and neither can
     * reintroduce it: the jump puts the newest row into the layout, and the nudge
     * consumes exactly the overhang it was given. If the list is already at its true
     * end the nudge consumes nothing, the distance does not change, and `snapshotFlow`
     * does not re-emit an unchanged value.
     */
    val rows by rememberUpdatedState(rowCount)
    LaunchedEffect(listState) {
        snapshotFlow {
            // Int.MIN_VALUE is "not following". Everything else is how far the end sits
            // below the fold, which is what both branches want — and folding it into
            // one value is what makes an appended event and a shrinking viewport both
            // re-fire.
            if (pinned && rows > 0) distanceFromEnd else Int.MIN_VALUE
        }.collect { overhang ->
            when {
                // Not in the layout: nothing measured yet, or it is somewhere below.
                overhang == Int.MAX_VALUE -> listState.requestScrollToItem(rows - 1)
                // On screen, but running off the bottom.
                overhang > 0 -> listState.scrollBy(overhang.toFloat())
            }
        }
    }

    /**
     * Land the replacement transcript on the event you were reading.
     *
     * `indexById` is already the id → row lookup the repository keeps for patching
     * tools; this is its second customer.
     */
    LaunchedEffect(resumeAt, rowCount, conversation.windowStart) {
        val id = resumeAt ?: return@LaunchedEffect
        // Only once the earlier stretch has landed: the window start moving says so for
        // a turn window, and `truncated` going null for a `?tail=` cut.
        val landed = if (conversation.turns.isNotEmpty()) {
            conversation.windowStart != resumeFrom
        } else {
            conversation.truncated == null
        }
        if (!landed) return@LaunchedEffect
        conversation.indexById[id]?.let { at -> listState.requestScrollToItem(at + headerCount) }
        // Cleared either way. If the boundary event is somehow not in the replacement
        // there is nothing to return to, and a request that can never be satisfied
        // should not outlive the load that made it.
        resumeAt = null
    }

    /**
     * An image's occurrence, from the Images sheet. In hand: straight there. Above the
     * window: load from the turn it sits in — the only kind of offset `/range` takes —
     * and let [jumpTo] land it once it arrives. The same path the turn sheet takes.
     */
    LaunchedEffect(jumpToAnchor) {
        val anchor = jumpToAnchor ?: return@LaunchedEffect
        onAnchorTaken()
        // A search hit names an event the app may not draw as a row; its turn is.
        jumpFallback = anchor.turnId
        if (anchor.id in conversation.indexById) {
            jumpTo = anchor.id
            return@LaunchedEffect
        }
        // The turn is in hand, so the event would have been: it is not coming.
        if (anchor.turnId != null && anchor.turnId in conversation.indexById) {
            jumpTo = anchor.turnId
            return@LaunchedEffect
        }
        val from = earlierStartFor(anchor, conversation.turns, conversation.windowStart)
        when {
            from != null -> {
                jumpTo = anchor.id
                onLoadEarlier(from)
            }
            // A `?tail=` cut from a bridge with no turn index: load it all.
            conversation.turns.isEmpty() && conversation.hasEarlier -> {
                jumpTo = anchor.id
                onLoadEarlier(null)
            }
            else -> onNotice("That message is not in the loaded transcript.")
        }
    }

    /**
     * The newest event when the pin came off, so the jump button can count what
     * landed below since. An id rather than a count: loading earlier turns grows the
     * list at the top, and a count would call all of that "new".
     */
    var lastSeenId by rememberSaveable(conversation.sessionId) { mutableStateOf<String?>(null) }
    LaunchedEffect(pinned) {
        lastSeenId = if (pinned) null else conversation.events.lastOrNull()?.id
    }
    val newEvents = lastSeenId?.let { id ->
        conversation.indexById[id]?.let { conversation.events.lastIndex - it }
    } ?: 0
    val showJump by remember { derivedStateOf { !pinned && distanceFromEnd > nearEndSlopPx } }

    /** A jump lands once its turn is in hand — straight away if it already was. */
    LaunchedEffect(jumpTo, rowCount) {
        val id = jumpTo ?: return@LaunchedEffect
        val at = conversation.indexById[id]
            ?: jumpFallback?.let { conversation.indexById[it] }
            ?: return@LaunchedEffect
        pinned = false
        listState.requestScrollToItem(at + headerCount)
        jumpTo = null
        jumpFallback = null
    }

    // Quote in reply: append to the draft, then put the caret in the composer.
    val currentDraft by rememberUpdatedState(draft)
    val composerFocus = remember { FocusRequester() }
    var focusComposer by remember { mutableStateOf(0) }
    val quoteInReply = remember<(String) -> Unit> {
        { message ->
            onDraftChanged(quoteIntoDraft(currentDraft, message))
            focusComposer++
        }
    }
    LaunchedEffect(focusComposer) {
        if (focusComposer == 0) return@LaunchedEffect
        // The field is composed already; this only waits for the draft to land in it.
        try {
            composerFocus.requestFocus()
        } catch (_: IllegalStateException) {
            // Not attached (the screen is going away): nothing to focus.
        }
    }

    // Announce a change of state to TalkBack, never the state a session opened in.
    val view = LocalView.current
    val status = StatusSnapshot(
        working = conversation.runner?.isWorking == true,
        askKey = conversation.ask?.requestId
            ?: conversation.sudoAsk?.id
            ?: conversation.secretAsk?.id,
    )
    var lastStatus by remember(conversation.sessionId) { mutableStateOf<StatusSnapshot?>(null) }
    LaunchedEffect(status) {
        statusAnnouncement(lastStatus, status)?.let { view.announceForAccessibility(it) }
        lastStatus = status
    }

    // Light ticks as Claude writes, if asked for. The first mark is the session as it
    // opened, so what was already there never ticks.
    val haptics = LocalHapticFeedback.current
    val ticks = remember(conversation.sessionId) { TickLimiter() }
    var lastMark by remember(conversation.sessionId) { mutableStateOf<TranscriptMark?>(null) }
    val mark = transcriptMark(conversation.events)
    LaunchedEffect(mark, hapticTick) {
        if (hapticTick && transcriptAdvanced(lastMark, mark) && ticks.tryTick(System.currentTimeMillis())) {
            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
        lastMark = mark
    }

    Column(modifier.fillMaxSize()) {
        // The project's colour, as a rule under the top bar — enough to know which
        // checkout this is at a glance, and nothing at all when it has none.
        com.twentygx.tgxcode.ui.theme.projectAccent(conversation.summary.cwd ?: conversation.summary.projectCwd)?.let {
            androidx.compose.foundation.layout.Box(
                Modifier.fillMaxWidth().height(2.dp).background(it),
            )
        }
        HeaderChips(conversation.prs, onOpenUrl, previewPorts, onPreview)
        ChecklistBar(conversation.checklist, conversation.sessionId)

        Box(Modifier.weight(1f).fillMaxWidth()) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
            ) {
                if (conversation.hasEarlier) {
                    item(key = "load-all") {
                        TextButton(
                            onClick = {
                                // Tapping this says "I want to read what came before", so
                                // drop the pin and remember where we are. Answering a
                                // request for history with a jump to the end is the exact
                                // opposite of it — and when the button goes, LazyColumn
                                // has nothing left to anchor on and lands at the very top.
                                pinned = false
                                resumeAt = conversation.events.firstOrNull()?.id
                                resumeFrom = conversation.windowStart
                                onLoadEarlier(null)
                            },
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                        ) {
                            val earlier = conversation.earlierTurns
                            Text(
                                when {
                                    conversation.turns.isEmpty() ->
                                        "${conversation.truncated?.dropped ?: 0} earlier events — load all"
                                    earlier > 0 ->
                                        "$earlier earlier turn${if (earlier == 1) "" else "s"} — load more"
                                    else -> "Load the start of the conversation"
                                },
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                items(
                    count = conversation.events.size,
                    key = { conversation.events[it].id },
                    contentType = { conversation.events[it]::class.simpleName },
                ) { index ->
                    val event = conversation.events[index]
                    CompositionLocalProvider(LocalQuoteInReply provides quoteInReply) {
                        EventItem(
                            event = event,
                            expanded = event.id in expandedTools,
                            thinkingExpanded = thinkingExpanded,
                            onToggleTool = onToggleTool,
                            suggestions = suggestionActions?.let {
                                SuggestionSlot(
                                    sessionId = conversation.sessionId,
                                    decisions = conversation.suggestions,
                                    acting = acting,
                                    actions = it,
                                )
                            },
                            userActions = userActions,
                            onOpenAgent = onOpenAgent,
                        )
                    }
                }
            }

            JumpToLatest(
                visible = showJump,
                newEvents = newEvents,
                working = conversation.runner?.isWorking == true,
                onClick = { pinned = true },
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }

        // Its own slot above the permission one: both can be up at once.
        val sudoAsk = conversation.sudoAsk
        if (sudoAsk != null && sudo != null) {
            SudoCard(sudoAsk, sudo, Modifier.padding(10.dp), nowMillis = nowMillis)
        } else if (conversation.ask == null) {
            conversation.sudoOutcome?.let { SudoOutcomeLine(it) }
        }

        // Its own slot too: it is answered to `/api/secrets`, never to `/permission`.
        val secretAsk = conversation.secretAsk
        if (secretAsk != null && secret != null) {
            SecretCard(secretAsk, secret, Modifier.padding(10.dp), nowMillis = nowMillis)
        } else if (conversation.ask == null) {
            conversation.secretOutcome?.let { SudoOutcomeLine(it) }
        }

        AskSlot(
            ask = conversation.ask,
            lastOutcome = conversation.lastOutcome,
            nowMillis = nowMillis,
            busy = answering,
            onAnswer = onAnswer,
        )

        LaterStrip(later, onOpenLater)
        OutboxStrip(outbox, onRetryOutbox, onEditQueued)

        Composer(
            text = draft,
            onTextChanged = onDraftChanged,
            mode = mode,
            modes = modes,
            onModeChanged = onModeChanged,
            runner = conversation.runner,
            sending = sending,
            onSend = onSend,
            onStop = onStop,
            modifier = Modifier.imePadding().navigationBarsPadding(),
            controls = controls.copy(onOpenQueue = { queueOpen = true }),
            focusRequester = composerFocus,
        )
    }

    if (turnsOpen) {
        TurnSheet(
            conversation = conversation,
            onPick = { mark ->
                onTurnsOpenChanged(false)
                jumpTo = mark.id
                // Not in hand: load from that turn down to the window, then land on it.
                if (mark.id !in conversation.indexById && mark.offset < conversation.windowStart) {
                    onLoadEarlier(mark.offset)
                }
            },
            onDismiss = { onTurnsOpenChanged(false) },
        )
    }

    if (queueOpen) {
        QueueSheet(
            queue = conversation.runner?.queue.orEmpty(),
            onDrop = onDropQueued,
            onMove = onMoveQueued,
            onDismiss = { queueOpen = false },
        )
    }
}

/**
 * How far the end of the transcript sits below the fold, in pixels: 0 or negative when
 * the newest event's last line is on screen.
 *
 * [Int.MAX_VALUE] when the newest event is not in the layout at all — either nothing has
 * been measured yet, or it is below the viewport. Both mean the same thing to every
 * caller, and getting that case backwards is the bug this screen had: the previous
 * version answered "we are already at the end" for an unmeasured list, so the check
 * passed, nothing scrolled, and with the event count unchanged nothing ever asked again.
 * An unmeasured list is not at the end. There is a scroll to do.
 *
 * `internal` rather than `private` so the arithmetic can be unit-tested; both interfaces
 * are four members wide and trivial to fake.
 */
internal fun LazyListLayoutInfo.distanceFromEnd(): Int {
    val last = visibleItemsInfo.lastOrNull() ?: return Int.MAX_VALUE
    if (last.index < totalItemsCount - 1) return Int.MAX_VALUE
    return last.offset + last.size - viewportEndOffset
}

/**
 * The header's chips: this session's dev servers, then what it has left on GitHub, one
 * chip per pull request.
 *
 * **Per PR, not the session's aggregate** — that is the whole difference between this
 * surface and a Sessions row. A row has space for one glyph and folds a session's set
 * down to whichever most needs attention; here there is room to say what became of
 * each, so each carries its own status and its own colour. Mirrors `.conv-sub .pr`.
 *
 * A sub-bar rather than something in the top app bar, and rather than a row in the
 * transcript. The bar is a fixed-height container, so a two-line title with a chip row
 * under it clips — silently, which is the worst kind: the chips would simply not be
 * there on exactly the sessions with the longest titles. And a chip inside the
 * `LazyColumn` would scroll away, which is not what a sub-header does.
 *
 * Scrolls sideways instead of wrapping: ten PRs will not fit, and the transcript must
 * not lose height to make them.
 */
@Composable
private fun HeaderChips(
    prs: List<PrDetail>,
    onOpenUrl: (String) -> Unit,
    previewPorts: List<Int>,
    onPreview: (Int) -> Unit,
) {
    if (prs.isEmpty() && previewPorts.isEmpty()) return

    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLow)
            .horizontalScroll(rememberScrollState())
            // No vertical padding: each chip's own 44dp tap target already sets the
            // bar's height, and this is height taken off the transcript.
            .padding(horizontal = Metrics.ScreenPadding),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // First, so ten pull requests cannot push them off the edge.
        previewPorts.forEach { port ->
            PreviewChip(port, onClick = { onPreview(port) }, modifier = Modifier.padding(end = 12.dp))
        }
        prs.forEach { pr ->
            val look = prLookOf(pr.status)
            Row(
                Modifier
                    .heightIn(min = Metrics.TouchTarget)
                    .clickable { onOpenUrl(pr.url) }
                    .padding(end = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                PrGlyph(look = look, contentDescription = null, size = 13.dp)
                Text(
                    "PR #${pr.number}",
                    style = TgxType.mono12,
                    color = prTint(look).copy(alpha = prFade(look)),
                    modifier = Modifier.padding(start = 5.dp),
                )
            }
        }
    }
    HorizontalDivider(color = tgx.outlineSoft)
}
