package com.twentygx.tgxcode.service

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.content.getSystemService
import com.twentygx.tgxcode.R
import com.twentygx.tgxcode.data.model.NotificationRow
import com.twentygx.tgxcode.data.model.StreamEvent
import com.twentygx.tgxcode.data.repo.BridgeRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What to post for one requested row. Pure, so the routing can be tested off-device. */
data class RequestedPost(
    /** Unique per row: the row's id is the notification's tag, so two rows never share one. */
    val tag: String,
    val title: String,
    val text: String,
    val sessionId: String?,
)

/**
 * Notifications the user asked an agent for (`notify_user`), from `docs/api.md`
 * §*Requested notifications*. They arrive as a `notification` event whose row has
 * `type: "requested"`, and are posted on their own channel, always, even for the
 * session on screen — the user asked.
 *
 * Listens in the application scope rather than in [BridgeService], so it works
 * whenever the stream is open, with the foreground service or without it.
 */
class RequestedNotifier(
    private val context: Context,
    private val repo: BridgeRepository,
    private val scope: CoroutineScope,
) {
    fun start() {
        scope.launch {
            repo.events.collect { event ->
                if (event !is StreamEvent.NotificationFiled) return@collect
                val post = plan(event.row, repo.titleOf(event.row.sessionId.orEmpty()), fallbacks(context)) ?: return@collect
                show(post)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun show(post: RequestedPost) {
        val manager = context.getSystemService<NotificationManager>() ?: return
        val builder = NotificationCompat.Builder(context, Channels.REQUESTED)
            .setSmallIcon(R.drawable.ic_stat_ask)
            .setContentTitle(post.title)
            .setContentText(post.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(post.text))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            // Nothing to approve: a tap opens the session and the notification is done.
            .setAutoCancel(true)
        post.sessionId?.let { builder.setContentIntent(AskNotifications.openIntent(context, it)) }
        manager.notify(post.tag, ID, builder.build())
    }

    data class Fallbacks(val title: String, val text: String)

    companion object {
        /** The row type that means "the user asked for this". */
        const val TYPE = "requested"

        /** Every one is told apart by its tag, so a single id is enough. */
        private const val ID = 3000

        private fun fallbacks(context: Context) = Fallbacks(
            context.getString(R.string.requested_fallback_title),
            context.getString(R.string.requested_fallback_text),
        )

        /**
         * `null` for any row that is not a requested one: those behave as before. On a
         * requested row `title` is the agent's title and `summary` its message
         * (`docs/api.md`); a blank one falls back, in turn, to the session's own title,
         * the row's `detail`, then fixed copy.
         */
        fun plan(row: NotificationRow, sessionTitle: String?, fallbacks: Fallbacks): RequestedPost? {
            if (row.type != TYPE) return null
            return RequestedPost(
                tag = "requested:${row.id}",
                title = row.title.clean() ?: sessionTitle.clean() ?: fallbacks.title,
                text = row.summary.clean() ?: row.detail.clean() ?: fallbacks.text,
                sessionId = row.sessionId?.takeIf { it.isNotBlank() },
            )
        }

        private fun String?.clean(): String? = this?.trim()?.takeIf { it.isNotEmpty() }
    }
}
