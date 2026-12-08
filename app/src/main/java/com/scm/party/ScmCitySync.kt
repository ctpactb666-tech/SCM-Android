package com.scm.party

import org.json.JSONObject
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class ScmCitySync(private val token: String) {
    private val lock = Mutex()
    private val stream = UUID.randomUUID().toString()
    private var sequence = 0L
    private var pendingMotion: JSONObject? = null

    suspend fun snapshot(): JSONObject = lock.withLock {
        request("/api/city/state",token)
    }

    suspend fun action(operation: JSONObject): JSONObject = lock.withLock {
        require(operation.optString("action") !in setOf("", "move"))
        require(operation.optString("request_key").matches(Regex("[A-Za-z0-9_-]{16,80}")))
        // Resolve an ambiguous motion response before changing the server scene or vehicle.
        pendingMotion?.let { pending ->
            request("/api/city/action",token,true,pending)
            pendingMotion=null
        }
        request("/api/city/action",token,true,operation)
    }

    suspend fun move(x: Double,y: Double,angle: Double,drivingSeconds: Double): JSONObject = lock.withLock {
        require(listOf(x,y,angle,drivingSeconds).all { it.isFinite() })
        require(drivingSeconds in 0.0..12.0)
        val body = pendingMotion ?: JSONObject().put("action","move")
            .put("stream",stream).put("seq",++sequence)
            .put("x",x).put("y",y).put("angle",angle)
            .put("driving_seconds",drivingSeconds).also { pendingMotion=it }
        val result=request("/api/city/action",token,true,body)
        val ack=result.optJSONObject("state")?.optJSONObject("_motion_ack")
            ?: result.optJSONObject("ack")
        if(ack?.optString("stream")==stream && ack.optLong("seq")>sequence) {
            sequence=ack.optLong("seq")
        }
        // A server-side rejection or scene restriction must be reconciled, not replayed forever.
        pendingMotion=null
        result
    }

    companion object {
        fun operation(action: String,item: String): JSONObject = JSONObject()
            .put("action",action).put("item",item).put("request_key",UUID.randomUUID().toString())
    }
}
