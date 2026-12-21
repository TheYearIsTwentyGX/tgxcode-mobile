package com.twentygx.tgxcode

import com.twentygx.tgxcode.ui.conversation.jumpLabel
import org.junit.Assert.assertEquals
import org.junit.Test

class JumpLabelTest {

    @Test
    fun namesWhatLandedAndWhetherItIsStillGoing() {
        assertEquals("Latest", jumpLabel(newEvents = 0, working = false))
        assertEquals("Working…", jumpLabel(newEvents = 0, working = true))
        assertEquals("1 new", jumpLabel(newEvents = 1, working = false))
        assertEquals("4 new · working…", jumpLabel(newEvents = 4, working = true))
    }

    @Test
    fun aNegativeCountIsNothingNew() {
        // The seen event can sit below the end after a replacement transcript lands.
        assertEquals("Latest", jumpLabel(newEvents = -2, working = false))
    }
}
