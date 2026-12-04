package com.scm.party

import android.graphics.Rect
import kotlin.math.roundToInt

/** Coordinates relative to the safe window origin. Never place the panel over its handle. */
internal object ScmOverlayGeometry {
    /** Number of rows for horizontal navigation, zero for a horizontally scrolling strip. */
    fun navRows(widthDp:Int,heightDp:Int,tabCount:Int):Int{
        val cellWidth=if(tabCount>=5)85 else 70
        val cells=((widthDp-18)/cellWidth).coerceAtLeast(1)
        return when{
            tabCount<=cells->1
            heightDp>=260&&cells>=(tabCount+1)/2->2
            else->0
        }
    }

    fun handle(w:Int,h:Int,edge:String,along:Float,thickness:Int,length:Int):Rect {
        val vertical=edge=="left"||edge=="right"
        val a=if(vertical)thickness.coerceAtMost(w) else length.coerceAtMost(w)
        val b=if(vertical)length.coerceAtMost(h) else thickness.coerceAtMost(h)
        val x=when(edge){"left"->0;"right"->w-a;else->(w*along-a/2f).roundToInt().coerceIn(0,w-a)}
        val y=when(edge){"top"->0;"bottom"->h-b;else->(h*along-b/2f).roundToInt().coerceIn(0,h-b)}
        return Rect(x,y,x+a,y+b)
    }
    fun panel(w:Int,h:Int,edge:String,along:Float,handle:Rect,desiredW:Int,desiredH:Int,gap:Int):Rect {
        val vertical=edge=="left"||edge=="right"
        val maxW=(w-if(vertical)handle.width()+gap else 0).coerceAtLeast(1)
        val maxH=(h-if(!vertical)handle.height()+gap else 0).coerceAtLeast(1)
        val a=desiredW.coerceIn(1,maxW);val b=desiredH.coerceIn(1,maxH)
        val x=when(edge){"left"->handle.right+gap;"right"->handle.left-gap-a;else->(w*along-a/2f).roundToInt().coerceIn(0,w-a)}
        val y=when(edge){"top"->handle.bottom+gap;"bottom"->handle.top-gap-b;else->(h*along-b/2f).roundToInt().coerceIn(0,h-b)}
        return Rect(x.coerceAtLeast(0),y.coerceAtLeast(0),x.coerceAtLeast(0)+a,y.coerceAtLeast(0)+b)
    }
}
