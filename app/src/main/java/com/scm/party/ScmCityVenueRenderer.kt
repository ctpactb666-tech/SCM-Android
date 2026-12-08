package com.scm.party

import com.badlogic.gdx.graphics.Color
import com.badlogic.gdx.graphics.glutils.ShapeRenderer
import com.badlogic.gdx.math.Matrix4

internal class ScmCityVenueRenderer(private val shapes:ShapeRenderer) {
    fun draw(room:CityVenue,player:VenuePoint,projection:Matrix4){
        shapes.projectionMatrix=projection
        shapes.begin(ShapeRenderer.ShapeType.Filled)
        shapes.color=Color.valueOf("17372F")
        shapes.rect(0f,0f,room.width,room.height)
        shapes.color=Color.valueOf("C6A15B")
        shapes.rect(0f,0f,room.width,.25f)
        shapes.rect(0f,room.height-.25f,room.width,.25f)
        shapes.rect(0f,0f,.25f,room.height)
        shapes.rect(room.width-.25f,0f,.25f,room.height)
        shapes.color=Color.valueOf("344B45")
        room.solids.forEach { shapes.rect(it.x,it.y,it.w,it.h) }
        room.fixtures.forEach { f ->
            val x=f.point.x;val y=f.point.y
            when(f.kind){
                "slots" -> {
                    shapes.color=Color.valueOf("B18C48");shapes.rect(x-.9f,y-2.7f,1.8f,1.8f)
                    shapes.color=Color.valueOf("101B1A");shapes.rect(x-.75f,y-2.5f,1.5f,.85f)
                    shapes.color=Color.GOLD
                    repeat(3){i->shapes.rect(x-.65f+i*.45f,y-2.35f,.35f,.5f)}
                }
                "roulette" -> {
                    shapes.color=Color.valueOf("946B37");shapes.circle(x,y-2f,1.05f,32)
                    shapes.color=Color.valueOf("8C2229");shapes.circle(x,y-2f,.8f,32)
                    shapes.color=Color.GOLD;shapes.circle(x,y-2f,.18f,16)
                }
                "poker" -> {
                    shapes.color=Color.valueOf("B18C48");shapes.rect(x-2.8f,y-3.3f,5.6f,2.1f)
                    shapes.color=Color.valueOf("176247");shapes.rect(x-2.6f,y-3.1f,5.2f,1.7f)
                }
                "atm" -> {
                    shapes.color=Color.LIGHT_GRAY;shapes.rect(x-.8f,y-2.7f,1.6f,1.8f)
                    shapes.color=Color.valueOf("123F55");shapes.rect(x-.6f,y-2.5f,1.2f,.7f)
                }
            }
        }
        shapes.color=Color.valueOf("54C99A");shapes.circle(room.exit.x,room.exit.y,.35f,20)
        shapes.color=Color.GOLD;shapes.circle(player.x,player.y,.3f,20)
        shapes.end()
    }
}
