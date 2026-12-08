package com.scm.party

import kotlin.math.abs
import org.json.JSONObject

internal object ScmCityStreetFurniture {
    data class Pole(val x:Double,val y:Double,val axis:String,val sign:Int)
    data class Part(val x:Double,val y:Double,val w:Double,val h:Double,val z:Double,val height:Double,val material:String)
    fun phase(time:Double,axis:String):String {
        val t=((time%36)+36)%36
        return when(axis){
            "ped" -> if(t>=24 && t<29)"green" else "red"
            "ns" -> if(t<4)"green" else if(t<6)"amber" else "red"
            else -> if(t>=12 && t<16)"green" else if(t>=16 && t<18)"amber" else "red"
        }
    }
    fun poles(map:JSONObject,roads:List<CityRoad>):List<Pole>{
        val streets=roads.filter{it.kind=="street"}
        val rows=map.optJSONArray("signals") ?: return emptyList()
        val out=mutableListOf<Pole>()
        for(i in 0 until rows.length()){
            val j=rows.optJSONObject(i) ?: continue
            val x=j.optDouble("x");val y=j.optDouble("y")
            val h=streets.firstOrNull{it.y1==it.y2 && abs(it.y1-y)<1 && x>=it.x1 && x<=it.x2} ?: continue
            val v=streets.firstOrNull{it.x1==it.x2 && abs(it.x1-x)<1 && y>=it.y1 && y<=it.y2} ?: continue
            for((sx,sy,axis) in listOf(Triple(-1,-1,"ns"),Triple(1,1,"ns"),Triple(-1,1,"ew"),Triple(1,-1,"ew"))){
                val sign=if(axis=="ns")sy else sx
                val has=streets.any{r->if(axis=="ns")r.x1==r.x2 && abs(r.x1-x)<1 && y+sign*130>=r.y1 && y+sign*130<=r.y2 else r.y1==r.y2 && abs(r.y1-y)<1 && x+sign*130>=r.x1 && x+sign*130<=r.x2}
                if(has)out.add(Pole(x+sx*(v.half.toDouble()+12),y+sy*(h.half.toDouble()+12),axis,sign))
            }
        }
        return out
    }
    fun benchParts(x:Double,y:Double):List<Part>{
        val out=mutableListOf<Part>()
        fun add(a:Int,b:Int,w:Int,h:Int,z:Int,height:Int,material:String){
            out.add(Part(x+a*.5,y+b*.5,w*.5,h*.5,z*.5,height*.5,material))
        }
        for(a in listOf(-22,19))for(b in listOf(-7,6))add(a,b,3,3,0,14,"metal")
        for(b in -9 until 9 step 4)add(-27,b,54,3,12,2,"wood")
        for(a in listOf(-23,20)){
            add(a,-11,3,3,0,32,"metal");add(a,7,3,3,0,21,"metal");add(a,-11,3,21,21,2,"metal")
        }
        for(z in listOf(22,27,32))add(-27,-12,54,3,z,3,"wood")
        return out
    }
    fun signalParts(p:Pole)=listOf(
        Part(p.x-2.5,p.y-2.5,5.0,5.0,0.0,1.0,"concrete"),
        Part(p.x-1,p.y-1,2.0,2.0,1.0,50.0,"metal"),
        Part(p.x-4,p.y-2.5,8.0,5.0,35.0,16.0,"case"))
    fun geometry(parts:List<Part>):List<ScmCityPerspectiveRenderer.Command>{
        val b=ScmCityArchitecture.Builder()
        for(p in parts)b.box(p.x,p.y,p.z,p.w,p.h,p.height,when(p.material){
            "wood"->0xa7804d;"concrete"->0xb1b7a8;"case"->0x1d3038;else->0x40575b
        })
        return b.faces
    }
}
