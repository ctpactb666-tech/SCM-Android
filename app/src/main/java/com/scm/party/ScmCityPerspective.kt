package com.scm.party

import kotlin.math.*

/** World coordinates retain the original City convention: x right, y down, z up. */
internal object ScmCityPerspective {
    data class Point(val x:Double,val y:Double,val z:Double=0.0)
    data class Wall(val x:Double,val y:Double,val w:Double,val h:Double)
    data class Player(val x:Double,val y:Double,val angle:Double=0.0,
        val driving:Boolean=false,val unit:Double=1.0,val pose:String="",
        val eyeHeight:Double=23.0,val cameraEye:Double?=null,val ground:Double=0.0)
    data class Boom(var fraction:Double=1.0,val dt:Double)
    data class View(val yaw:Double?=null,val pitch:Double=0.0,val zoom:Double=1.0,
        val bob:Double=0.0,val boom:Boom?=null)
    data class Camera(val x:Double,val y:Double,val z:Double,val yaw:Double,
        val pitch:Double,val fov:Double,val near:Double=1.0,val far:Double=1800.0)
    data class ViewPoint(val right:Double,val up:Double,val depth:Double)
    data class Clip(val x:Double,val y:Double,val z:Double,val w:Double)
    data class Screen(val x:Double,val y:Double,val depth:Double)

    fun safeFraction(player:Player,dx:Double,dy:Double,solids:List<Wall>,radius:Double):Double {
        var nearest=1.0
        for(wall in solids) {
            var enter=0.0
            var exit=nearest
            for(axis in listOf(doubleArrayOf(player.x,dx,wall.x-radius,wall.x+wall.w+radius),
                doubleArrayOf(player.y,dy,wall.y-radius,wall.y+wall.h+radius))) {
                val (origin,delta,low,high)=axis
                if(abs(delta)<1e-8) {
                    if(origin<low || origin>high) { exit=-1.0; break }
                    continue
                }
                val first=(low-origin)/delta
                val last=(high-origin)/delta
                enter=max(enter,min(first,last))
                exit=min(exit,max(first,last))
            }
            if(enter<=exit) nearest=enter
        }
        return if(nearest<1.0) max(0.0,nearest-radius/max(radius,hypot(dx,dy))) else 1.0
    }

    fun cameraFor(player:Player,view:View,third:Boolean,solids:List<Wall> = emptyList()):Camera {
        val yaw=view.yaw ?: player.angle
        val unit=player.unit
        val eye=(player.cameraEye ?: when {
            player.driving -> player.eyeHeight
            player.pose=="sleep" -> 2.0
            player.pose=="sit" -> 21.0
            else -> 27.0
        })*unit
        val pitch=if(third) (.28+view.pitch).coerceIn(.08,.9) else view.pitch.coerceIn(-.65,.65)
        val desired=if(third) (if(player.driving) 118.0 else 62.0)*unit/max(.65,view.zoom) else 0.0
        val shoulder=if(third && !player.driving) 9.0*unit else 0.0
        val dx=-cos(yaw)*desired-sin(yaw)*shoulder
        val dy=-sin(yaw)*desired+cos(yaw)*shoulder
        val safe=if(desired!=0.0) safeFraction(player,dx,dy,solids,4.0*unit) else 1.0
        val boom=view.boom
        val fraction=if(boom!=null && desired!=0.0) min(safe,safe+(boom.fraction-safe)*exp(-boom.dt/.18)) else safe
        boom?.fraction=fraction
        val bob=if(!third && !player.driving && player.pose!="sit" && player.pose!="sleep") view.bob*unit else 0.0
        val fov=(PI*.34/(if(third) 1.0 else sqrt(view.zoom))).coerceIn(PI*.25,PI*.45)
        return Camera(player.x+dx*fraction,player.y+dy*fraction,
            eye+desired*fraction*sin(pitch)+player.ground+bob,yaw,pitch,fov)
    }

    fun viewPoint(p:Point,c:Camera):ViewPoint {
        val x=p.x-c.x; val y=p.y-c.y; val z=p.z-c.z
        val forward=x*cos(c.yaw)+y*sin(c.yaw)
        return ViewPoint(-x*sin(c.yaw)+y*cos(c.yaw),
            forward*sin(c.pitch)+z*cos(c.pitch),forward*cos(c.pitch)-z*sin(c.pitch))
    }
    fun clipPoint(p:Point,c:Camera,w:Double,h:Double):Clip {
        val v=viewPoint(p,c)
        val f=h/(2*tan(c.fov/2))
        return Clip(v.right*f/(w/2),v.up*f/(h/2),
            (c.far+c.near)/(c.far-c.near)*v.depth-2*c.far*c.near/(c.far-c.near),v.depth)
    }
    fun screenPoint(p:Point,c:Camera,w:Double,h:Double):Screen? {
        val v=clipPoint(p,c,w,h)
        if(v.w<c.near) return null
        return Screen((v.x/v.w+1)*w/2,(1-v.y/v.w)*h/2,v.w)
    }
    fun rayAt(x:Double,y:Double,c:Camera,w:Double,h:Double):Point {
        val f=h/(2*tan(c.fov/2))
        val right=(x-w/2)/f; val up=-(y-h/2)/f
        val forward=cos(c.pitch)+up*sin(c.pitch)
        return Point(forward*cos(c.yaw)-right*sin(c.yaw),
            forward*sin(c.yaw)+right*cos(c.yaw),-sin(c.pitch)+up*cos(c.pitch))
    }
}
