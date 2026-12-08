package com.scm.party

import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Mesh
import com.badlogic.gdx.graphics.Pixmap
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.VertexAttribute
import com.badlogic.gdx.graphics.VertexAttributes
import com.badlogic.gdx.graphics.glutils.ShaderProgram
import com.badlogic.gdx.utils.Disposable

/** Native equivalent of perspective-renderer.js; owns GL resources on the render thread. */
internal class ScmCityPerspectiveRenderer : Disposable {
    data class Vertex(val point:ScmCityPerspective.Point,val u:Float?=null,val v:Float?=null,val tint:FloatArray?=null)
    data class Command(val points:List<Vertex>,val image:Texture?=null,
        val color:FloatArray=floatArrayOf(1f,1f,1f,1f),val overlay:Boolean=false)
    private val shader=ShaderProgram(
        """attribute vec4 aClip;attribute vec2 aUV;attribute vec4 aTint;
        varying vec4 vTint;varying vec2 vUV;varying float vDepth;
        void main(){gl_Position=aClip;vUV=aUV;vTint=aTint;vDepth=aClip.w;}""",
        """#ifdef GL_ES
        precision mediump float;
        #endif
        uniform sampler2D uImage;varying vec4 vTint;uniform vec3 uFog;
        uniform float uNight;uniform float uOverlay;varying vec2 vUV;varying float vDepth;
        void main(){vec4 t=texture2D(uImage,vUV)*vTint;
        if(t.a<mix(0.35,0.005,uOverlay))discard;
        vec3 shade=mix(vec3(1.0),vec3(0.55,0.67,0.81),uNight);
        vec3 rgb=t.rgb*mix(shade,vec3(1.0),uOverlay);
        float fog=smoothstep(700.0,1700.0,vDepth)*0.75;
        gl_FragColor=vec4(mix(rgb,uFog,fog),t.a);}"""
    )
    private val white:Texture
    private val mesh:Mesh
    private val capacity=12288
    init {
        check(shader.isCompiled) { shader.log }
        val p=Pixmap(1,1,Pixmap.Format.RGBA8888)
        p.setColor(1f,1f,1f,1f);p.fill()
        white=Texture(p);p.dispose()
        mesh=Mesh(false,capacity,0,
            VertexAttribute(VertexAttributes.Usage.Generic,4,"aClip"),
            VertexAttribute(VertexAttributes.Usage.TextureCoordinates,2,"aUV"),
            VertexAttribute(VertexAttributes.Usage.ColorUnpacked,4,"aTint"))
    }

    fun render(commands:List<Command>,camera:ScmCityPerspective.Camera,width:Int,height:Int,night:Float=0f) {
        if(width<=0 || height<=0) return
        val groups=linkedMapOf<Texture,MutableList<Float>>()
        val overlays=linkedMapOf<Texture,MutableList<Float>>()
        for(cmd in commands) {
            if(cmd.points.size<3) continue
            val clip=cmd.points.map { ScmCityPerspective.clipPoint(it.point,camera,width.toDouble(),height.toDouble()) }
            if(clip.any { !it.x.isFinite() || !it.y.isFinite() || !it.z.isFinite() || !it.w.isFinite() }) continue
            if(clip.all { it.w<camera.near } || clip.all { it.w>camera.far } ||
                clip.all { it.x < -it.w } || clip.all { it.x>it.w } ||
                clip.all { it.y < -it.w } || clip.all { it.y>it.w }) continue
            val data=(if(cmd.overlay) overlays else groups).getOrPut(cmd.image ?: white){ mutableListOf() }
            for(i in 1 until cmd.points.lastIndex) for(n in intArrayOf(0,i,i+1)) {
                val p=cmd.points[n];val v=clip[n]
                data.add(v.x.toFloat());data.add(v.y.toFloat());data.add(v.z.toFloat());data.add(v.w.toFloat())
                data.add(p.u ?: if(n==1 || n==2) 1f else 0f)
                data.add(p.v ?: if(n>1) 1f else 0f)
                val tint=p.tint ?: cmd.color
                for(k in 0..3) data.add(tint.getOrElse(k){1f})
            }
        }
        val gl=Gdx.gl
        val sky=if(night>.6f) floatArrayOf(.035f,.065f,.12f) else floatArrayOf(.57f,.71f,.78f)
        gl.glViewport(0,0,width,height)
        gl.glDepthMask(true)
        gl.glClearColor(sky[0],sky[1],sky[2],1f)
        gl.glClear(GL20.GL_COLOR_BUFFER_BIT or GL20.GL_DEPTH_BUFFER_BIT)
        gl.glEnable(GL20.GL_DEPTH_TEST);gl.glDepthFunc(GL20.GL_LEQUAL)
        gl.glEnable(GL20.GL_BLEND);gl.glBlendFunc(GL20.GL_SRC_ALPHA,GL20.GL_ONE_MINUS_SRC_ALPHA)
        try {
            shader.bind()
            shader.setUniformf("uFog",sky[0],sky[1],sky[2])
            shader.setUniformf("uNight",night.coerceIn(0f,1f))
            shader.setUniformi("uImage",0)
            fun draw(pass:Map<Texture,List<Float>>) {
                for((image,data) in pass) {
                    image.bind(0)
                    var offset=0
                    while(offset<data.size) {
                        val count=minOf(capacity*10,data.size-offset)
                        val vertices=FloatArray(count){data[offset+it]}
                        mesh.setVertices(vertices)
                        mesh.render(shader,GL20.GL_TRIANGLES,0,count/10)
                        offset+=count
                    }
                }
            }
            shader.setUniformf("uOverlay",0f);draw(groups)
            gl.glDepthMask(false)
            shader.setUniformf("uOverlay",1f);draw(overlays)
        } finally {
            gl.glDepthMask(true);gl.glDisable(GL20.GL_DEPTH_TEST);gl.glDisable(GL20.GL_BLEND)
        }
    }
    override fun dispose(){mesh.dispose();white.dispose();shader.dispose()}
}
