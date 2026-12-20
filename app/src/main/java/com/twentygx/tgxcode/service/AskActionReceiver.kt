package com.twentygx.tgxcode.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.twentygx.tgxcode.TgxApp
import com.twentygx.tgxcode.core.ApiResult
import com.twentygx.tgxcode.core.Tgx
import com.twentygx.tgxcode.core.getOrNull
import com.twentygx.tgxcode.core.message
import com.twentygx.tgxcode.data.model.PermissionRequestBody
import com.twentygx.tgxcode.data.repo.sendBody
import androidx.core.app.RemoteInput
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Answers a tool permission straight from the notification, without opening the app.
 *
 * A receiver rather than `PendingIntent.getForegroundService`: both are legal — user
 * interaction with a notification is a documented exemption from the background
 * foreground-service start restriction — but the receiver is one code path whether or
 * not background mode is on, and avoids the "start an FGS, now call
 * `startForeground()` within seconds" dance for what is a single 200ms POST.
 */
class AskActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_STOP_SERVICE -> {
                val app = context.applicationContext as TgxApp
                app.container.appScope.launch {
                    app.container.settings.setStayConnected(false)
                }
                BridgeService.stop(context.applicationContext)
                return
            }

            ACTION_ANSWER -> answer(context, intent)

            ACTION_REPLY -> reply(context, intent)
        }
    }

    private fun answer(context: Context, intent: Intent) {
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID) ?: return
        val requestId = intent.getStringExtra(EXTRA_REQUEST_ID) ?: return
        val decision = intent.getStringExtra(EXTRA_DECISION) ?: return

        val app = context.applicationContext as TgxApp
        val pending = goAsync()

        app.container.appScope.launch {
            try {
                // goAsync() allows roughly ten seconds before an ANR, so this call
                // uses the 8s client rather than the default one.
                val result = withTimeoutOrNull(9_000) {
                    app.container.api.permission(
                        sessionId,
                        PermissionRequestBody(requestId = requestId, decision = decision),
                        client = app.container.notificationClient,
                    )
                }
                when {
                    result == null -> {
                        Tgx.w("notification answer timed out")
                        AskNotifications.showFailed(
                            context, sessionId, "Timed out — tap to open",
                        )
                    }
                    result is ApiResult.Ok -> AskNotifications.cancel(context, sessionId)
                    // Already answered on the desktop or in another window. An
                    // ordinary outcome, not an error to shout about — just clear it.
                    result is ApiResult.Http && result.status == 409 ->
                        AskNotifications.cancel(context, sessionId)
                    result is ApiResult.Http && result.status == 404 ->
                        AskNotifications.showFailed(
                            context, sessionId, "That session is no longer running",
                        )
                    else -> AskNotifications.showFailed(
                        context, sessionId, "Couldn't answer — tap to open",
                    )
                }
            } finally {
                pending.finish()
            }
        }
    }

    /**
     * A reply typed into the shared conversation, sent to the session its label named.
     *
     * Through the same body every send uses ([sendBody]), and in the session's own mode:
     * a send must carry one, and an absent one is read as `auto`. The mode is taken
     * from what the app already knows, else read from the bridge, and if neither says,
     * the reply is not sent rather than sent in a guessed mode.
     */
    private fun reply(context: Context, intent: Intent) {
        val sessionId = intent.getStringExtra(EXTRA_SESSION_ID) ?: return
        val agent = intent.getStringExtra(EXTRA_AGENT_NAME) ?: "the agent"
        val text = RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(RequestedConversation.KEY_REPLY)?.toString()?.trim().orEmpty()
        if (text.isEmpty()) {
            RequestedConversation.postReply(context, sessionId, agent, text, failure = null)
            return
        }

        val app = context.applicationContext as TgxApp
        val c = app.container
        val pending = goAsync()
        c.appScope.launch {
            try {
                // "" for sent, so a timeout's null is told apart from success.
                val outcome = withTimeoutOrNull(9_000) {
                    val mode = replyModeFor(c, sessionId) ?: return@withTimeoutOrNull "couldn't read its mode"
                    when (val result = c.api.send(sessionId, sendBody(text, mode), client = c.notificationClient)) {
                        is ApiResult.Ok -> ""
                        is ApiResult.Http -> if (result.status == 404) "that session is gone" else result.message()
                        else -> result.message()
                    }
                }
                val failure = when (outcome) {
                    null -> "timed out"
                    "" -> null
                    else -> outcome
                }
                if (failure != null) Tgx.w("notification reply not sent: $failure")
                RequestedConversation.postReply(context, sessionId, agent, text, failure)
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun replyModeFor(c: com.twentygx.tgxcode.di.AppContainer, sessionId: String): String? {
        val repo = c.repository
        RequestedChat.replyMode(
            repo.conversation.value?.takeIf { it.sessionId == sessionId }?.runner?.permissionMode,
            repo.board.value?.sessions?.firstOrNull { it.sessionId == sessionId }?.permissionMode,
            repo.sessions.value.firstOrNull { it.sessionId == sessionId }?.permissionMode,
        )?.let { return it }
        val detail = c.api.session(sessionId, tail = 1).getOrNull() ?: return null
        return RequestedChat.replyMode(detail.runner?.permissionMode, detail.summary.permissionMode)
    }

    companion object {
        const val ACTION_REPLY = "com.twentygx.tgxcode.REPLY"
        const val EXTRA_AGENT_NAME = "agentName"
        const val ACTION_ANSWER = "com.twentygx.tgxcode.ANSWER"
        const val ACTION_STOP_SERVICE = "com.twentygx.tgxcode.STOP_SERVICE"
        const val EXTRA_SESSION_ID = "sessionId"
        const val EXTRA_REQUEST_ID = "requestId"
        const val EXTRA_DECISION = "decision"
    }
}
