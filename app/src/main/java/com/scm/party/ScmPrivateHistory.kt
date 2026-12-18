package com.scm.party

import android.content.Context
import org.json.JSONObject
import java.util.UUID

/** Local record format; transport and delivery acknowledgements are deliberately separate. */
internal data class ScmPrivateMessage(
    val id:UUID,
    val room:UUID,
    val sender:Long,
    val createdMillis:Long,
    val text:String?,
    val voice:UUID?
){
    init{
        require(sender>0&&createdMillis>0)
        require((text!=null) xor (voice!=null))
        require(text==null||text.isNotBlank()&&text.length<=16000)
    }
    fun encode():ByteArray=JSONObject().put("schema",1).put("id",id.toString())
        .put("room",room.toString()).put("sender",sender).put("created",createdMillis)
        .put("text",text?:JSONObject.NULL).put("voice",voice?.toString()?:JSONObject.NULL)
        .toString().toByteArray(Charsets.UTF_8)
    companion object{
        fun decode(bytes:ByteArray):ScmPrivateMessage{
            val obj=JSONObject(bytes.toString(Charsets.UTF_8))
            require(obj.getInt("schema")==1)
            return ScmPrivateMessage(UUID.fromString(obj.getString("id")),UUID.fromString(obj.getString("room")),
                obj.getLong("sender"),obj.getLong("created"),
                if(obj.isNull("text"))null else obj.getString("text"),
                if(obj.isNull("voice"))null else UUID.fromString(obj.getString("voice")))
        }
    }
}

/** Authenticated local account storage. No network calls or plaintext files. */
internal class ScmPrivateHistory(context:Context,uid:Long){
    private val vault=ScmPrivateVault(context,uid)
    private fun slot(kind:String,id:UUID)=UUID.nameUUIDFromBytes("scm-private-v1:$kind:$id".toByteArray(Charsets.UTF_8))
    fun save(message:ScmPrivateMessage){vault.put(message.room,slot("message",message.id),message.encode())}
    fun load(room:UUID,id:UUID):ScmPrivateMessage?=vault.get(room,slot("message",id))?.let{
        ScmPrivateMessage.decode(it).also{message->require(message.room==room&&message.id==id)}
    }
    fun saveVoice(room:UUID,id:UUID,audio:ByteArray){require(audio.size in 1..GoldVoiceApi.MAX_BYTES);vault.put(room,slot("voice",id),audio)}
    fun loadVoice(room:UUID,id:UUID):ByteArray?=vault.get(room,slot("voice",id))
    fun removeMessage(room:UUID,id:UUID){vault.remove(room,slot("message",id))}
    fun removeVoice(room:UUID,id:UUID){vault.remove(room,slot("voice",id))}
    fun clearRoom(room:UUID):Boolean=vault.clearRoom(room)
}
