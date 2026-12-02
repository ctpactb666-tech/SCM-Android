package com.scm.party

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import kotlinx.coroutines.channels.Channel
import java.util.concurrent.TimeUnit

/** Authenticated invalidation socket. Message contents only via authorized delta API. */
internal class GoldChatLive(token:String):AutoCloseable{
    val changes=Channel<Unit>(Channel.CONFLATED)
    @Volatile var connected=false
        private set
    private val request=Request.Builder().url(GOLD_SERVER+"/chat-live").header("Authorization","Bearer "+token).build()
    private val socket=client.newWebSocket(request,object:WebSocketListener(){
        override fun onOpen(webSocket:WebSocket,response:Response){connected=true;changes.trySend(Unit)}
        override fun onMessage(webSocket:WebSocket,text:String){changes.trySend(Unit)}
        override fun onClosed(webSocket:WebSocket,code:Int,reason:String){connected=false;changes.close()}
        override fun onFailure(webSocket:WebSocket,t:Throwable,response:Response?){connected=false;changes.close()}
    })
    override fun close(){socket.cancel();connected=false;changes.close()}
    companion object{private val client=OkHttpClient.Builder().connectTimeout(10,TimeUnit.SECONDS).readTimeout(0,TimeUnit.SECONDS).pingInterval(20,TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()}
}
