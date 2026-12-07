package com.scm.party

import org.json.JSONObject
import kotlin.math.hypot

internal data class VenuePoint(val x:Float,val y:Float)
internal data class VenueSolid(val x:Float,val y:Float,val w:Float,val h:Float)
internal data class VenueFixture(val id:String,val name:String,val kind:String,val point:VenuePoint,val path:String?)
internal data class CityVenue(val id:String,val title:String,val width:Float,val height:Float,
    val exit:VenuePoint,val solids:List<VenueSolid>,val fixtures:List<VenueFixture>) {
    fun free(p:VenuePoint):Boolean = p.x in .4f..(width-.4f) && p.y in .4f..(height-.4f) &&
        solids.none { p.x>it.x-.2f && p.x<it.x+it.w+.2f && p.y>it.y-.2f && p.y<it.y+it.h+.2f }
    fun nearby(p:VenuePoint):VenueFixture? = fixtures.minByOrNull { hypot(p.x-it.point.x,p.y-it.point.y) }
        ?.takeIf { hypot(p.x-it.point.x,p.y-it.point.y)<=2.6f }
    fun nearExit(p:VenuePoint):Boolean = hypot(p.x-exit.x,p.y-exit.y)<=2.4f
    fun move(p:VenuePoint,dx:Float,dy:Float):VenuePoint {
        require(dx.isFinite() && dy.isFinite())
        val steps=kotlin.math.ceil(hypot(dx,dy)/.1f).toInt().coerceIn(1,256)
        var q=p
        repeat(steps){
            val a=VenuePoint(q.x+dx/steps,q.y);if(free(a))q=a
            val b=VenuePoint(q.x,q.y+dy/steps);if(free(b))q=b
        }
        return q
    }
}
internal fun parseCityVenues(catalog:JSONObject):Map<String,CityVenue>{
    val rooms=catalog.optJSONObject("venues") ?: return emptyMap()
    return rooms.keys().asSequence().associateWith { id ->
        val r=rooms.getJSONObject(id)
        fun number(o:JSONObject,k:String)=o.getDouble(k).toFloat().also{require(it.isFinite())}
        val w=number(r,"w");val h=number(r,"h");require(w in 1f..1000f && h in 1f..1000f)
        val exit=r.getJSONArray("exit")
        val solids=r.getJSONArray("solids")
        val fixtures=r.getJSONArray("machines")
        require(solids.length()<=1000 && fixtures.length()<=1000)
        CityVenue(id,r.getString("title"),w,h,VenuePoint(exit.getDouble(0).toFloat(),exit.getDouble(1).toFloat()),
            (0 until solids.length()).map { i -> val o=solids.getJSONObject(i);VenueSolid(number(o,"x"),number(o,"y"),number(o,"w"),number(o,"h")) },
            (0 until fixtures.length()).map { i -> val o=fixtures.getJSONObject(i);VenueFixture(o.getString("id"),o.getString("name"),o.getString("kind"),VenuePoint(number(o,"x"),number(o,"y")),o.optString("path").takeIf{it in setOf("/bank","/slots","/poker","/casino")}) })
    }
}
