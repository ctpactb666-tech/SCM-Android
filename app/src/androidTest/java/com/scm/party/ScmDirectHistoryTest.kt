package com.scm.party

import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.*
import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID

class ScmDirectHistoryTest {
    @Test fun allReactionButtonsToggleAndReplace(){
        assertEquals(18,ScmReactions.all.size)
        val row=JSONObject().put("my_reactions",JSONArray().put("🎉"))
        for(icon in ScmReactions.quick+ScmReactions.extra){
            assertEquals(icon,ScmReactions.toggle(null,icon))
            assertNull(ScmReactions.toggle(icon,icon))
            assertEquals(icon=="🎉",row.hasMyReaction(icon))
        }
        assertEquals("🥰",ScmReactions.toggle("👑","🥰"))
        assertTrue(runCatching{ScmReactions.toggle(null,"unknown")}.isFailure)
    }

    @Test fun onlyRepairMissingDeviceOnce()=runBlocking{
        var proofs=0
        var attempts=0
        val cache=ScmDirectRegistration{proofs++;true}
        assertEquals("bound",cache.key{
            if(++attempts==1)throw ApiError(403,"direct_device_required","","")
            "bound"
        })
        assertEquals("bound",cache.key{error("cached")})
        assertEquals(1,proofs)
        assertEquals(2,attempts)
        val revoked=ScmDirectRegistration{proofs++;false}
        repeat(2){
            assertTrue(runCatching{revoked.key{throw ApiError(403,"direct_device_required","","")}}.isFailure)
        }
        assertEquals(2,proofs)
        val conflict=ScmDirectRegistration{proofs++;true}
        assertTrue(runCatching{conflict.key{throw ApiError(409,"direct_key_conflict","","")}}.isFailure)
        assertEquals(2,proofs)
    }

    private suspend fun verifyDirect(ctx:android.content.Context){
        val sender=901L
        val recipient=902L
        val from=ScmPrivateDialog(UUID.randomUUID(),recipient,0)
        val to=ScmPrivateDialog(UUID.randomUUID(),sender,0)
        val source=ScmPrivateHistory(ctx,sender)
        val target=ScmPrivateHistory(ctx,recipient)
        val keys=mutableMapOf<Long,String>()
        val pending=linkedMapOf<String,JSONObject>()
        val signals=java.util.concurrent.ConcurrentHashMap<Long,JSONObject>()
        val states=JSONObject()
        fun session(uid:Long,dialog:ScmPrivateDialog)=ScmDirectSession(ctx,uid,dialog,"test"){action,body->
            when(action){
                "register"->{keys[uid]=body.getString("public_key");JSONObject().put("kid",uid.toString())}
                "signal"->{signals[uid]=body;JSONObject()}
                "signal_get"->JSONObject().put("signal",signals[body.getLong("peer")])
                "keys"->JSONObject().put("keys",JSONArray().put(JSONObject().put("kid",dialog.peer.toString()).put("public_key",keys.getValue(dialog.peer))))
                "put"->{
                    val nonce=body.getString("nonce")
                    pending[nonce]=body.put("sender",uid).put("source",uid.toString())
                    states.put(nonce,"pending")
                    JSONObject().put("state","pending")
                }
                "pull"->JSONObject().put("packets",JSONArray(pending.values.filter{it.getLong("peer")==uid}.take(4)))
                "ack"->{
                    val nonce=body.getString("nonce")
                    pending.remove(nonce)
                    states.put(nonce,body.getString("state"))
                }
                "status"->JSONObject().put("states",states)
                else->error("unexpected action")
            }
        }
        try{
            val left=session(sender,from)
            val right=session(recipient,to)
            left.register();right.register()
            val a=DirectPeer(sender.toString(),keys.getValue(sender))
            val b=DirectPeer(recipient.toString(),keys.getValue(recipient))
            assertEquals(b,left.resolve());assertEquals(a,right.resolve())
            val tx=LiveFrames(ScmDirectCrypto.load(ScmPrivateVault(ctx,sender)),b,a.id,"a","b")
            val rx=LiveFrames(ScmDirectCrypto.load(ScmPrivateVault(ctx,recipient)),a,b.id,"b","a")
            val block=ByteArray(262144){it.toByte()}
            val frame=tx.encode(JSONObject().put("action","block").put("id",UUID.randomUUID().toString()).put("offset",0).put("data",block.direct64()))
            assertTrue(frame.size<270000)
            assertArrayEquals(block,rx.decode(frame).getString("data").directBytes())
            assertTrue(runCatching{rx.decode(frame)}.isFailure)
            assertEquals("hello",rx.decode(tx.encode(JSONObject().put("action","hello"))).getString("action"))
            val text=ScmPrivateMessage(UUID.randomUUID(),from.room,sender,1,"Личное сообщение",null)
            source.save(text);left.enqueue(text,b)
            val bytes=ByteArray(280001){it.toByte()}
            val voice=source.saveRecording(from.room,sender,GoldVoiceRecorder.Recording(bytes,90000),text.id)
            left.enqueue(voice,b)
            val reopened=session(sender,from)
            reopened.register()
            assertEquals(b,reopened.pin())
            reopened.sync(b)
            assertEquals(6,pending.size)
            assertEquals("sent",reopened.savedReceipts(listOf(text))[text.id.toString().replace("-","")])
            val notices=mutableListOf<UUID>()
            assertTrue(right.sync(a){notices.add(it)})
            assertEquals(listOf(text.id),notices)
            assertTrue(pending.isEmpty())
            assertFalse(right.sync(a){error("duplicate notification")})
            assertTrue(pending.isEmpty())
            assertEquals(text.text,target.load(to.room,text.id)?.text)
            assertEquals(text.id,target.load(to.room,voice.id)?.replyTo)
            assertArrayEquals(bytes,target.loadVoice(to.room,voice.id))
            right.receipts(a,target.page(to.room),setOf(text.id.toString()))
            val result=reopened.receipts(b,source.page(from.room),emptySet())
            assertEquals("read",result[text.id.toString().replace("-","")])
            assertEquals("delivered",result[voice.id.toString().replace("-","")])
            withTimeout(75000L){
                val readyA=CompletableDeferred<Unit>()
                val readyB=CompletableDeferred<Unit>()
                val jobs=listOf(
                    launch(Dispatchers.IO){left.link(b,{if(it)readyA.complete(Unit)},{},{_,_->})},
                    launch(Dispatchers.IO){right.link(a,{if(it)readyB.complete(Unit)},{},{_,_->})})
                try{
                    readyA.await();readyB.await()
                    val media=ScmDirectDraft(ctx,sender,from.room)
                    val received=ScmDirectDraft(ctx,recipient,to.room)
                    val f=java.io.File.createTempFile("p2p",".mp4",ctx.cacheDir)
                    try{f.writeBytes(bytes);media.add(android.net.Uri.fromFile(f))}finally{f.delete()}
                    val file=media.entries().single()
                    val mid=checkNotNull(file.id)
                    val photo=ScmPrivateMessage(mid,from.room,sender,55,"video",null,attachment=file)
                    source.save(photo);media.publish(mid)
                    left.enqueue(photo,b);left.sync(b)
                    check(pending.isEmpty())
                    val copy=checkNotNull(target.load(to.room,mid))
                    check(!copy.downloaded)
                    val waiting=checkNotNull(copy.attachment)
                    assertEquals(0L,received.startTransfer(waiting))
                    assertFalse(received.acceptBlock(mid,0L,bytes.copyOfRange(0,262144)))
                    assertEquals(262144L,ScmDirectDraft(ctx,recipient,to.room).startTransfer(waiting))
                    right.download(copy,a)
                    while(target.load(to.room,mid)?.downloaded!=true)delay(100)
                    received.openMedia(checkNotNull(copy.attachment)).use{sourceFile->
                        val data=ByteArray(bytes.size)
                        var at=0
                        while(at<data.size){
                            val amount=sourceFile.readAt(at.toLong(),data,at,data.size-at)
                            require(amount>0);at+=amount
                        }
                        assertArrayEquals(bytes,data)
                    }
                    val current=text.copy(id=UUID.randomUUID(),createdMillis=System.currentTimeMillis())
                    source.save(current)
                    left.enqueue(current,b)
                    left.sync(b)
                    check(runCatching{right.edit(a,current.id,"Чужая правка")}.isFailure)
                    check(runCatching{right.remove(setOf(current.id),a)}.isFailure)
                    left.edit(b,current.id,"Исправление")
                    left.react(b,current.id,"👍")
                    right.react(a,current.id,"🔥")
                    left.sync(b);right.sync(a)
                    withTimeout(10000){
                        while(target.load(to.room,current.id)?.let{it.edited&&it.text=="Исправление"&&it.peerReaction=="👍"&&it.reaction=="🔥"}!=true||
                            source.load(from.room,current.id)?.peerReaction!="🔥")delay(50)
                    }
                    left.react(b,current.id,"👑")
                    right.react(a,current.id,"🥰")
                    left.sync(b);right.sync(a)
                    withTimeout(10000){
                        while(target.load(to.room,current.id)?.let{it.peerReaction=="👑"&&it.reaction=="🥰"}!=true||
                            source.load(from.room,current.id)?.let{it.reaction=="👑"&&it.peerReaction=="🥰"}!=true)delay(50)
                    }
                    right.react(a,current.id,null);right.sync(a)
                    withTimeout(10000){while(source.load(from.room,current.id)?.peerReaction!=null)delay(50)}
                    val temp=UUID.randomUUID()
                    try{
                        val clone=target.forwardLocal(to.room,temp,recipient,setOf(mid)).single()
                        check(clone.forwarded&&clone.id!=mid)
                        right.remove(setOf(mid))
                        right.sync(a)
                        check(target.load(to.room,mid)==null&&source.load(from.room,mid)!=null)
                        ScmDirectDraft(ctx,recipient,temp).openMedia(checkNotNull(clone.attachment)).use{input->
                            val tail=ByteArray(12)
                            check(input.readAt(bytes.size-12L,tail,0,12)==12)
                            assertArrayEquals(bytes.takeLast(12).toByteArray(),tail)
                        }
                    }finally{target.clearRoom(temp)}
                    left.remove(setOf(current.id),b);left.sync(b)
                    withTimeout(10000){while(target.load(to.room,current.id)!=null)delay(50)}
                    check(source.load(from.room,current.id)==null)
                    // One peer leaves first. The reader must exit without cancelling its parent.
                    jobs.first().cancelAndJoin()
                    withTimeout(12000){jobs.last().join()}
                    check(!jobs.last().isCancelled)
                }finally{jobs.forEach{it.cancel()};jobs.joinAll()}
            }
            // With both screens closed, a higher user ID requests an offer from the idle peer.
            signals.clear()
            val idle=ScmDirectRoom(left)
            val outgoing=ScmDirectRoom(right)
            val msg=ScmPrivateMessage(UUID.randomUUID(),to.room,recipient,System.currentTimeMillis(),"В фоне",null)
            target.save(msg)
            right.queue(msg)
            check(right.hasWaiting())
            assertEquals("pending",right.savedReceipts(listOf(msg))[msg.id.toString().replace("-","")])
            right.bindWaiting(a)
            check(!idle.visible&&!outgoing.visible&&right.pending(a))
            val arrived=CompletableDeferred<UUID>()
            withTimeout(45000L){
                val senderJob=launch(Dispatchers.IO){outgoing.exchange(a,{},{})}
                try{
                    while(!left.requested(b))delay(100)
                    val receiverJob=launch(Dispatchers.IO){idle.exchange(b,{arrived.complete(it)},{})}
                    try{
                        assertEquals(msg.id,arrived.await())
                        assertEquals(msg.text,source.load(from.room,msg.id)?.text)
                        while(right.pending(a))delay(50)
                        val key=msg.id.toString().replace("-","")
                        assertEquals("delivered",right.receipts(a,listOf(msg),emptySet())[key])
                        withTimeout(9000){while(outgoing.peerStatus.value!="online")delay(50)}
                        check(!idle.visible)
                        assertEquals("delivered",right.receipts(a,listOf(msg),emptySet())[key])
                        idle.focus(true)
                        idle.typed("Набор текста")
                        withTimeout(7000){while(outgoing.peerStatus.value!="typing")delay(50)}
                        idle.recording=true
                        withTimeout(7000){while(outgoing.peerStatus.value!="recording")delay(50)}
                        idle.typed("");idle.recording=false
                        withTimeout(7000){while(outgoing.peerStatus.value!="online")delay(50)}
                        left.receipts(b,source.page(from.room),setOf(msg.id.toString()))
                        while(right.receipts(a,listOf(msg),emptySet())[key]!="read")delay(50)
                        assertEquals("read",session(recipient,to).savedReceipts(listOf(msg))[key])
                        val route=goldNoticeRoute("direct",0,from.room.toString(),"",0,0,9)
                        assertEquals(from.room.toString(),route?.room)
                        assertNull(goldNoticeRoute("direct",0,"invalid","",0,0,9))
                    }finally{receiverJob.cancelAndJoin()}
                }finally{senderJob.cancelAndJoin()}
            }
        }finally{source.clearRoom(from.room);target.clearRoom(to.room)}
    }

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
            kotlinx.coroutines.runBlocking{verifyDirect(ctx)}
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
