package com.scm.party

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** A bounded private outbox. Each outgoing message retains the same server idempotency key. */
internal object GoldChatOutbox {
    const val LIMIT=50
    private fun prefs(ctx:Context)=ctx.getSharedPreferences("scm_chat_outbox",Context.MODE_PRIVATE)
    private fun key(uid:Long,room:String)="$uid:$room"
    fun load(ctx:Context,uid:Long,room:String):List<JSONObject>{
        if(uid<=0)return emptyList()
        return runCatching{
            val rows=JSONArray(prefs(ctx).getString(key(uid,room),"[]"))
            (0 until rows.length()).mapNotNull{rows.optJSONObject(it)}.take(LIMIT).map{
                // Avoid automatic replay of requests that may have exceeded server deduplication retention.
                if(System.currentTimeMillis()/1000.0-it.optDouble("created",0.0)>6*86400)it.put("failed",true).put("expired",true)
                it
            }
        }.getOrDefault(emptyList())
    }
    fun save(ctx:Context,uid:Long,room:String,rows:List<JSONObject>){
        if(uid<=0)return
        val editor=prefs(ctx).edit()
        if(rows.isEmpty())editor.remove(key(uid,room))else editor.putString(key(uid,room),JSONArray(rows).toString())
        editor.apply()
    }
    fun clear(ctx:Context,uid:Long){
        val prefs=prefs(ctx);val editor=prefs.edit()
        prefs.all.keys.filter{it.startsWith("$uid:")}.forEach{editor.remove(it)}
        editor.apply()
    }
}
