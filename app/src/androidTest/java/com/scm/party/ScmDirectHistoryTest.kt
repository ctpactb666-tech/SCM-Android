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
            val ctx=InstrumentationRegistry.getInstrumentation().targetContext
            val drafts=ScmDirectDraft(ctx,Long.MAX_VALUE-298,b)
            val file=java.io.File.createTempFile("draft-test",".mp4",ctx.cacheDir)
            try{
                file.writeBytes(bytes)
                kotlinx.coroutines.runBlocking{drafts.add(android.net.Uri.fromFile(file))}
                drafts.openMedia(drafts.entries().single()).use{source->
                    val out=ByteArray(32)
                    for(position in listOf(600000,0,262141,262144,bytes.size-1)){
                        val n=source.readAt(position.toLong(),out,0,out.size)
                        assertTrue(n>0)
                        assertArrayEquals(bytes.copyOfRange(position,position+n),out.copyOf(n))
                    }
                    assertEquals(-1,source.readAt(bytes.size.toLong(),out,0,out.size))
                }
            }finally{file.delete();drafts.clear()}
        } finally {
            history.clearRoom(a)
            history.clearRoom(b)
        }
    }
}
