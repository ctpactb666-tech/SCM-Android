package com.scm.party

import android.graphics.RuntimeShader
import androidx.annotation.RequiresApi
import androidx.compose.ui.graphics.ShaderBrush

/** Samples the shared decorative backdrop only; never captures messages or other views. */
@RequiresApi(33)
internal object ScmGlassShader {
    private const val BACKDROP="""
        uniform float2 viewport;
        half4 main(float2 p) {
            float2 uv=clamp(p/max(viewport,float2(1.0)),0.0,1.0);
            float t=clamp((uv.x+uv.y)*0.5,0.0,1.0);
            half3 a=half3(0.063,0.176,0.157);
            half3 b=half3(0.192,0.365,0.337);
            half3 c=half3(0.078,0.165,0.208);
            half3 col=mix(mix(a,b,half(min(t*2.0,1.0))),c,half(max(t*2.0-1.0,0.0)));
            return half4(col,1.0);
        }
    """
    private const val SOURCE="""
        uniform shader backdrop;
        uniform float2 extent;
        uniform float2 origin;
        half4 main(float2 p) {
            float2 uv=p/max(extent,float2(1.0));
            float2 q=uv*2.0-1.0;
            float2 edgeDistance=min(p,extent-p);
            float edge=min(edgeDistance.x,edgeDistance.y);
            float rim=exp(-max(edge,0.0)/max(2.0,min(extent.x,extent.y)*0.12));
            float2 lens=origin+p+q*rim*min(min(extent.x,extent.y)*0.16,18.0);
            half3 sample=backdrop.eval(lens).rgb*0.4;
            sample+=(backdrop.eval(lens+float2(5.0,0.0)).rgb+backdrop.eval(lens-float2(5.0,0.0)).rgb+backdrop.eval(lens+float2(0.0,5.0)).rgb+backdrop.eval(lens-float2(0.0,5.0)).rgb)*0.15;
            float d=(uv.x+uv.y*0.65-0.28)*3.2;
            float shine=exp(-d*d);
            half3 color=mix(sample,half3(0.91,1.0,0.96),half(clamp(shine*0.18+rim*0.30,0.0,1.0)));
            return half4(color*0.38,0.38);
        }
    """
    fun backdrop(width:Float,height:Float):RuntimeShader=RuntimeShader(BACKDROP).apply{
        setFloatUniform("viewport",width,height)
    }
    class Lens(private val viewportWidth:Float,private val viewportHeight:Float){
        private val fallback=backdrop(viewportWidth,viewportHeight)
        private val shader=RuntimeShader(SOURCE).apply{setInputShader("backdrop",fallback)}
        private var previous:android.graphics.Bitmap?=null
        fun frame(bitmap:android.graphics.Bitmap?){
            if(previous===bitmap)return
            if(bitmap==null)shader.setInputShader("backdrop",fallback)else{
                val input=android.graphics.BitmapShader(bitmap,android.graphics.Shader.TileMode.CLAMP,android.graphics.Shader.TileMode.CLAMP)
                input.setLocalMatrix(android.graphics.Matrix().apply{setScale(viewportWidth/bitmap.width,viewportHeight/bitmap.height)})
                shader.setInputShader("backdrop",input)
            }
            previous=bitmap
        }
        val brush=ShaderBrush(shader)
        fun update(width:Float,height:Float,x:Float,y:Float){
            shader.setFloatUniform("extent",width,height)
            shader.setFloatUniform("origin",x,y)
        }
    }
}
