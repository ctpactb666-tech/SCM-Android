package com.scm.party

import android.content.Context
import org.json.JSONObject
import org.json.JSONArray
import java.security.MessageDigest

/** Read-only snapshot. Never supplies role/permissions or enables transactions. */
internal class GoldHomeCache(ctx:Context){
    private val appContext=ctx.applicationContext
    private val prefs=ctx.getSharedPreferences("scm_home_cache_v1",Context.MODE_PRIVATE)
    private val invalidated=mutableSetOf<String>()
    private fun scope(token:String)="home-v1:"+MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString(""){"%02x".format(it)}
    @Synchronized fun save(token:String,home:JSONObject){
        if(scope(token) in invalidated)return
        val profile=home.optJSONObject("profile")?:return
        val uid=profile.optLong("uid")
        if(uid<=0)return
        val rounds=JSONArray()
        home.rows("collections").filter{it.optInt("slot") in 1..2}.forEach{
            val capacity=JSONObject()
            val source=it.optJSONObject("capacity")
            for(role in listOf("dealer","sponsor","guest","ticket")) {
                val entry=source?.optJSONObject(role)?:continue
                val safe=JSONObject()
                for(field in listOf("free","limit","occupied","confirmed","pending")) if(entry.has(field)&&!entry.isNull(field)) safe.put(field,entry.optInt(field))
                capacity.put(role,safe)
            }
            val round=json("slot" to it.optInt("slot"),"open" to it.optBoolean("open"),"time" to it.str("time"),"capacity" to capacity,"guest_mode" to it.str("guest_mode"))
            if(it.has("diamonds_only") && !it.isNull("diamonds_only")) round.put("diamonds_only",it.optBoolean("diamonds_only"))
            // Preserve the server's admission decision, including an empty list for a full round.
            it.optJSONArray("available_roles")?.let { roles ->
                val safeRoles=JSONArray()
                for(index in 0 until roles.length()) roles.optString(index).takeIf { role -> role in listOf("dealer","sponsor","guest") }?.let { safeRoles.put(it) }
                round.put("available_roles",safeRoles)
            }
            rounds.put(round)
        }
        val snapshot=json("uid" to uid,"nickname" to profile.str("nickname"),"tag" to profile.str("tag"),"collections" to rounds,"saved_at" to System.currentTimeMillis())
        val encoded=ScmCacheCipher.seal(snapshot.toString(),scope(token))
        prefs.edit().putString("snapshot",encoded).commit()
        ScmRoundWidget.refresh(appContext)
    }
    @Synchronized fun load(token:String):JSONObject?=runCatching{
        if(scope(token) in invalidated)return null
        val value=prefs.getString("snapshot",null)?:return null
        val result=JSONObject(ScmCacheCipher.open(value,scope(token)))
        val age=System.currentTimeMillis()-result.optLong("saved_at")
        result.takeIf{it.optLong("uid")>0&&age in 0..86400000L}
    }.getOrNull()
    @Synchronized fun clear(token:String?=null){
        token?.let{invalidated.add(scope(it))}
        prefs.edit().remove("snapshot").commit()
        ScmRoundWidget.refresh(appContext)
    }
}

/** Preserve fast startup retries, then reduce load during sustained outages. */
internal fun scmHomeRefreshDelay(ready:Boolean,failures:Int):Long {
    if(failures<=0)return if(ready)30000L else 5000L
    return (5000L * (1L shl (failures-1).coerceIn(0,4))).coerceAtMost(60000L)
}
