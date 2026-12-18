package com.scm.party

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ScmPrivateHistoryTest {
    @Test fun encryptedHistoryRoundTripAndIsolation(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val uid=Long.MAX_VALUE-100
        val history=ScmPrivateHistory(ctx,uid)
        val other=ScmPrivateHistory(ctx,uid-1)
        val room=UUID.randomUUID()
        val id=UUID.randomUUID()
        val audio=byteArrayOf(1,2,3,4)
        val message=ScmPrivateMessage(id,room,uid,1L,"SCM private test",null)
        try{
            history.save(message)
            history.saveVoice(room,id,audio)
            assertEquals(message,history.load(room,id))
            assertArrayEquals(audio,history.loadVoice(room,id))
            assertNull(other.load(room,id))
            assertNull(history.load(UUID.randomUUID(),id))
            history.removeMessage(room,id)
            assertNull(history.load(room,id))
            assertArrayEquals(audio,history.loadVoice(room,id))
            assertTrue(history.clearRoom(room))
            assertNull(history.loadVoice(room,id))
        }finally{history.clearRoom(room);other.clearRoom(room)}
    }
}
