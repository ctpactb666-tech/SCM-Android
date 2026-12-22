package com.scm.party

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal data class ScmPrivateDialog(val room:UUID,val peer:Long,val updatedMillis:Long,val nickname:String="",val tag:String="",val avatarVersion:String=""){
    init{require(peer>0&&updatedMillis>=0)}
}

/** Encrypted local directory, not an authoritative server membership list. */
internal class ScmPrivateDirectory(context:Context,uid:Long){
    private val vault=ScmPrivateVault(context,uid)
    private val owner=uid
    fun list():List<ScmPrivateDialog> = synchronized(lock){read().sortedByDescending{it.updatedMillis}}
    fun open(peer:Long,nickname:String,tag:String,avatarVersion:String?=null):ScmPrivateDialog=synchronized(lock){
        require(peer>0&&peer!=owner)
        val rows=read()
        val existing=rows.firstOrNull{it.peer==peer}
        val dialog=existing?.copy(nickname=nickname.ifBlank{existing.nickname},tag=tag.ifBlank{existing.tag},avatarVersion=avatarVersion?:existing.avatarVersion)
            ?:ScmPrivateDialog(UUID.randomUUID(),peer,System.currentTimeMillis(),nickname,tag,avatarVersion.orEmpty())
        write(rows.filterNot{it.peer==peer}+dialog)
        dialog
    }
    // Merge metadata without reviving a removed room or changing conversation order.
    fun setAvatar(room:UUID,peer:Long,version:String)=synchronized(lock){
        val rows=read()
        val row=rows.firstOrNull{it.room==room && it.peer==peer}?:return@synchronized
        if(row.avatarVersion!=version)write(rows.map{if(it.room==room)it.copy(avatarVersion=version)else it})
    }
    fun touch(room:UUID):Boolean=synchronized(lock){
        val rows=read()
        if(rows.none{it.room==room})return@synchronized false
        write(rows.map{if(it.room==room)it.copy(updatedMillis=maxOf(it.updatedMillis+1,System.currentTimeMillis()))else it})
        true
    }
    fun upsert(dialog:ScmPrivateDialog)=synchronized(lock){
        require(dialog.peer!=owner&&dialog.room!=directoryRoom)
        val rows=read()
        require(rows.none{it.room==dialog.room&&it.peer!=dialog.peer})
        require(rows.none{it.peer==dialog.peer&&it.room!=dialog.room})
        val current=rows.firstOrNull{it.room==dialog.room}
        val merged=if(current==null)dialog else dialog.copy(avatarVersion=current.avatarVersion,
            updatedMillis=maxOf(current.updatedMillis,dialog.updatedMillis))
        write(rows.filterNot{it.room==dialog.room}+merged)
    }
    /** Removes the directory entry only. History deletion is a separate explicit operation. */
    fun remove(room:UUID)=synchronized(lock){write(read().filterNot{it.room==room})}
    private fun read():List<ScmPrivateDialog>{
        val bytes=vault.get(directoryRoom,directoryRecord)?:return emptyList()
        val obj=JSONObject(bytes.toString(Charsets.UTF_8))
        require(obj.getInt("schema")==1)
        val rows=obj.getJSONArray("dialogs")
        require(rows.length()<=10000)
        return List(rows.length()){i->
            val row=rows.getJSONObject(i)
            ScmPrivateDialog(UUID.fromString(row.getString("room")),row.getLong("peer"),row.getLong("updated"),row.optString("nickname"),row.optString("tag"),row.str("avatar_version"))
        }.also{require(it.distinctBy{row->row.room}.size==it.size&&it.distinctBy{row->row.peer}.size==it.size)}
    }
    private fun write(rows:List<ScmPrivateDialog>){
        require(rows.size<=10000)
        val array=JSONArray()
        rows.forEach{array.put(JSONObject().put("room",it.room.toString()).put("peer",it.peer).put("updated",it.updatedMillis).put("nickname",it.nickname).put("tag",it.tag).put("avatar_version",it.avatarVersion))}
        vault.put(directoryRoom,directoryRecord,JSONObject().put("schema",1).put("dialogs",array).toString().toByteArray(Charsets.UTF_8))
    }
    companion object{
        private val lock=Any()
        private val directoryRoom=UUID.fromString("00000000-0000-0000-0000-000000000001")
        private val directoryRecord=UUID.fromString("00000000-0000-0000-0000-000000000002")
    }
}
