package com.scm.party

import android.graphics.*

internal object ScmCitySignalArt {
    fun render(time:Double,axis:String):Bitmap {
        val state=ScmCityStreetFurniture.phase(time,axis)
        val ped=axis=="ped"
        val bitmap=Bitmap.createBitmap(if(ped)80 else 96,if(ped)128 else 192,Bitmap.Config.ARGB_8888)
        val g=Canvas(bitmap)
        val p=Paint(Paint.ANTI_ALIAS_FLAG)
        fun color(s:String)=Color.parseColor(s)
        fun fill(s:String){p.style=Paint.Style.FILL;p.color=color(s);p.clearShadowLayer()}
        fun stroke(s:String,w:Float){p.style=Paint.Style.STROKE;p.color=color(s);p.strokeWidth=w;p.clearShadowLayer()}
        if(ped){
            g.drawColor(color("#12242d"))
            for(row in 0..1){
                val active=state==if(row==0)"red" else "green"
                val c=if(active)if(row==0)"#ef7769" else "#86e8a8" else "#29423f"
                val y=12f+row*60
                fill(c);g.drawCircle(40f,y+6,5f,p)
                stroke(c,5f);p.strokeCap=Paint.Cap.ROUND
                g.drawLine(40f,y+15,40f,y+30,p)
                g.drawLine(26f,y+22,40f,y+17,p)
                g.drawLine(40f,y+17,53f,y+25,p)
                g.drawLine(40f,y+30,if(row==1)26f else 33f,y+46,p)
                g.drawLine(40f,y+30,if(row==1)56f else 47f,y+46,p)
            }
        }else{
            g.drawColor(color("#101e25"))
            stroke("#869d9d",3f);g.drawRect(2f,2f,94f,190f,p)
            val colors=listOf("#ed675d","#f1c66c","#79dda1")
            val inactive=listOf("#503237","#4a4430","#264b3e")
            for(i in 0..2){
                val on=state==listOf("red","amber","green")[i]
                val y=38f+i*59
                fill("#030f17");g.drawOval(15f,y-29,81f,y+27,p)
                fill(if(on)colors[i] else inactive[i])
                if(on)p.setShadowLayer(14f,0f,0f,color(colors[i]))
                g.drawCircle(48f,y,23f,p)
                stroke("#66a2b6aa",2f)
                g.drawArc(22f,y-26,74f,y+26,180f,180f,false,p)
            }
        }
        return bitmap
    }
}
