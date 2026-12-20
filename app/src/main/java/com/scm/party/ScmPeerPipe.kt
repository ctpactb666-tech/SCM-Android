package com.scm.party

import android.content.Context
import org.webrtc.*
import java.nio.ByteBuffer
import java.util.UUID
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** The server exchanges signed descriptions only. DataChannel runs directly, without TURN. */
internal class ScmPeerPipe(context:Context,private val initiator:Boolean,private val signal:suspend (JSONObject?)->JSONObject?):ScmWire{
    companion object{
        private var factory:PeerConnectionFactory?=null
        @Synchronized private fun factory(context:Context):PeerConnectionFactory{
            factory?.let{return it}
            PeerConnectionFactory.initialize(PeerConnectionFactory.InitializationOptions.builder(context.applicationContext).createInitializationOptions())
            return PeerConnectionFactory.builder().createPeerConnectionFactory().also{factory=it}
        }
    }
    override var acceptedRound=""
        private set
    override var supportsChanges=false
        private set
    private val complete=CompletableDeferred<Unit>()
    private val opened=CompletableDeferred<Unit>()
    private val packets=Channel<ByteArray>(128)
    private val writer=Mutex()
    @Volatile private var closed=false
    private val pc=checkNotNull(factory(context).createPeerConnection(
        PeerConnection.RTCConfiguration(listOf("stun:stun.l.google.com:19302","stun:stun.cloudflare.com:3478")
            .map{PeerConnection.IceServer.builder(it).createIceServer()}),
        object:PeerConnection.Observer{
            override fun onSignalingChange(state:PeerConnection.SignalingState){}
            override fun onIceConnectionChange(state:PeerConnection.IceConnectionState){
                if(state==PeerConnection.IceConnectionState.FAILED||state==PeerConnection.IceConnectionState.CLOSED){packets.close();opened.completeExceptionally(java.io.IOException("ICE closed"))}
            }
            override fun onIceConnectionReceivingChange(receiving:Boolean){}
            override fun onIceGatheringChange(state:PeerConnection.IceGatheringState){
                if(state==PeerConnection.IceGatheringState.COMPLETE)complete.complete(Unit)
            }
            override fun onIceCandidate(candidate:IceCandidate){}
            override fun onIceCandidatesRemoved(candidates:Array<out IceCandidate>){}
            override fun onAddStream(stream:MediaStream){}
            override fun onRemoveStream(stream:MediaStream){}
            override fun onDataChannel(channel:DataChannel){}
            override fun onRenegotiationNeeded(){}
            override fun onAddTrack(receiver:RtpReceiver,streams:Array<out MediaStream>){}
        }))
    private val dc=checkNotNull(pc.createDataChannel("scm-direct-v1",DataChannel.Init().apply{negotiated=true;id=0;ordered=true}))
    init{
        dc.registerObserver(object:DataChannel.Observer{
            override fun onBufferedAmountChange(previousAmount:Long){}
            override fun onStateChange(){
                when(dc.state()){
                    DataChannel.State.OPEN->opened.complete(Unit)
                    DataChannel.State.CLOSED,DataChannel.State.CLOSING->packets.close()
                    else->Unit
                }
            }
            override fun onMessage(buffer:DataChannel.Buffer){
                if(!buffer.binary||buffer.data.remaining() !in 1..16385){packets.close();return}
                val bytes=ByteArray(buffer.data.remaining())
                buffer.data.get(bytes)
                if(!packets.trySend(bytes).isSuccess)packets.close()
            }
        })
    }
    private suspend fun sdp(start:(SdpObserver)->Unit):SessionDescription?{
        val result=CompletableDeferred<SessionDescription?>()
        start(object:SdpObserver{
            override fun onCreateSuccess(value:SessionDescription){result.complete(value)}
            override fun onSetSuccess(){result.complete(null)}
            override fun onCreateFailure(reason:String){result.completeExceptionally(IllegalStateException("create SDP"))}
            override fun onSetFailure(reason:String){result.completeExceptionally(IllegalStateException("set SDP"))}
        })
        return result.await()
    }
    private suspend fun publish(round:String){
        val desc=checkNotNull(sdp{if(initiator)pc.createOffer(it,MediaConstraints())else pc.createAnswer(it,MediaConstraints())})
        sdp{pc.setLocalDescription(it,desc)}
        withTimeoutOrNull(6000){complete.await()}
        val value=checkNotNull(pc.localDescription)
        signal(JSONObject().put("changes",1).put("round",round).put("type",value.type.canonicalForm()).put("sdp",value.description))
    }
    override suspend fun connect()=withTimeout(32000L){
        val round=UUID.randomUUID().toString()
        if(initiator)publish(round)
        var polls=0
        while(true){
            val other=signal(null)
            if(other!=null&&other.optString("type")==if(initiator)"answer" else "offer"){
                if(!initiator||other.getString("round")==round){
                    acceptedRound=other.getString("round")
                    supportsChanges=other.optInt("changes")==1
                    val type=if(initiator)SessionDescription.Type.ANSWER else SessionDescription.Type.OFFER
                    sdp{pc.setRemoteDescription(it,SessionDescription(type,other.getString("sdp")))}
                    if(!initiator)publish(other.getString("round"))
                    break
                }
            }
            delay(when(++polls){1,2,3->1200L;4,5->2400L;else->4000L})
        }
        withTimeout(8500L){opened.await()}
    }
    override suspend fun send(row:JSONObject)=writer.withLock{
        check(!closed)
        val bytes=row.toString().toByteArray()
        require(bytes.size<=524288)
        var at=0
        while(at<bytes.size){
            while(dc.bufferedAmount()>384*1024L){check(!closed&&dc.state()==DataChannel.State.OPEN);delay(10)}
            val n=minOf(bytes.size-at,16384)
            val packet=ByteBuffer.allocateDirect(n+1)
            packet.put((if(at+n==bytes.size)1 else 0).toByte())
            packet.put(bytes,at,n);packet.flip()
            check(dc.send(DataChannel.Buffer(packet,true)))
            at+=n
        }
    }
    override suspend fun read():JSONObject?{
        val out=ByteArrayOutputStream()
        while(true){
            val bytes=packets.receiveCatching().getOrNull()?:run{
                if(out.size()!=0)throw java.io.EOFException("Truncated direct message")
                return null
            }
            require(out.size()+bytes.size<=524289)
            out.write(bytes,1,bytes.size-1)
            if(bytes[0].toInt()==1)return JSONObject(out.toString("UTF-8"))
        }
    }
    override suspend fun close()=withContext(NonCancellable+Dispatchers.IO){
        closed=true
        packets.close()
        writer.withLock{
            dc.unregisterObserver()
            dc.close()
            dc.dispose()
            pc.dispose()
        }
    }
}
