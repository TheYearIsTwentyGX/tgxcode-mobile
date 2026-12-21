package com.twentygx.tgxcode.ui.bubble

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.LocusIdCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.twentygx.tgxcode.MainActivity
import com.twentygx.tgxcode.TgxApp
import com.twentygx.tgxcode.core.ago
import com.twentygx.tgxcode.data.model.NotificationRow
import com.twentygx.tgxcode.service.RequestedChat
import com.twentygx.tgxcode.service.RequestedConversation
import com.twentygx.tgxcode.ui.common.EmptyState
import com.twentygx.tgxcode.ui.conversation.ConversationScreen
import com.twentygx.tgxcode.ui.conversation.rememberAskCardActions
import com.twentygx.tgxcode.ui.theme.LocalProjectColors
import com.twentygx.tgxcode.ui.theme.TgxCodeTheme
import kotlinx.coroutines.launch

/**
 * The "TGXCode" chat as a bubble: the requested notifications, newest at the bottom,
 * each under its agent's name. Tap one to read that session and reply or answer an ask
 * without leaving what you were doing; the arrow goes back to the feed.
 *
 * Declared `allowEmbedded`, `resizeableActivity` and `documentLaunchMode="always"`, which
 * Android requires of a bubble's activity. Opened full screen it works the same.
 */
class BubbleActivity : ComponentActivity() {

    private var lease: AutoCloseable? = null
    private lateinit var vm: BubbleViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        // The chat's locus, so the system knows the conversation is on screen.
        setLocusContext(LocusIdCompat(RequestedChat.SHORTCUT_ID).toLocusId(), null)
        val container = (application as TgxApp).container
        setContent {
            val theme by container.theme.collectAsStateWithLifecycle()
            TgxCodeTheme(theme) {
                val model: BubbleViewModel = viewModel(factory = BubbleViewModel.Factory(container))
                vm = model
                BubbleScreen(model, onOpenInApp = ::openInApp)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        val container = (application as TgxApp).container
        // The bubble is a screen of the app: while it shows, hold the connection.
        lease = container.repository.acquire()
        container.repository.onForeground()
        container.appScope.launch { container.background.ensureService("bubble opened") }
        if (::vm.isInitialized) vm.setVisible(true)
    }

    override fun onStop() {
        if (::vm.isInitialized) vm.setVisible(false)
        lease?.close()
        lease = null
        super.onStop()
    }

    private fun openInApp(sessionId: String) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .setData(RequestedConversation.sessionUri(sessionId))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

@Composable
private fun BubbleScreen(vm: BubbleViewModel, onOpenInApp: (String) -> Unit) {
    val selected by vm.selected.collectAsStateWithLifecycle()
    val projectColors by vm.status.projectColors.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(Unit) {
        vm.setVisible(true)
        vm.repo.messages.collect { snackbar.showSnackbar(it.text, withDismissAction = it.isError) }
    }

    CompositionLocalProvider(LocalProjectColors provides projectColors) {
        // The bubble's window is a box inside the screen, with the system's own chrome (the
        // Manage button, reported as a caption-bar inset) over part of it. Inset the whole
        // screen once, by exactly what overlaps this window, and consume it so the composer's
        // own navigation-bar and keyboard padding (which serve the full-screen app) add
        // nothing on top. Scaffold's default would pad again, by the same insets, a second time.
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            contentWindowInsets = WindowInsets(0),
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
        ) { padding ->
            Surface(Modifier.fillMaxSize().padding(padding)) {
                val id = selected
                if (id == null) {
                    Feed(vm, onOpen = vm::open)
                } else {
                    BackHandler { vm.back() }
                    SessionPane(vm, id, onOpenInApp)
                }
            }
        }
    }
}

@Composable
private fun Header(title: String, onBack: (() -> Unit)?, action: @Composable () -> Unit = {}) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back to the chat")
            }
        } else {
            Spacer(Modifier.width(12.dp))
        }
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        action()
    }
    HorizontalDivider()
}

@Composable
private fun Feed(vm: BubbleViewModel, onOpen: (String) -> Unit) {
    val rows by vm.feed.collectAsStateWithLifecycle()
    val loaded by vm.feedLoaded.collectAsStateWithLifecycle()
    val sessions by vm.repo.sessions.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    val list = rememberLazyListState()
    // Newest at the bottom, like any chat, and in view.
    LaunchedEffect(rows.size) { if (rows.isNotEmpty()) list.scrollToItem(rows.lastIndex) }

    Column(Modifier.fillMaxSize()) {
        Header(RequestedChat.LABEL, onBack = null)
        if (rows.isEmpty()) {
            EmptyState(
                headline = if (loaded) "Nothing yet" else "Loading…",
                detail = if (loaded) "Notifications you ask an agent for land here." else null,
            )
            return@Column
        }
        LazyColumn(state = list, modifier = Modifier.fillMaxSize()) {
            items(rows, key = { it.id }) { row ->
                val title = row.sessionId?.let { id -> sessions.firstOrNull { it.sessionId == id }?.title }
                FeedRow(
                    row = row,
                    agent = row.sessionId?.let { RequestedChat.agentName(title, it) } ?: RequestedChat.LABEL,
                    now = now,
                    onClick = row.sessionId?.let { id -> { onOpen(id) } },
                )
            }
        }
    }
}

@Composable
private fun FeedRow(row: NotificationRow, agent: String, now: Long, onClick: (() -> Unit)?) {
    Column(
        Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                agent,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Text(
                ago(row.at, java.time.Instant.ofEpochMilli(now)),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        row.title?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        }
        row.summary?.takeIf { it.isNotBlank() }?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onClick != null) {
            Text("Reply or read", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        }
    }
}

@Composable
private fun SessionPane(vm: BubbleViewModel, sessionId: String, onOpenInApp: (String) -> Unit) {
    val conversation by vm.conversation.collectAsStateWithLifecycle()
    val error by vm.loadError.collectAsStateWithLifecycle()
    val sessions by vm.repo.sessions.collectAsStateWithLifecycle()
    val health by vm.repo.health.collectAsStateWithLifecycle()
    val draft by vm.draft.collectAsStateWithLifecycle()
    val sending by vm.sending.collectAsStateWithLifecycle()
    val answering by vm.asks.answering.collectAsStateWithLifecycle()
    val now by vm.now.collectAsStateWithLifecycle()
    vm.picks.collectAsStateWithLifecycle().value
    val (sudoActions, secretActions) = rememberAskCardActions(vm.asks, vm.status, vm.repo)

    val title = conversation?.summary?.title ?: sessions.firstOrNull { it.sessionId == sessionId }?.title
    Column(Modifier.fillMaxSize()) {
        Header(RequestedChat.agentName(title, sessionId), onBack = vm::back) {
            TextButton(onClick = { onOpenInApp(sessionId) }) { Text("Open in app") }
        }
        val failed = error
        if (conversation == null && failed != null) {
            EmptyState(headline = "Couldn't open it", detail = failed)
            return@Column
        }
        val mode = vm.modeFor(sessionId)
        ConversationScreen(
            modifier = Modifier.weight(1f),
            conversation = conversation,
            expandedTools = vm.expandedTools,
            onToggleTool = vm::toggleTool,
            draft = draft,
            onDraftChanged = vm::setDraft,
            mode = mode,
            modes = health?.offeredModes().orEmpty(),
            onModeChanged = { vm.setMode(sessionId, it) },
            sending = sending,
            answering = answering.isNotEmpty(),
            nowMillis = now,
            onSend = { vm.send(sessionId) },
            onStop = { vm.stop(sessionId) },
            onAnswer = { body -> vm.asks.answer(sessionId, body) },
            sudo = sudoActions,
            secret = secretActions,
            onLoadAll = vm::loadMore,
            onLoadEarlier = { vm.loadMore() },
        )
    }
}
