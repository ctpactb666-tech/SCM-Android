package com.scm.party

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Shader
import android.graphics.RectF
import kotlin.math.*

internal object ScmCityFacade {
    fun render(b:ScmCityArchitecture.Plot,width:Double,height:Double,side:Boolean=false,source:Bitmap?=null):Bitmap {
        require(width>=36 && height>=35 && width.isFinite() && height.isFinite() && height<=1024)
        val bitmap=Bitmap.createBitmap(min(1024,ceil(width*2).toInt()),ceil(height*2).toInt(),Bitmap.Config.ARGB_8888)
        val g=Canvas(bitmap)
        g.scale((bitmap.width/width).toFloat(),(bitmap.height/height).toFloat())
        val p=Paint(Paint.ANTI_ALIAS_FLAG)
        fun rgb(s:String)=Color.parseColor(s)
        fun rect(x:Double,y:Double,w:Double,h:Double,c:Int){
            p.shader=null;p.style=Paint.Style.FILL;p.color=c
            g.drawRect(x.toFloat(),y.toFloat(),(x+w).toFloat(),(y+h).toFloat(),p)
        }
        fun line(x:Double,y:Double,a:Double,c:Double,col:Int,stroke:Float=.35f){
            p.shader=null;p.style=Paint.Style.STROKE;p.color=col;p.strokeWidth=stroke
            g.drawLine(x.toFloat(),y.toFloat(),a.toFloat(),c.toFloat(),p)
        }
        val seed=b.name.ifEmpty{"SCM"}.sumOf{it.code}
        val brick=seed%3==0
        val palette=if(brick) listOf("#9a7f6c","#b59d84","#493d35") else listOf("#c7c8b9","#e1deca","#7c8d8c")
        rect(0.0,0.0,width,height,rgb(palette[0]))
        val mortar=rgb(if(brick)"#44554d44" else "#40737e77")
        var y=0.0
        while(y<height){
            line(0.0,y,width,y,mortar)
            if(brick){
                var x=(floor(y/4).toInt()%2)*6.0
                while(x<width){line(x,y,x,y+4,mortar);x+=12}
            }
            y+=if(brick)4 else 12
        }
        val door=(b.doorX-b.x).coerceIn(18.0,width-18)
        val photo=if(!side && (b.kind in setOf("casino","clothing","fuel") || b.kind=="bank" && b.name.contains("Е-БАНК")))source else null
        y=height-39
        while(y>9){
            var x=12.0
            while(x<width-18){
                if(side || y<=height-45 || (abs(x+10-door)>=22 && (photo==null || abs(x+10-width/2)>=75))){
                    rect(x-1,y-1,18.0,27.0,rgb(palette[2]))
                    rect(x,y,16.0,24.0,rgb("#314e5d"))
                    p.style=Paint.Style.FILL;p.color=Color.WHITE
                    p.shader=LinearGradient(x.toFloat(),y.toFloat(),(x+16).toFloat(),(y+24).toFloat(),
                        intArrayOf(rgb("#829fa5"),rgb("#375868"),rgb("#1e3542")),floatArrayOf(0f,.45f,1f),Shader.TileMode.CLAMP)
                    g.drawRect((x+1).toFloat(),(y+1).toFloat(),(x+15).toFloat(),(y+23).toFloat(),p)
                    rect(x+2,y+2,2.0,17.0,rgb("#55b0c1bd"))
                    rect(x+7.5,y,1.0,24.0,rgb(palette[1]))
                    rect(x,y+12,16.0,1.0,rgb(palette[1]))
                    rect(x-2,y+25,20.0,2.0,rgb(palette[1]))
                    if(b.kind=="housing" && seed%2!=0){
                        p.style=Paint.Style.STROKE;p.strokeWidth=.7f;p.color=rgb("#314951")
                        g.drawRect((x-3).toFloat(),(y+20).toFloat(),(x+19).toFloat(),(y+30).toFloat(),p)
                        for(n in 0..4)line(x-1+n*4,y+20,x-1+n*4,y+30,rgb("#314951"),.7f)
                    }
                }
                x+=34
            }
            y-=44
        }
        rect(0.0,height-5,width,5.0,rgb("#5f6b68"))
        rect(0.0,2.0,width,3.0,rgb(palette[1]))
        if(!side){
            if(photo!=null){
                val h=min(57.0,height*.43);val w=min(width-28,h*photo.width/photo.height)
                p.shader=null;p.style=Paint.Style.FILL;p.color=Color.WHITE;p.isFilterBitmap=true
                g.drawBitmap(photo,null,RectF(((width-w)/2).toFloat(),(height-h-5).toFloat(),((width+w)/2).toFloat(),(height-5).toFloat()),p)
            }
            rect(max(5.0,width/2-64),height-49,min(128.0,width-10),9.0,rgb("#17333d"))
            p.color=rgb("#ead6a0");p.textSize=5.4f;p.typeface=android.graphics.Typeface.DEFAULT_BOLD;p.textAlign=Paint.Align.CENTER
            g.drawText(b.name.ifEmpty{"SCM CITY"}.take(32),(width/2).toFloat(),(height-42.6).toFloat(),p)
            rect(door-9,height-34,18.0,34.0,rgb("#101f28"))
        }
        return bitmap
    }
}
