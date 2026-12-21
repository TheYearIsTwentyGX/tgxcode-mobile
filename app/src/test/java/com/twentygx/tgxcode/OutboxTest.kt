package com.twentygx.tgxcode

import com.twentygx.tgxcode.data.compose.ComposerPersistence
import com.twentygx.tgxcode.data.compose.ComposerStore
import com.twentygx.tgxcode.data.compose.Outbox
import com.twentygx.tgxcode.data.compose.OutboxItem
import com.twentygx.tgxcode.data.compose.OutboxRules
import com.twentygx.tgxcode.data.compose.SavedDraft
import com.twentygx.tgxcode.data.compose.SavedFile
import com.twentygx.tgxcode.data.model.AttachmentRef
import com.twentygx.tgxcode.data.repo.ConnState
import com.twentygx.tgxcode.data.repo.Delivery
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

@OptIn(ExperimentalCoroutinesApi::class)
class OutboxTest {

    private class Memory(var json: String? = null) : ComposerPersistence {
        override suspend fun read() = json
        override suspend fun write(json: String) { this.json = json }
    }

    private val ref = AttachmentRef(path = "/repo/attached_assets/shot.png", mediaType = "image/png")

    @Test
    fun onlyFailuresThatNeverLeftThePhoneAreQueued() {
        assertTrue(OutboxRules.neverReached(ConnectException("refused")))
        assertTrue(OutboxRules.neverReached(UnknownHostException("desk")))
        // Either may have been delivered; the send has no idempotency key.
        assertFalse(OutboxRules.neverReached(SocketTimeoutException("read timed out")))
        assertFalse(OutboxRules.neverReached(IOException("unexpected end of stream")))
    }

    @Test
    fun pruneDropsEmptyAndStaleDraftsAndKeepsTheNewest() {
        val now = OutboxRules.DRAFT_MAX_AGE_MILLIS * 2
        val drafts = buildMap {
            put("blank", SavedDraft("  ", at = now))
            put("stale", SavedDraft("old", at = now - OutboxRules.DRAFT_MAX_AGE_MILLIS - 1))
            repeat(OutboxRules.MAX_DRAFTS + 5) { put("s$it", SavedDraft("t$it", at = now - it)) }
        }
        val kept = OutboxRules.prune(drafts, now)
        assertEquals(OutboxRules.MAX_DRAFTS, kept.size)
        assertTrue("s0" in kept && "blank" !in kept && "stale" !in kept)
        assertFalse("s${OutboxRules.MAX_DRAFTS}" in kept)
    }

    @Test
    fun aDraftSurvivesTheProcess() = runTest(UnconfinedTestDispatcher()) {
        val disk = Memory()
        val first = ComposerStore(disk, backgroundScope, clock = { 1_000 })
        first.saveDraft("a", "half a thought", listOf(SavedFile("content://x", "shot.png", ref = ref)))

        val second = ComposerStore(disk, backgroundScope, clock = { 2_000 })
        val back = second.draft("a")!!
        assertEquals("half a thought", back.text)
        assertEquals(ref, back.files.single().ref)

        second.saveDraft("a", "", emptyList())
        assertNull(ComposerStore(disk, backgroundScope, clock = { 3_000 }).draft("a"))
    }

    @Test
    fun aQueueWaitsForTheConnectionThenSendsInOrder() = runTest(UnconfinedTestDispatcher()) {
        val store = ComposerStore(Memory(), backgroundScope, clock = { 1 })
        val connection = MutableStateFlow(ConnState.Offline)
        val sent = mutableListOf<String>()
        Outbox(store, deliver = { sent += it.text; Delivery.Sent }, connection, backgroundScope)

        store.enqueue("a", "one", "auto", "", null, emptyList())
        store.enqueue("a", "two", "auto", "", null, emptyList())
        assertTrue(sent.isEmpty())

        connection.value = ConnState.Live
        assertEquals(listOf("one", "two"), sent)
        assertTrue(store.state.value.outbox.isEmpty())
    }

    @Test
    fun stillUnreachableKeepsEverythingInPlace() = runTest(UnconfinedTestDispatcher()) {
        val store = ComposerStore(Memory(), backgroundScope, clock = { 1 })
        var tries = 0
        val outbox = Outbox(
            store,
            deliver = { tries++; Delivery.Failed("Nothing is listening there.", unreached = true) },
            MutableStateFlow(ConnState.Polling),
            backgroundScope,
        )
        store.enqueue("a", "one", "auto", "", null, emptyList())
        store.enqueue("a", "two", "auto", "", null, emptyList())
        outbox.flush()
        // One try per flush (on the first enqueue, then by hand): a failure stops the
        // flush, since the rest would fail the same way.
        assertEquals(2, tries)
        assertEquals(listOf("one", "two"), store.state.value.outbox.map { it.text })
    }

    @Test
    fun aRefusalGoesBackToItsDraftWithItsFiles() = runTest(UnconfinedTestDispatcher()) {
        val store = ComposerStore(Memory(), backgroundScope, clock = { 1 })
        store.saveDraft("a", "typed since", emptyList())
        val told = mutableListOf<String>()
        Outbox(
            store,
            deliver = { Delivery.Failed("that mode cannot be set from here.", unreached = false) },
            MutableStateFlow(ConnState.Offline).also { it.value = ConnState.Live },
            backgroundScope,
            onReturned = { _, why -> told += why },
        )
        store.enqueue("a", "refused", "auto", "", null, listOf(ref))

        assertTrue(store.state.value.outbox.isEmpty())
        val draft = store.draft("a")!!
        assertEquals("typed since\n\nrefused", draft.text)
        assertEquals(ref, draft.files.single().ref)
        assertEquals(listOf("that mode cannot be set from here."), told)
    }

    @Test
    fun theOpenComposerCanClaimAReturnedMessage() = runTest(UnconfinedTestDispatcher()) {
        val store = ComposerStore(Memory(), backgroundScope, clock = { 1 })
        val outbox = Outbox(store, deliver = { Delivery.Sent }, MutableStateFlow(ConnState.Offline), backgroundScope)
        val claimed = mutableListOf<OutboxItem>()
        outbox.claim = { claimed += it; true }

        val item = store.enqueue("a", "change me", "auto", "", null, emptyList())
        outbox.giveBack(item)

        assertEquals(listOf(item), claimed)
        assertTrue(store.state.value.outbox.isEmpty())
        assertNull(store.draft("a"))
    }
}
