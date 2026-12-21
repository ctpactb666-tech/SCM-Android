package com.scm.party

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class GoldChatCacheTest {
    private fun message(id:Long, text:String)=JSONObject().put("id",id).put("text",text)

    @Test fun encryptedSnapshotDeltaResetAndAccountIsolation(){
        val ctx=InstrumentationRegistry.getInstrumentation().targetContext
        val uid=(System.nanoTime() and Long.MAX_VALUE).coerceIn(1,Long.MAX_VALUE-1)
        val other=uid+1
        val secret="SCM cache test private content"
        GoldChatCache(ctx).use { cache ->
            try{
                cache.clear(uid)
                cache.clear(other)
                cache.apply(uid,listOf(message(1,secret),message(2,"second")),emptyList(),10,1,1,reset=true)
                cache.apply(other,listOf(message(1,"other account")),emptyList(),20,3,0,reset=true)
                val stored=cache.readableDatabase.rawQuery("SELECT value FROM messages WHERE uid=? AND mid=1",arrayOf(uid.toString())).use {
                    assertTrue(it.moveToFirst());it.getString(0)
                }
                assertFalse(stored.contains(secret))
                val first=cache.load(uid)
                assertEquals(10L,first.revision)
                assertEquals(1L,first.epoch)
                assertEquals(secret,first.rows.first().getString("text"))
                cache.apply(uid,listOf(message(3,"new")),listOf(1),11,1,2)
                val delta=cache.load(uid)
                assertEquals(listOf(2L,3L),delta.rows.map{it.getLong("id")})
                assertEquals(11L,delta.revision)
                assertEquals(2L,delta.pinned)
                assertEquals(listOf(2L),cache.load(uid,before=3).rows.map{it.getLong("id")})
                cache.removeConfirmed(uid,setOf(2L))
                GoldChatCache(ctx).use{reopened->
                    val saved=reopened.load(uid)
                    assertEquals(listOf(3L),saved.rows.map{it.getLong("id")})
                    assertEquals(11L,saved.revision)
                    assertEquals(0L,saved.pinned)
                }
                cache.apply(uid,emptyList(),emptyList(),12,2,0,reset=true)
                val reset=cache.load(uid)
                assertTrue(reset.rows.isEmpty())
                assertEquals(12L,reset.revision)
                assertEquals(2L,reset.epoch)
                assertEquals("other account",cache.load(other).rows.single().getString("text"))
            }finally{
                cache.clear(uid)
                cache.clear(other)
            }
        }
    }
}
