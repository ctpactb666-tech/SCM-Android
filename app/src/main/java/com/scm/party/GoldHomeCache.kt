package com.scm.party

import android.content.Context
import org.json.JSONObject
import org.json.JSONArray
import java.security.MessageDigest

/** Read-only snapshot. Never supplies role/permissions or enables transactions. */
internal class GoldHomeCache(ctx:Context){
    private val prefs=ctx.getSharedPreferences("scm_home_cache_v1",Context.MODE_PRIVATE)
    private fun scope(token:String)="home-v1:"+MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString(""){"%02x".format(it)}
    fun save(token:String,home:JSONObject){
        val profile=home.optJSONObject("profile")?:return
        val uid=profile.optLong("uid")
        if(uid<=0)return
        val rounds=JSONArray()
        home.rows("collections").filter{it.optInt("slot") in 1..2}.forEach{
            rounds.put(json("slot" to it.optInt("slot"),"open" to it.optBoolean("open"),"time" to it.str("time")))
        }
        val snapshot=json("uid" to uid,"nickname" to profile.str("nickname"),"tag" to profile.str("tag"),"collections" to rounds,"saved_at" to System.currentTimeMillis())
        val encoded=ScmCacheCipher.seal(snapshot.toString(),scope(token))
        prefs.edit().putString("snapshot",encoded).commit()
    }
    fun load(token:String):JSONObject?=runCatching{
        val value=prefs.getString("snapshot",null)?:return null
        val result=JSONObject(ScmCacheCipher.open(value,scope(token)))
        val age=System.currentTimeMillis()-result.optLong("saved_at")
        result.takeIf{it.optLong("uid")>0&&age in 0..86400000L}
    }.getOrNull()
    fun clear(){prefs.edit().remove("snapshot").commit()}
}
