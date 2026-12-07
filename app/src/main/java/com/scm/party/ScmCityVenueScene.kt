package com.scm.party

import com.badlogic.gdx.math.Matrix4
import org.json.JSONObject

internal class ScmCityVenueScene(
    val room:CityVenue,
    private val renderer:ScmCityVenueRenderer,
    private val sync:ScmCitySync
){
    var position=VenuePoint(room.exit.x,room.exit.y-1f)
        private set
    fun update(dx:Float,dy:Float,dt:Float){
        if(!dt.isFinite() || dt<=0f)return
        val length=kotlin.math.hypot(dx,dy)
        if(!length.isFinite() || length==0f)return
        val scale=3f*dt.coerceAtMost(.05f)/length.coerceAtLeast(1f)
        position=room.move(position,dx*scale,dy*scale)
    }
    fun render(projection:Matrix4)=renderer.draw(room,position,projection)
    fun nearby()=room.nearby(position)
    suspend fun interact():JSONObject?{
        val fixture=nearby() ?: return null
        if(fixture.path==null)return null
        val operation=JSONObject().put("action","venue_app")
            .put("fixture",fixture.id).put("request_key",java.util.UUID.randomUUID().toString())
            .put("x",position.x.toDouble()).put("y",position.y.toDouble())
        return sync.action(operation)
    }
}
