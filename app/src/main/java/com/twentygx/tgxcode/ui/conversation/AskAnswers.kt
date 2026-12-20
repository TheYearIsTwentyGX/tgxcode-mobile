package com.twentygx.tgxcode.ui.conversation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.twentygx.tgxcode.data.model.Ask
import com.twentygx.tgxcode.data.model.PermissionRequestBody
import com.twentygx.tgxcode.data.model.SecretAsk
import com.twentygx.tgxcode.data.model.SudoAsk
import com.twentygx.tgxcode.data.model.secretCardMode
import com.twentygx.tgxcode.data.model.sudoCardMode
import com.twentygx.tgxcode.data.repo.BridgeRepository
import com.twentygx.tgxcode.data.repo.StatusStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/**
 * Answering an ask, and which answers are in flight: the one path every surface that
 * draws an ask card goes through, the app's conversation and a bubble alike, so a rule
 * about answering is written once.
 */
class AskAnswers(private val repo: BridgeRepository, private val scope: CoroutineScope) {

    private val _answering = MutableStateFlow<Set<String>>(emptySet())
    /** Permission request ids with an answer in flight. */
    val answering: StateFlow<Set<String>> = _answering.asStateFlow()

    /** Sudo ask ids with an answer in flight — apart from [answering], so a permission card beside it stays live. */
    private val _sudoAnswering = MutableStateFlow<Set<String>>(emptySet())
    val sudoAnswering: StateFlow<Set<String>> = _sudoAnswering.asStateFlow()

    /** Secret ask ids with an answer in flight. */
    private val _secretAnswering = MutableStateFlow<Set<String>>(emptySet())
    val secretAnswering: StateFlow<Set<String>> = _secretAnswering.asStateFlow()

    fun answer(sessionId: String, body: PermissionRequestBody) = track(_answering, body.requestId) {
        repo.answer(sessionId, body)
    }

    fun answerFromBoard(ask: Ask, decision: String) = track(_answering, ask.requestId) {
        repo.answerTool(ask, decision)
    }

    /**
     * Send a sudo password. [password] has already left the card's field; it is held
     * here only until the request returns, and never logged — see `SudoLoggingTest`.
     */
    fun answerSudo(ask: SudoAsk, password: String) = track(_sudoAnswering, ask.id) {
        repo.answerSudo(ask, password)
    }

    fun denySudo(ask: SudoAsk) = track(_sudoAnswering, ask.id) { repo.denySudo(ask) }

    /**
     * Send a secret's value. [value] has already left the card's field; it is held here
     * only until the request returns, and never logged — see `SecretLoggingTest`.
     */
    fun answerSecret(ask: SecretAsk, value: String) = track(_secretAnswering, ask.id) {
        repo.answerSecret(ask, value)
    }

    fun denySecret(ask: SecretAsk) = track(_secretAnswering, ask.id) { repo.denySecret(ask) }

    private fun track(set: MutableStateFlow<Set<String>>, id: String, call: suspend () -> Unit) =
        scope.launch {
            set.value = set.value + id
            try {
                call()
            } finally {
                set.value = set.value - id
            }
        }
}

/**
 * The sudo and secret card actions for [answers]: approve or read-only by
 * `sudo.allowRemote` / `secrets.allowRemote` and whether the bridge sees us as remote.
 * The same objects for every surface that draws those cards.
 */
@Composable
fun rememberAskCardActions(
    answers: AskAnswers,
    status: StatusStore,
    repo: BridgeRepository,
): Pair<SudoActions, SecretActions> {
    val health by repo.health.collectAsStateWithLifecycle()
    val sudoAnswering by answers.sudoAnswering.collectAsStateWithLifecycle()
    val sudoAllowRemote by status.sudoAllowRemote.collectAsStateWithLifecycle()
    val secretAnswering by answers.secretAnswering.collectAsStateWithLifecycle()
    val secretsAllowRemote by status.secretsAllowRemote.collectAsStateWithLifecycle()
    val sudo = remember(answers, sudoAnswering, sudoAllowRemote, health?.remote) {
        SudoActions(
            mode = { ask -> sudoCardMode(ask, health?.remote, sudoAllowRemote) },
            answering = sudoAnswering,
            onApprove = answers::answerSudo,
            onDeny = answers::denySudo,
        )
    }
    // The origin is read as the card is drawn, so re-pairing to another bridge cannot
    // leave a field up that the new one should not have.
    val secret = remember(answers, secretAnswering, secretsAllowRemote, health?.remote) {
        SecretActions(
            mode = { ask -> secretCardMode(ask, health?.remote, secretsAllowRemote, repo.encryptedOrigin()) },
            via = { repo.originHost() },
            answering = secretAnswering,
            onSave = answers::answerSecret,
            onDeny = answers::denySecret,
        )
    }
    return sudo to secret
}
