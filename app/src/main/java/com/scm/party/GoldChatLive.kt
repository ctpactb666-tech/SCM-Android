package com.scm.party

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import androidx.compose.runtime.staticCompositionLocalOf
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.TimeUnit

/** Authenticated invalidation socket. Message contents only via authorized delta API. */
internal class GoldChatLive(token:String,collections:Boolean=false):AutoCloseable{
    val changes=Channel<Unit>(Channel.CONFLATED)
    @Volatile var connected=false
        private set
    private val request=Request.Builder().url(GOLD_SERVER+if(collections)"/collections-live" else "/chat-live").header("Authorization","Bearer "+token).build()
    private val socket=client.newWebSocket(request,object:WebSocketListener(){
        override fun onOpen(webSocket:WebSocket,response:Response){connected=true;changes.trySend(Unit)}
        override fun onMessage(webSocket:WebSocket,text:String){changes.trySend(Unit)}
        override fun onClosing(webSocket:WebSocket,code:Int,reason:String){connected=false;changes.close();webSocket.close(code,null)}
        override fun onClosed(webSocket:WebSocket,code:Int,reason:String){connected=false;changes.close()}
        override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){connected=false;changes.close()}
    })
    override fun close(){socket.cancel();connected=false;changes.close()}
    companion object{private val client=OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(0,TimeUnit.SECONDS).pingInterval(20,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()}
}

// One collection socket per authenticated foreground session. Each visible screen
// independently consumes coalesced invalidations without canceling an in-flight write.
internal val LocalScmCollectionChanges=staticCompositionLocalOf<StateFlow<Long>>{MutableStateFlow(0L)}
internal suspend fun scmAwaitCollectionChange(events:StateFlow<Long>,seen:Long,timeout:Long=30000L){
    withTimeoutOrNull(timeout){events.first{it!=seen}}
}

/** Consume coalesced revisions without losing a change received during a slow refresh. */
internal suspend fun scmConsumeCollectionChanges(events:StateFlow<Long>,onChange:suspend ()->Unit){
    var seen=events.value
    while(true){
        scmAwaitCollectionChange(events,seen)
        val next=events.value
        if(next!=seen){seen=next;onChange()}
    }
}

/** A broken websocket must not reconnect continuously; HTTP refresh remains independent. */
internal fun chatReconnectDelay(failures:Int):Long=(5000L*(1L shl failures.coerceIn(0,3))).coerceAtMost(30000L)
internal fun chatDeltaAdvanced(previousRevision:Long,previousEpoch:Long,revision:Long,epoch:Long):Boolean=revision>previousRevision||epoch!=previousEpoch

/** Read-only snapshot fallback: never bypass authentication or access denials. */
internal fun chatMayFallback(status:Int):Boolean=status in listOf(400,404,405,408,409,422)||status in 500..599
internal fun chatHistoryRetryDelay(failures:Int):Long=(2000L*(1L shl (failures-1).coerceIn(0,4))).coerceAtMost(15000L)
