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
    fun reconcile(snapshot:JSONObject){
        val self=snapshot.getJSONObject("self")
        require(self.optString("scene")=="venue:"+room.id)
        val p=VenuePoint(self.getDouble("x").toFloat(),self.getDouble("y").toFloat())
        require(p.x.isFinite() && p.y.isFinite())
        position=p
    }
    suspend fun enter(cityX:Double,cityY:Double,angle:Double):JSONObject {
        val before=sync.move(cityX,cityY,angle,0.0)
        require(before.getJSONObject("self").optString("scene")=="city")
        val result=sync.action(ScmCitySync.operation("venue_enter",room.id))
        reconcile(result)
        return result
    }
    suspend fun leave():JSONObject? {
        if(!room.nearExit(position))return null
        reconcile(sync.move(position.x.toDouble(),position.y.toDouble(),0.0,0.0))
        if(!room.nearExit(position))return null
        val result=sync.action(ScmCitySync.operation("exit",""))
        require(result.getJSONObject("self").optString("scene")=="city")
        return result
    }
    fun render(projection:Matrix4)=renderer.draw(room,position,projection)
    fun nearby()=room.nearby(position)
    suspend fun interact():JSONObject?{
        val fixture=nearby() ?: return null
        if(fixture.path==null)return null
        val confirmed=sync.move(position.x.toDouble(),position.y.toDouble(),0.0,0.0)
        reconcile(confirmed)
        if(nearby()?.id!=fixture.id)return null
        return sync.action(ScmCitySync.operation("venue_app",fixture.id))
    }
}
