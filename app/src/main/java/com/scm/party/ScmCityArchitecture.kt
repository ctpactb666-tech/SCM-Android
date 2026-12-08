package com.scm.party

import kotlin.math.*
import com.badlogic.gdx.graphics.Texture

internal object ScmCityArchitecture {
    data class Plot(val x:Double,val y:Double,val w:Double,val h:Double,
        val name:String,val kind:String,val doorX:Double=x+w/2)
    class Builder {
        val faces=mutableListOf<ScmCityPerspectiveRenderer.Command>()
        fun box(x:Double,y:Double,z:Double,w:Double,d:Double,h:Double,color:Int,
            images:List<Texture?> = emptyList()) {
            if(w<=0 || d<=0 || h<=0) return
            val indices=listOf(
                intArrayOf(2,3,7,6),intArrayOf(1,0,4,5),
                intArrayOf(0,2,6,4),intArrayOf(3,1,5,7),intArrayOf(4,5,7,6))
            fun point(i:Int)=ScmCityPerspective.Point(x+(i and 1)*w,y+((i shr 1) and 1)*d,z+((i shr 2) and 1)*h)
            val lights=floatArrayOf(.835f,.835f,.769f,.769f,.934f)
            for((i,face) in indices.withIndex()) {
                val light=lights[i]
                val tint=floatArrayOf(((color shr 16) and 255)/255f*light,
                    ((color shr 8) and 255)/255f*light,(color and 255)/255f*light,1f)
                faces.add(ScmCityPerspectiveRenderer.Command(face.mapIndexed { n,p ->
                    ScmCityPerspectiveRenderer.Vertex(point(p),if(n==1||n==2)1f else 0f,if(n<2)1f else 0f)
                },images.getOrNull(i),tint))
            }
        }
    }
    fun envelope(b:Plot,height:Double,door:Double=0.0,facades:List<Texture?> = emptyList()):List<ScmCityPerspectiveRenderer.Command> {
        require(height>=35 && b.w>=36 && b.h>6)
        val m=Builder()
        val x=b.x;val y=b.y;val w=b.w;val d=b.h;val front=y+d
        val doorX=b.doorX.coerceIn(x+18,x+w-18)
        m.box(x,y,0.0,w,d,height,0xb9b9a7,facades)
        m.box(x-1,y-1,.2,w+2,d+2,1.1,0x899184)
        m.box(x-1,y-1,height-3,w+2,d+2,2.0,0xb5bba9)
        m.box(x+3,y+3,height,w-6,d-6,1.2,0x6c7774)
        for(px in listOf(x+w*.23,x+w*.68)) {
            m.box(px,y+d*.3,height+1,12.0,9.0,5.0,0x708187)
            for(i in 0..4) m.box(px+.6+i*2.2,y+d*.3-.1,height+2,.6,.2,3.0,0x293e45)
        }
        m.box(x+w-4,y+2,1.0,1.0,1.0,height,0x727e79)
        m.box(doorX-13,front+.2,.2,26.0,7.0,.8,0xb2b19d)
        m.box(doorX-10,front+.1,0.0,20.0,1.0,35.0,0x1a2b32)
        m.box(doorX-11,front-.1,.3,1.2,2.0,35.5,0xa7b0a6)
        m.box(doorX+10,front-.1,.3,1.2,2.0,35.5,0xa7b0a6)
        m.box(doorX-11,front-.1,35.0,22.0,2.0,1.2,0xd2c7a5)
        val leaf=Builder()
        leaf.box(0.0,0.0,.7,18.0,.65,33.0,0x2a4857)
        for(px in listOf(0.0,8.5,17.5)) leaf.box(px,-.1,.5,.5,1.0,33.8,0x9eaaa3)
        leaf.box(0.0,-.1,16.0,18.0,1.0,.5,0xaab9b0)
        leaf.box(15.6,1.1,13.5,.5,.5,5.0,0xd9cfa8)
        val a=door.coerceIn(0.0,1.0)*1.2
        m.faces.addAll(leaf.faces.map { f -> f.copy(points=f.points.map { v ->
            val p=v.point
            v.copy(point=ScmCityPerspective.Point(doorX-9+p.x*cos(a)-p.y*sin(a),front+1+p.x*sin(a)+p.y*cos(a),p.z))
        }) })
        return m.faces
    }

    data class Bridge(val x:Double,val y:Double,val w:Double,val h:Double)
    fun bridges(map:org.json.JSONObject):List<Bridge> {
        val rows=map.optJSONArray("buildings") ?: return emptyList()
        return (0 until rows.length()).mapNotNull { i ->
            val r=rows.optJSONObject(i)?.optJSONObject("bridge") ?: return@mapNotNull null
            val b=Bridge(r.optDouble("x"),r.optDouble("y"),r.optDouble("w"),r.optDouble("h"))
            b.takeIf { listOf(it.x,it.y,it.w,it.h).all { n->n.isFinite() } && it.w>0 && it.h>0 }
        }
    }
    fun groundAt(bridges:List<Bridge>,x:Double,y:Double):Double =
        if(bridges.any { x>=it.x && x<=it.x+it.w && y>=it.y && y<=it.y+it.h }) 1.9 else 0.0

    fun bridge(r:Bridge):List<ScmCityPerspectiveRenderer.Command> {
        val m=Builder()
        m.box(r.x,r.y,.25,r.w,r.h,1.2,0x796648)
        var x=r.x
        while(x<r.x+r.w){
            m.box(x,r.y,1.45,5.6,r.h,.45,if(floor(x/6).toInt()%2!=0)0xb79b6c else 0xa58b61)
            x+=6
        }
        for(y in listOf(r.y+1.8,r.y+r.h-1.8)){
            x=r.x+2
            while(x<=r.x+r.w-2){
                m.box(x-1,y-1,1.0,2.0,2.0,15.0,0x66563d)
                m.box(x-1.3,y-1.3,16.0,2.6,2.6,.8,0xb69d6e)
                x+=24
            }
            m.box(r.x,y-.7,15.0,r.w,1.4,1.0,0x9d8256)
            m.box(r.x,y-.4,8.0,r.w,.8,.8,0x8e7754)
        }
        for(a in listOf(r.x,r.x+r.w-6))m.box(a,r.y-1,0.0,6.0,r.h+2,.9,0x9faaa0)
        return m.faces
    }
}
