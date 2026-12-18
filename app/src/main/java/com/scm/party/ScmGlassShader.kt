package com.scm.party

import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ShaderBrush

/** Procedural decorative lens, not a capture of content behind the composable. */
@RequiresApi(33)
internal object ScmGlassShader {
    private const val SOURCE="""
        uniform float2 extent;
        half4 main(float2 p) {
            float2 uv=p/max(extent,float2(1.0));
            float2 q=uv*2.0-1.0;
            float2 edgeDistance=min(p,extent-p);
            float edge=min(edgeDistance.x,edgeDistance.y);
            float rim=exp(-max(edge,0.0)/max(2.0,min(extent.x,extent.y)*0.12));
            float2 lens=uv+q*rim*0.085;
            float band=0.5+0.5*sin(lens.x*5.0+lens.y*3.0);
            float shine=exp(-pow((lens.x+lens.y*0.65-0.28)*3.2,2.0));
            float alpha=clamp(0.06+0.12*band+0.16*shine+0.20*rim,0.0,0.48);
            half3 color=mix(half3(0.26,0.55,0.49),half3(0.91,1.0,0.96),half(clamp(shine*0.7+rim*0.5,0.0,1.0)));
            return half4(color*half(alpha),half(alpha));
        }
    """
    fun brush(width:Float,height:Float):ShaderBrush{
        val shader=RuntimeShader(SOURCE)
        shader.setFloatUniform("extent",width,height)
        return ShaderBrush(shader)
    }
}
