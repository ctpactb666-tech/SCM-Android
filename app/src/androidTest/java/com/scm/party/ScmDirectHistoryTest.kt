package com.scm.party

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ScmDirectHistoryTest {
    @Test fun voiceReplyForwardAndDeleteStayScopedToTheirRooms() {
        val history=ScmPrivateHistory(InstrumentationRegistry.getInstrumentation().targetContext,Long.MAX_VALUE-298)
        val a=UUID.randomUUID()
        val b=UUID.randomUUID()
        try {
            val text=ScmPrivateMessage(UUID.randomUUID(),a,1L,1L,"Тест",null)
            val bytes=ByteArray(730000){it.toByte()}
            history.save(text)
            val reply=history.saveRecording(a,1L,GoldVoiceRecorder.Recording(bytes,190000),text.id)
            assertEquals(text.id,history.load(a,reply.id)?.replyTo)
            val selected=setOf(reply.id,text.id)
            history.forwardLocal(a,b,1L,selected)
            val copies=history.page(b)
            assertEquals(2,copies.size)
            assertEquals("Тест",copies.last().text)
            assertNull(copies.first().replyTo)
            assertNotEquals(reply.id,copies.first().id)
            history.deleteSelected(a,selected)
            assertTrue(history.page(a).isEmpty())
            assertNull(history.loadVoice(a,reply.id))
            assertArrayEquals(bytes,history.loadVoice(b,checkNotNull(copies.first().voice)))
        } finally {
            history.clearRoom(a)
            history.clearRoom(b)
        }
    }
}
