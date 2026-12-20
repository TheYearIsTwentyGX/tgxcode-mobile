package com.twentygx.tgxcode

import android.Manifest
import android.app.NotificationManager
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.os.Bundle
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.app.RemoteInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.twentygx.tgxcode.data.model.NotificationRow
import com.twentygx.tgxcode.service.AskActionReceiver
import com.twentygx.tgxcode.service.Channels
import com.twentygx.tgxcode.service.RequestedChat
import com.twentygx.tgxcode.service.RequestedConversation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * What Android itself is handed for the shared "TGXCode" chat: a conversation it can
 * mark Priority and bubble. Runs on a device or emulator: `./gradlew connectedDebugAndroidTest`.
 */
@RunWith(AndroidJUnit4::class)
class RequestedConversationDeviceTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val manager = context.getSystemService(NotificationManager::class.java)

    @Before
    fun setUp() {
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, Manifest.permission.POST_NOTIFICATIONS)
        Channels.create(context)
        manager.cancelAll()
    }

    private fun row(id: String, sessionId: String, title: String, summary: String) =
        NotificationRow(id = id, at = System.currentTimeMillis(), type = "requested", sessionId = sessionId, title = title, summary = summary)

    private fun chat() = manager.activeNotifications.single { it.tag == "convo" }.notification

    private fun style(): NotificationCompat.MessagingStyle =
        assertNotNullAnd(NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(chat()))

    private fun <T> assertNotNullAnd(value: T?): T {
        assertNotNull(value)
        return value!!
    }

    @Test
    fun twoAgentsShareOneConversationThatCanBubble() {
        RequestedConversation.postAgentMessage(context, row("1", "s1", "Build", "Green"), "s1", "Fix the build", null, emptyMap())
        RequestedConversation.postAgentMessage(context, row("2", "s2", "Run done", "Loss 0.12"), "s2", "Train model", null, emptyMap())

        val n = chat()
        assertEquals(Channels.REQUESTED, n.channelId)
        assertEquals(RequestedChat.SHORTCUT_ID, n.shortcutId)
        assertEquals(RequestedChat.SHORTCUT_ID, n.locusId?.id)
        assertNotNull("a bubble is offered", n.bubbleMetadata)
        assertTrue("never forced open", n.bubbleMetadata?.autoExpandBubble == false)

        val style = style()
        assertTrue(style.isGroupConversation)
        assertEquals(RequestedChat.LABEL, style.conversationTitle)
        assertEquals(listOf("session:s1", "session:s2"), style.messages.map { it.person?.key })
        assertEquals(listOf("Fix the build", "Train model"), style.messages.map { it.person?.name?.toString() })
        assertEquals("Run done — Loss 0.12", style.messages.last().text.toString())

        val reply = n.actions.single { !it.remoteInputs.isNullOrEmpty() }
        assertEquals("Reply to Train model", reply.title.toString())

        val shortcut = context.getSystemService(ShortcutManager::class.java).dynamicShortcuts
            .single { it.id == RequestedChat.SHORTCUT_ID }
        assertTrue(shortcut.categories.orEmpty().contains(ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION))
        assertEquals(RequestedChat.LABEL, shortcut.shortLabel.toString())
    }

    @Test
    fun aSentReplyJoinsTheChatAsYours() {
        RequestedConversation.postAgentMessage(context, row("1", "s1", "Build", "Green"), "s1", "Fix the build", null, emptyMap())
        RequestedConversation.postReply(context, "s1", "Fix the build", "Ship it", failure = null)
        val style = style()
        val last = style.messages.last()
        assertEquals("from you", style.user.name.toString(), (last.person ?: style.user).name.toString())
        assertEquals("You", style.user.name.toString())
        assertEquals("Ship it", last.text.toString())
        assertEquals(2, style().messages.size)
    }

    /**
     * The receiver end to end, with no bridge paired: the mode cannot be read, so the
     * reply is refused rather than sent as `auto`, and says so in the chat with the text
     * kept. Posting is also what takes the reply spinner down.
     */
    @Test
    fun aReplyThatCannotBeSentKeepsTheText() {
        RequestedConversation.postAgentMessage(context, row("1", "s1", "Build", "Green"), "s1", "Fix the build", null, emptyMap())
        val intent = Intent(context, AskActionReceiver::class.java).apply {
            action = AskActionReceiver.ACTION_REPLY
            putExtra(AskActionReceiver.EXTRA_SESSION_ID, "s1")
            putExtra(AskActionReceiver.EXTRA_AGENT_NAME, "Fix the build")
        }
        RemoteInput.addResultsToIntent(
            arrayOf(RemoteInput.Builder(RequestedConversation.KEY_REPLY).build()),
            intent,
            Bundle().apply { putCharSequence(RequestedConversation.KEY_REPLY, "hello") },
        )
        context.sendBroadcast(intent)

        val deadline = SystemClock.uptimeMillis() + 15_000
        var text = ""
        while (SystemClock.uptimeMillis() < deadline) {
            text = style().messages.last().text.toString()
            if (text.contains("hello")) break
            SystemClock.sleep(200)
        }
        assertTrue(text, text.startsWith("Not sent ("))
        assertTrue(text, text.endsWith(": hello"))
    }
}
