package com.scm.party

import com.badlogic.gdx.ApplicationAdapter
import com.badlogic.gdx.Gdx
import com.badlogic.gdx.graphics.GL20
import com.badlogic.gdx.graphics.Texture
import com.badlogic.gdx.graphics.g2d.SpriteBatch
import com.badlogic.gdx.graphics.g2d.TextureRegion
import com.badlogic.gdx.graphics.OrthographicCamera
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.math.Vector2
import com.badlogic.gdx.physics.box2d.*
import com.badlogic.gdx.utils.viewport.FitViewport

internal class ScmCityEngine(private val city: CityGeometry): ApplicationAdapter() {
    private lateinit var world: World
    private lateinit var player: Body
    private lateinit var shapes: ShapeRenderer
    private lateinit var viewport: FitViewport
    private lateinit var batch: SpriteBatch
    private lateinit var character: Texture
    private lateinit var frames: Array<Array<TextureRegion>>
    private var facing = 0
    private var accumulator = 0f
    private val unit = 0.02f

    override fun create() {
        Box2D.init()
        world = World(Vector2.Zero, true)
        shapes = ShapeRenderer()
        batch = SpriteBatch()
        character = Texture(Gdx.files.internal("city_art/characters-v27.webp"))
        character.setFilter(Texture.TextureFilter.Linear, Texture.TextureFilter.Linear)
        frames = TextureRegion.split(character, character.width/4, character.height/2)
        viewport = FitViewport(24f, 16f, OrthographicCamera())
        city.plots.filter { it.solid }.forEach { p ->
            val body = world.createBody(BodyDef().apply {
                position.set((p.x+p.w/2)*unit,(city.height-p.y-p.h/2)*unit)
            })
            val shape = PolygonShape()
            shape.setAsBox(p.w*unit/2,p.h*unit/2)
            body.createFixture(shape,0f)
            shape.dispose()
        }
        player = world.createBody(BodyDef().apply {
            type = BodyDef.BodyType.DynamicBody
            fixedRotation = true
            bullet = true
            position.set(40f*unit,(city.height-40f)*unit)
        })
        val circle = CircleShape()
        circle.radius = 8f*unit
        player.createFixture(circle,1f)
        circle.dispose()
    }

    override fun resize(width: Int,height: Int) { viewport.update(width,height) }

    override fun render() {
        val direction = Vector2()
        if (Gdx.input.isTouched) {
            val x = Gdx.input.x.toFloat()/Gdx.graphics.width
            val y = Gdx.input.y.toFloat()/Gdx.graphics.height
            direction.set(x-0.5f,0.5f-y)
            if (direction.len() > 0.08f) direction.nor().scl(55f*unit) else direction.setZero()
        }
        if (direction.len2() > 0.001f) {
            facing = if (kotlin.math.abs(direction.x) > kotlin.math.abs(direction.y)) {
                if (direction.x > 0) 2 else 3
            } else if (direction.y > 0) 1 else 0
        }
        player.linearVelocity = direction
        accumulator += Gdx.graphics.deltaTime.coerceIn(0f,0.1f)
        while (accumulator >= 1f/60f) {
            world.step(1f/60f,6,2)
            val p = player.position
            val x = p.x.coerceIn(8f*unit,(city.width-8f)*unit)
            val y = p.y.coerceIn(8f*unit,(city.height-8f)*unit)
            if (x != p.x || y != p.y) player.setTransform(x,y,0f)
            accumulator -= 1f/60f
        }
        viewport.camera.position.set(player.position.x,player.position.y,0f)
        viewport.camera.update()
        Gdx.gl.glClearColor(0.08f,0.15f,0.13f,1f)
        Gdx.gl.glClear(GL20.GL_COLOR_BUFFER_BIT)
        viewport.apply()
        shapes.projectionMatrix = viewport.camera.combined
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        for (p in city.plots) {
            shapes.setColor(((p.color shr 16) and 255).toFloat()/255f,((p.color shr 8) and 255).toFloat()/255f,(p.color and 255).toFloat()/255f,1f)
            shapes.rect(p.x*unit,(city.height-p.y-p.h)*unit,p.w*unit,p.h*unit)
        }
        shapes.end()
        batch.projectionMatrix = viewport.camera.combined
        val frame = frames[0][facing]
        val height = 48f*unit
        val width = height*frame.regionWidth/frame.regionHeight
        batch.begin()
        batch.draw(frame,player.position.x-width/2,player.position.y-4f*unit,width,height)
        batch.end()
    }

    override fun dispose() { batch.dispose(); character.dispose(); shapes.dispose(); world.dispose() }
}
