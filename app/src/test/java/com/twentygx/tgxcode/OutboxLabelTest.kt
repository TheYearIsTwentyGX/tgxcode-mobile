package com.twentygx.tgxcode

import com.twentygx.tgxcode.ui.conversation.outboxLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class OutboxLabelTest {
    @Test
    fun countsWhatIsWaiting() {
        assertEquals("1 message waiting to send", outboxLabel(1))
        assertEquals("3 messages waiting to send", outboxLabel(3))
    }
}
