package com.twentygx.tgxcode.service

import android.annotation.SuppressLint
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.LocusIdCompat
import androidx.core.content.getSystemService
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.twentygx.tgxcode.MainActivity
import com.twentygx.tgxcode.R
import com.twentygx.tgxcode.core.Tgx
import com.twentygx.tgxcode.data.model.NotificationRow
import com.twentygx.tgxcode.ui.bubble.BubbleActivity

/**
 * Posts requested notifications into the one shared conversation, the "TGXCode" chat.
 * The rules are in [RequestedChat].
 *
 * A conversation needs three things before Android files it under Conversations, lets it
 * be marked Priority, and offers a bubble: `MessagingStyle`, a long-lived shortcut named
 * by `setShortcutId`, and a sender for each message. It stays on the `requested` channel.
 * When the user customises the chat, Android makes a child channel under that one, so
 * the requested channel's own switches still govern it.
 *
 * **History is read back from the notification on screen.** Each post extracts the
 * MessagingStyle already showing and appends to it, so there is no store to keep in
 * step. A service restart keeps the chat, and dismissing the notification clears it.
 */
object RequestedConversation {

    private const val TAG = "convo"
    private const val ID = 4000
    private const val REQ_REPLY = 4001
    private const val REQ_BUBBLE = 4002
    const val KEY_REPLY = "reply"

    /** Pushed at most once a process: the shortcut never changes, so once is enough. */
    @Volatile private var shortcutPushed = false

    private fun ensureShortcut(context: Context) {
        if (shortcutPushed) return
        val shortcut = ShortcutInfoCompat.Builder(context, RequestedChat.SHORTCUT_ID)
            .setShortLabel(RequestedChat.LABEL)
            .setLongLabel("${RequestedChat.LABEL} — requested notifications")
            .setIcon(IconCompat.createWithResource(context, R.mipmap.ic_launcher))
            // Tapping the conversation itself (a widget, the Conversations list) opens the
            // app; the bubble and each message say which session.
            .setIntent(Intent(context, MainActivity::class.java).setAction(Intent.ACTION_MAIN))
            .setLongLived(true)
            .setLocusId(LocusIdCompat(RequestedChat.SHORTCUT_ID))
            .setCategories(setOf(ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION))
            .build()
        shortcutPushed = try {
            ShortcutManagerCompat.pushDynamicShortcut(context, shortcut)
            true
        } catch (t: Throwable) {
            // A rate limit or a launcher with no shortcuts. The notification still goes
            // up, only as an ordinary one.
            Tgx.w("conversation shortcut not published: ${t.javaClass.simpleName}: ${t.message}")
            false
        }
    }

    /** A message from an agent. Alerts, the way the requested channel does. */
    @SuppressLint("MissingPermission")
    fun postAgentMessage(
        context: Context,
        row: NotificationRow,
        sessionId: String,
        sessionTitle: String?,
        cwd: String?,
        projectColors: Map<String, String>,
    ) {
        val manager = context.getSystemService<NotificationManager>() ?: return
        ensureShortcut(context)
        val name = RequestedChat.agentName(sessionTitle, sessionId)
        val avatar = RequestedChat.avatarFor(sessionId, name, cwd, projectColors)
        val sender = Person.Builder()
            .setKey(RequestedChat.personKeyFor(sessionId))
            .setName(name)
            .setIcon(IconCompat.createWithBitmap(avatarBitmap(avatar)))
            .build()
        val at = row.at.takeIf { it > 0 } ?: System.currentTimeMillis()
        val style = current(manager) ?: newStyle()
        style.addMessage(NotificationCompat.MessagingStyle.Message(RequestedChat.agentMessageText(row), at, sender))
        trim(style)
        manager.notify(TAG, ID, build(context, style, sessionId, name, at, alertOnce = false).build())
    }

    /**
     * What happened to a reply typed into the notification. Posting again is also what
     * takes down the spinner Android shows after a reply is sent, so this always posts,
     * even for a blank reply.
     *
     * @param failure null when the reply went, else why it did not. A failed reply keeps
     *   what was typed in the chat, so nothing is lost, and a tap opens the session.
     */
    @SuppressLint("MissingPermission")
    fun postReply(context: Context, sessionId: String, agentName: String, text: String, failure: String?) {
        val manager = context.getSystemService<NotificationManager>() ?: return
        val style = current(manager) ?: newStyle()
        if (text.isNotBlank()) {
            val line = if (failure == null) text else "Not sent ($failure): $text"
            // Sent as the chat's own user, which is what a reply reads back as anyway.
            style.addMessage(NotificationCompat.MessagingStyle.Message(line, System.currentTimeMillis(), style.user))
            trim(style)
        }
        manager.notify(
            TAG, ID,
            build(context, style, sessionId, agentName, System.currentTimeMillis(), alertOnce = true).build(),
        )
    }

    private fun newStyle(): NotificationCompat.MessagingStyle =
        NotificationCompat.MessagingStyle(Person.Builder().setName("You").build())
            .setConversationTitle(RequestedChat.LABEL)
            .setGroupConversation(true)

    /** The chat as it stands on screen, or null when it is not up. */
    private fun current(manager: NotificationManager): NotificationCompat.MessagingStyle? =
        manager.activeNotifications.firstOrNull { it.tag == TAG && it.id == ID }?.notification
            ?.let { NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(it) }
            ?.also {
                // Kept as they were set, but said again, in case a platform drops them.
                it.setConversationTitle(RequestedChat.LABEL)
                it.setGroupConversation(true)
            }

    private fun trim(style: NotificationCompat.MessagingStyle) {
        val messages = style.messages
        while (messages.size > RequestedChat.MAX_MESSAGES) messages.removeAt(0)
    }

    private fun build(
        context: Context,
        style: NotificationCompat.MessagingStyle,
        replyTo: String,
        replyName: String,
        at: Long,
        alertOnce: Boolean,
    ): NotificationCompat.Builder {
        val bubble = PendingIntent.getActivity(
            context,
            REQ_BUBBLE,
            Intent(context, BubbleActivity::class.java).setAction(Intent.ACTION_VIEW),
            // Mutable is required of a bubble's intent; it is explicit, so nothing else
            // can redirect it.
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        return NotificationCompat.Builder(context, Channels.REQUESTED)
            .setSmallIcon(R.drawable.ic_stat_ask)
            .setStyle(style)
            .setShortcutId(RequestedChat.SHORTCUT_ID)
            .setLocusId(LocusIdCompat(RequestedChat.SHORTCUT_ID))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setWhen(at)
            .setShowWhen(true)
            .setOnlyAlertOnce(alertOnce)
            .setAutoCancel(true)
            .setContentIntent(AskNotifications.openIntent(context, replyTo))
            .setBubbleMetadata(
                NotificationCompat.BubbleMetadata.Builder(
                    bubble,
                    IconCompat.createWithResource(context, R.mipmap.ic_launcher),
                )
                    .setDesiredHeight(600)
                    // Never auto-expanded. Android honours that only while the app is in
                    // front, which is exactly when a bubble over the screen is unwanted.
                    .build(),
            )
            .addAction(replyAction(context, replyTo, replyName))
    }

    /**
     * Reply goes to the agent of the newest message, and its label names that agent. The
     * intent is replaced on every post, so a reply always goes where the label says.
     */
    private fun replyAction(context: Context, sessionId: String, agentName: String): NotificationCompat.Action {
        val label = RequestedChat.replyLabel(agentName)
        val intent = Intent(context, AskActionReceiver::class.java).apply {
            action = AskActionReceiver.ACTION_REPLY
            putExtra(AskActionReceiver.EXTRA_SESSION_ID, sessionId)
            putExtra(AskActionReceiver.EXTRA_AGENT_NAME, agentName)
        }
        val pending = PendingIntent.getBroadcast(
            context,
            REQ_REPLY,
            intent,
            // Mutable so the system can add the typed text, which is how RemoteInput works.
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        return NotificationCompat.Action.Builder(0, label, pending)
            .addRemoteInput(RemoteInput.Builder(KEY_REPLY).setLabel(label).build())
            .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
            .setShowsUserInterface(false)
            .setAllowGeneratedReplies(false)
            .build()
    }

    /** A filled circle with the agent's initial. */
    private fun avatarBitmap(avatar: RequestedChat.Avatar): Bitmap {
        val size = 128
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = avatar.argb }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.apply {
            color = avatar.inkArgb
            textSize = size * 0.5f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val y = size / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(avatar.initial, size / 2f, y, paint)
        return bitmap
    }

    /** The deep link a feed row in the bubble opens in the app. */
    fun sessionUri(sessionId: String): Uri = Uri.parse("tgxcode://session/$sessionId")
}
