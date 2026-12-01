package com.scm.party

import org.json.JSONObject

/** In-memory cache scoped to one running overlay, actor, and exact round. */
internal class GoldOverlayOffline(private val slot:Int,private val round:String){
    data class Mark(val uid:Long,val done:Boolean,val revision:Long)
    private var revision=0L
    private val pending=linkedMapOf<Long,Mark>()
    var snapshot:JSONObject?=null
        private set
    val pendingCount get()=pending.size
    fun queued()=pending.values.toList()
    fun accept(server:JSONObject):Boolean{
        if(server.optInt("slot")!=slot||server.str("round")!=round)return false
        snapshot=JSONObject(server.toString())
        val rows=snapshot!!.rows("participants")
        val present=rows.map{it.optLong("uid")}.toSet()
        pending.keys.retainAll(present)
        rows.forEach{r->pending[r.optLong("uid")]?.let{r.put("done",it.done)}}
        return true
    }
    fun mark(uid:Long,done:Boolean):Boolean{
        val row=snapshot?.rows("participants")?.firstOrNull{it.optLong("uid")==uid}?:return false
        row.put("done",done)
        pending[uid]=Mark(uid,done,++revision)
        return true
    }
    fun acknowledge(mark:Mark){
        if(pending[mark.uid]==mark)pending.remove(mark.uid)
    }
}
internal fun overlayRetryable(e:Exception):Boolean=when(e){
    is ApiError->e.status in listOf(408,425,429)||e.status in 500..599||(e.status==404&&e.detail in listOf("","unknown_action"))
    is java.io.IOException,is org.json.JSONException->true
    else->false
}
