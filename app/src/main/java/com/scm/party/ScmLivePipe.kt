package com.scm.party

import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.*
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.nio.ByteBuffer
import java.util.UUID
import java.util.concurrent.TimeUnit

internal interface ScmWire {
    val acceptedRound:String
    val supportsChanges:Boolean
    suspend fun connect()
    suspend fun send(row:JSONObject)
    suspend fun read():JSONObject?
    suspend fun close()
}

// A fresh challenge per endpoint binds every signed frame to this connection and direction.
internal class LiveFrames(private val crypto:ScmDirectCrypto,private val remote:DirectPeer,
    private val self:String,private val mine:String,private val theirs:String){
    private var sent=0L
    private var received=0L
    private fun context(source:String,target:String,a:String,b:String,n:Long)=
        "SCM-LIVE-1|$source|$target|$a|$b|$n".toByteArray()
    fun encode(row:JSONObject):ByteArray{
        val raw=if(row.optString("action")=="block")row.getString("data").directBytes() else null
        val head=if(raw==null)row else JSONObject().put("action","block").put("id",row.getString("id")).put("offset",row.getLong("offset"))
        val header=head.toString().toByteArray()
        val body=ByteBuffer.allocate(4+header.size+(raw?.size?:0)).putInt(header.size).put(header)
        if(raw!=null)body.put(raw)
        return crypto.seal(remote.bundle,context(self,remote.id,mine,theirs,sent++),body.array())
    }
    fun decode(packet:ByteArray):JSONObject{
        val bytes=ByteBuffer.wrap(crypto.unseal(remote.bundle,context(remote.id,self,theirs,mine,received),packet))
        val length=bytes.int
        require(length in 1..bytes.remaining())
        val header=ByteArray(length)
        bytes.get(header)
        val row=JSONObject(header.decodeToString())
        if(row.optString("action")=="block"){
            require(bytes.remaining() in 1..262144)
            val block=ByteArray(bytes.remaining());bytes.get(block)
            row.put("data",block.direct64())
        }else require(!bytes.hasRemaining())
        received++
        return row
    }
}

internal class ScmLivePipe(private val token:String,private val peer:Long,private val self:String,
    private val remote:DirectPeer,private val crypto:ScmDirectCrypto,private val lane:String="media"):ScmWire{
    init{require(lane=="media"||lane=="text")}
    private val frameLimit get()=if(lane=="text")65536 else 393216
    companion object{
        private val client=OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
            .connectTimeout(9,TimeUnit.SECONDS).pingInterval(12,TimeUnit.SECONDS).build()
    }
    override val acceptedRound=""
    override val supportsChanges=true
    private val queue=Channel<ByteArray>(16)
    private val ready=CompletableDeferred<Unit>()
    private val writer=Mutex()
    private var socket:WebSocket?=null
    private lateinit var frames:LiveFrames
    override suspend fun connect(){
        val request=Request.Builder().url(GOLD_SERVER+"/direct-live"+if(lane=="text")"/text" else "")
            .header("Authorization","Bearer $token").header("X-SCM-Peer",peer.toString())
            .header("X-SCM-Target",remote.id).build()
        val ws=client.newWebSocket(request,object:WebSocketListener(){
            override fun onMessage(webSocket:WebSocket,text:String){
                if(text=="ready")ready.complete(Unit) else webSocket.cancel()
            }
            override fun onMessage(webSocket:WebSocket,bytes:ByteString){
                if(bytes.size !in 16 until frameLimit || !queue.trySend(bytes.toByteArray()).isSuccess)webSocket.cancel()
            }
            override fun onClosing(webSocket:WebSocket,code:Int,reason:String){
                queue.close();ready.completeExceptionally(java.io.EOFException());webSocket.close(1000,null)
            }
            override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){
                ready.completeExceptionally(t);queue.close(t)
            }
        })
        socket=ws
        withTimeout(70000L){
            ready.await()
            val challenge=UUID.randomUUID().toString()
            check(ws.send(challenge.toByteArray().toByteString()))
            val other=UUID.fromString(queue.receive().decodeToString()).toString()
            require(other!=challenge)
            frames=LiveFrames(crypto,remote,self,challenge,other)
            send(JSONObject().put("action","hello"))
            check(read()?.optString("action")=="hello")
        }
    }
    override suspend fun send(row:JSONObject){
        writer.withLock{
            val ws=checkNotNull(socket)
            withTimeout(15000L){
                while(ws.queueSize()>524288L){delay(15)}
                val packet=frames.encode(row)
                require(packet.size in 16 until frameLimit)
                check(ws.send(packet.toByteString()))
            }
        }
    }
    override suspend fun read():JSONObject?{
        val bytes=withTimeout(26000L){queue.receiveCatching().getOrNull()}?:return null
        return frames.decode(bytes)
    }
    override suspend fun close(){socket?.cancel();queue.close()}
}
