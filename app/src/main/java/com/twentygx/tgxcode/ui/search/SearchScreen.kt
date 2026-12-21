package com.twentygx.tgxcode.ui.search

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.twentygx.tgxcode.core.ago
import com.twentygx.tgxcode.data.model.ImageAnchor
import com.twentygx.tgxcode.data.model.SearchHit
import com.twentygx.tgxcode.data.model.SearchSegment
import com.twentygx.tgxcode.data.model.SearchSession
import com.twentygx.tgxcode.data.net.BridgeApi
import com.twentygx.tgxcode.data.settings.SettingsStore
import com.twentygx.tgxcode.ui.common.EmptyState
import com.twentygx.tgxcode.ui.theme.Metrics
import com.twentygx.tgxcode.ui.theme.Pill
import kotlinx.coroutines.launch

/**
 * Full text across every session: the words inside conversations, as opposed to the
 * Sessions tab's filter, which only reads titles.
 *
 * Tapping a hit opens that conversation scrolled to it. [onOpenHit] hands over the
 * session and an anchor for the same jump the Images sheet uses.
 */
@Composable
fun SearchScreen(
    api: BridgeApi,
    settings: SettingsStore,
    onOpenHit: (sessionId: String, anchor: ImageAnchor) -> Unit,
    modifier: Modifier = Modifier,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var nonce by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = remember { FocusRequester() }

    val state by remember(api) {
        searchStates(snapshotFlow { SearchRequest(query, nonce) }) { api.search(it) }
    }.collectAsState(SearchState.Idle)
    val recent by settings.recentSearches.collectAsState(emptyList())

    LaunchedEffect(Unit) { focus.requestFocus() }

    // Remembered when it leads somewhere — a hit opened, or the keyboard's Search —
    // rather than on every pause, which would fill the list with half-typed words.
    fun keep() {
        val q = query.trim()
        if (q.isNotEmpty()) scope.launch { settings.rememberSearch(q) }
    }

    Column(modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it.take(SEARCH_MAX_QUERY) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Metrics.ScreenPadding, vertical = 8.dp)
                .heightIn(min = Metrics.TouchTarget)
                .focusRequester(focus),
            placeholder = { Text("Search every conversation") },
            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = ""; focus.requestFocus() }) {
                        Icon(Icons.Default.Close, contentDescription = "Clear search")
                    }
                }
            },
            singleLine = true,
            shape = Pill,
            textStyle = MaterialTheme.typography.bodyMedium,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keep(); keyboard?.hide() }),
        )

        when (val shown = state) {
            SearchState.Idle -> Recent(
                recent,
                onPick = { query = it },
                onForget = { scope.launch { settings.forgetSearch(it) } },
            )
            SearchState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator()
            }
            is SearchState.Empty -> EmptyState(
                headline = "No messages match '${shown.query}'",
                detail = "Every word has to be in the same message. Put a phrase in quotes to keep it whole.",
            )
            is SearchState.Failed -> Column(
                Modifier.fillMaxSize().padding(32.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    "Search failed",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.error,
                )
                Text(
                    shown.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 4.dp, bottom = 16.dp),
                )
                Button(onClick = { nonce++ }) { Text("Try again") }
            }
            is SearchState.Results -> Results(shown, onOpen = { session, hit ->
                keep()
                onOpenHit(session.sessionId, hit.anchor())
            })
        }
    }
}

@Composable
private fun Recent(recent: List<String>, onPick: (String) -> Unit, onForget: (String) -> Unit) {
    if (recent.isEmpty()) {
        EmptyState(
            headline = "Search what was said",
            detail = "Finds words inside every conversation — yours, the agent's, and with the tools' output left out.",
        )
        return
    }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            Text(
                "Recent searches",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = Metrics.ScreenPadding, vertical = 8.dp),
            )
        }
        items(recent, key = { it }) { q ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = Metrics.TouchTarget)
                    .clickable { onPick(q) }
                    .padding(start = Metrics.ScreenPadding),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    q,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { onForget(q) }) {
                    Icon(Icons.Default.Close, contentDescription = "Remove \"$q\" from recent searches")
                }
            }
        }
    }
}

@Composable
private fun Results(
    state: SearchState.Results,
    onOpen: (SearchSession, SearchHit) -> Unit,
) {
    val response = state.response
    val notes = searchNotes(response)
    LazyColumn(Modifier.fillMaxSize()) {
        items(response.sessions, key = { it.sessionId }) { session ->
            Column(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                Row(
                    Modifier.padding(horizontal = Metrics.ScreenPadding, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        session.displayTitle,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    val meta = listOfNotNull(
                        session.projectName?.takeIf { it.isNotBlank() && it != session.title },
                        ago(session.mtimeMs).takeIf { it.isNotBlank() },
                    ).joinToString(" · ")
                    if (meta.isNotEmpty()) {
                        Text(
                            " · $meta",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                session.hits.forEach { hit ->
                    HitRow(session, hit, onClick = { onOpen(session, hit) })
                }
                if (session.more > 0) {
                    Text(
                        "+${session.more} more message${if (session.more == 1) "" else "s"} in this session",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = Metrics.ScreenPadding, vertical = 4.dp),
                    )
                }
                HorizontalDivider(Modifier.padding(top = 4.dp))
            }
        }
        items(notes) { note ->
            Text(
                note,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(Metrics.ScreenPadding),
            )
        }
    }
}

@Composable
private fun HitRow(session: SearchSession, hit: SearchHit, onClick: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Metrics.TouchTarget)
            .clickable(onClick = onClick)
            .padding(horizontal = Metrics.ScreenPadding, vertical = 6.dp),
    ) {
        Text(
            hitLabel(session, hit),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            highlighted(hit.segments, MaterialTheme.colorScheme.primary),
            style = MaterialTheme.typography.bodySmall,
            maxLines = 4,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

/**
 * The snippet with the matched words bold and in the accent colour. Built as text,
 * never parsed: it is transcript content and can contain markup.
 */
fun highlighted(segments: List<SearchSegment>, accent: androidx.compose.ui.graphics.Color): AnnotatedString =
    buildAnnotatedString {
        for (segment in segments) {
            if (segment.hit) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold, color = accent)) { append(segment.text) }
            } else {
                append(segment.text)
            }
        }
    }
