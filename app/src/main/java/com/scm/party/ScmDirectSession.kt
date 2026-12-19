package com.scm.party

import android.content.Context
import org.json.JSONObject
import org.json.JSONArray
import java.util.UUID
import java.io.ByteArrayOutputStream
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal data class DirectPeer(val id:String,val bundle:String)
internal class ScmDirectSession(context:Context,private val uid:Long,private val dialog:ScmPrivateDialog,private val token:String,private val transport:(suspend (String,JSONObject)->JSONObject)?=null){
    private val vault=ScmPrivateVault(context,uid)
    private val history=ScmPrivateHistory(context,uid)
    private val room=dialog.room
    private val peer=dialog.peer
    private val mutex=Mutex()
    private val crypto by lazy{ScmDirectCrypto.load(vault)}
    private var self=""
    private fun slot(key:String)=UUID.nameUUIDFromBytes("direct-v1:$key".toByteArray())
    private fun idOf(id:UUID)=id.toString().replace("-","")
    private fun nonce(id:UUID,i:Int,count:Int)=if(i==count-1)idOf(id) else idOf(slot("$id:$i"))
    private fun binding(source:String,target:String,from:Long,to:Long,n:String)=
        "SCM-DIRECT-1|$from|$to|$source|$target|$n".toByteArray()
    private fun json(key:String)=vault.get(room,slot(key))?.let{JSONObject(it.decodeToString())}?:JSONObject()
    private fun write(key:String,data:JSONObject)=vault.put(room,slot(key),data.toString().toByteArray())
    private suspend fun call(action:String,body:JSONObject)=transport?.invoke(action,body)?:goldHttp("/chat/direct_$action",token,body,max=1024*1024).json()
    private fun request()=JSONObject().put("peer",peer)
    fun pin():DirectPeer?{
        val value=json("verified")
        if(!value.has("kid"))return null
        return DirectPeer(value.getString("kid"),value.getString("key"))
    }
    suspend fun trust(remote:DirectPeer?)=mutex.withLock{
        if(remote==null)vault.remove(room,slot("verified"))
        else write("verified",JSONObject().put("kid",remote.id).put("key",remote.bundle))
    }
    suspend fun isBlocked():Boolean{
        val rows=call("blocks",JSONObject()).getJSONArray("peers")
        return (0 until rows.length()).any{rows.getLong(it)==peer}
    }
    suspend fun clear()=mutex.withLock{check(history.clearRoom(room))}
    suspend fun block(value:Boolean){
        call("block",request().put("blocked",value))
        if(value)trust(null)
    }
    suspend fun register():String{
        self=call("register",JSONObject().put("public_key",crypto.bundle)).getString("kid")
        return directCode(crypto.bundle)
    }
    suspend fun keys():List<DirectPeer>{
        val rows=call("keys",request()).getJSONArray("keys")
        return List(rows.length()){i->
            val row=rows.getJSONObject(i)
            DirectPeer(row.getString("kid"),row.getString("public_key"))
        }
    }

    // Only explicit sends after verification enter this queue. Old history is never scanned for delivery.
    suspend fun enqueue(message:ScmPrivateMessage,remote:DirectPeer)=mutex.withLock{
        require(message.sender==uid&&message.room==room&&pin()==remote)
        val audio=message.voice?.let{checkNotNull(history.loadVoice(room,it))}
        val count=if(audio==null)1 else (audio.size+59999)/60000
        val id=message.id
        val out=json("out")
        require(out.length()<256)
        repeat(count){i->
            val n=nonce(id,i,count)
            val body=JSONObject().put("id",id.toString()).put("part",i).put("count",count)
                .put("reply",message.replyTo?.toString())
            if(audio==null)body.put("text",message.text)
            else body.put("voice",audio.copyOfRange(i*60000,minOf(audio.size,(i+1)*60000)).direct64())
            val packet=crypto.seal(remote.bundle,binding(self,remote.id,uid,peer,n),body.toString().toByteArray())
            require(packet.size<=96*1024)
            vault.put(room,slot("tx:$n"),packet)
        }
        out.put(id.toString(),JSONObject().put("count",count).put("target",remote.id).put("source",self)
            .put("created",System.currentTimeMillis()).put("next",0))
        write("out",out)
    }
    private suspend fun flush(remote:DirectPeer){
        val out=json("out")
        for(key in out.keys().asSequence().toList()){
            val info=out.getJSONObject(key)
            val id=UUID.fromString(key)
            val count=info.getInt("count")
            if(info.getString("target")!=remote.id||info.getString("source")!=self||
                history.load(room,id)==null||System.currentTimeMillis()-info.getLong("created")>23*3600000L){
                repeat(count){vault.remove(room,slot("tx:"+nonce(id,it,count)))}
                out.remove(key);write("out",out);continue
            }
            for(i in info.getInt("next") until count){
                val n=nonce(id,i,count)
                val bytes=checkNotNull(vault.get(room,slot("tx:$n")))
                val response=call("put",request().put("target",remote.id).put("nonce",n).put("payload",bytes.direct64()))
                check(response.getString("state") in setOf("pending","delivered","read"))
                info.put("next",i+1);write("out",out)
                vault.remove(room,slot("tx:$n"))
            }
            out.remove(key);write("out",out)
        }
    }
    private suspend fun ack(remote:DirectPeer,n:String,state:String){
        call("ack",request().put("source",remote.id).put("nonce",n).put("state",state))
    }
    private fun receive(remote:DirectPeer,row:JSONObject):Boolean{
        require(row.getLong("sender")==peer&&row.getString("source")==remote.id)
        val n=row.getString("nonce")
        val bytes=crypto.unseal(remote.bundle,binding(remote.id,self,peer,uid,n),row.getString("payload").directBytes())
        val body=JSONObject(bytes.decodeToString())
        val id=UUID.fromString(body.getString("id"))
        val part=body.getInt("part")
        val count=body.getInt("count")
        require(id.version()==4&&count in 1..35&&part in 0 until count&&nonce(id,part,count)==n)
        val reply=if(body.isNull("reply"))null else UUID.fromString(body.getString("reply"))
        val marker=slot("seen:$id")
        if(vault.get(room,marker)!=null)return false
        val previous=history.load(room,id)
        if(previous!=null){require(previous.sender==peer);return false}
        val voice=body.has("voice")
        val value=if(voice)null else body.getString("text").also{require(count==1&&it.isNotBlank()&&it.length<=16000)}
        if(voice){
            val data=body.getString("voice").directBytes()
            require(data.size in 1..60000)
            vault.put(room,slot("rx:$id:$part"),data)
            if(part<count-1)return false
            val out=ByteArrayOutputStream()
            repeat(count){out.write(checkNotNull(vault.get(room,slot("rx:$id:$it"))))}
            history.saveVoice(room,id,out.toByteArray())
        }
        history.save(ScmPrivateMessage(id,room,peer,System.currentTimeMillis(),value,if(voice)id else null,replyTo=reply))
        vault.put(room,marker,byteArrayOf(1))
        if(voice)repeat(count){vault.remove(room,slot("rx:$id:$it"))}
        return true
    }
    suspend fun sync(remote:DirectPeer):Boolean=mutex.withLock{
        check(pin()==remote)
        var changed=false
        val rows=call("pull",request().put("source",remote.id)).getJSONArray("packets")
        for(i in 0 until rows.length()){
            val row=rows.getJSONObject(i)
            val saved=receive(remote,row)
            if(saved)changed=true
            ack(remote,row.getString("nonce"),"delivered")
        }
        flush(remote)
        changed
    }
    suspend fun receipts(remote:DirectPeer,messages:List<ScmPrivateMessage>,visible:Set<String>):Map<String,String>{
        val incoming=messages.filter{it.sender==peer&&it.id.toString() in visible}
        for(m in incoming){
            val marker=slot("seen:"+m.id)
            if(vault.get(room,marker)?.firstOrNull()!=1.toByte())continue
            try{ack(remote,idOf(m.id),"read")}catch(e:ApiError){if(e.status!=404)throw e}
            vault.put(room,marker,byteArrayOf(2))
        }
        val ids=messages.filter{it.sender==uid}.take(100).map{idOf(it.id)}
        if(ids.isEmpty())return emptyMap()
        val states=call("status",request().put("target",remote.id).put("nonces",JSONArray(ids))).getJSONObject("states")
        val result=mutableMapOf<String,String>()
        for(id in ids){
            val key=slot("state:$id")
            val state=states.optString(id)
            val old=vault.get(room,key)?.decodeToString().orEmpty()
            if(state.isNotBlank()&&state!=old)vault.put(room,key,state.toByteArray())
            result[id]=state.ifBlank{old}
        }
        return result
    }
}
