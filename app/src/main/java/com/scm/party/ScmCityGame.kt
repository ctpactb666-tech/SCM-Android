package com.scm.party

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

internal data class CityPlot(val x: Float, val y: Float, val w: Float, val h: Float, val color: Long, val solid: Boolean = true)
internal data class CityEntrance(val venue:String,val x:Float,val y:Float)
internal data class CityRoad(val x1:Float,val y1:Float,val x2:Float,val y2:Float,val half:Float,val kind:String)
internal data class CityGeometry(val width: Float, val height: Float, val plots: List<CityPlot>, val entrances:List<CityEntrance> = emptyList(), val roads:List<CityRoad> = emptyList(), val originalMap:JSONObject = JSONObject())

internal fun parseCityGeometry(catalog: JSONObject): CityGeometry {
    val map = catalog.getJSONObject("map")
    val width = map.getDouble("w").toFloat()
    val height = map.getDouble("h").toFloat()
    require(width.isFinite() && height.isFinite() && width > 0 && height > 0)
    val buildings = org.json.JSONArray().apply {
        for (key in listOf("buildings", "landmarks")) {
            val rows = map.optJSONArray(key) ?: continue
            for (i in 0 until rows.length()) put(rows.getJSONObject(i))
        }
    }
    require(buildings.length() in 1..10000)
    val plots = (0 until buildings.length()).map { i ->
        val b = buildings.getJSONObject(i)
        val x = b.getDouble("x").toFloat()
        val y = b.getDouble("y").toFloat()
        val w = b.getDouble("w").toFloat()
        val h = b.getDouble("h").toFloat()
        require(listOf(x,y,w,h).all { it.isFinite() } && w > 0 && h > 0)
        val color = runCatching { android.graphics.Color.parseColor(b.optString("color")) }.getOrDefault(0xff53665d.toInt())
        CityPlot(x,y,w,h,color.toLong() and 0xffffffffL,b.optString("kind") != "park")
    }
    val entrances=(0 until buildings.length()).mapNotNull { i ->
        val b=buildings.getJSONObject(i)
        val kind=b.optString("kind")
        val name=b.optString("name")
        val venue=when {
            kind=="casino" -> "casino"
            kind=="bank" && name.contains("Е-БАНК") -> "ebank"
            kind in setOf("church","cinema","police","repair") -> kind
            kind in setOf("pharmacy","hospital") -> "medicine"
            b.optString("architecture")=="showroom" -> "car"
            name.contains("МЕБЕЛЬ") -> "furniture"
            else -> mapOf("clothing" to "clothes","weapons" to "weapon","grocery" to "food","realty" to "home")[kind]
        } ?: return@mapNotNull null
        val door=b.optJSONArray("door")
        val x=(door?.optDouble(0) ?: (b.getDouble("x")+b.getDouble("w")/2)).toFloat()
        val y=(door?.optDouble(1) ?: (b.getDouble("y")+b.getDouble("h")+45)).toFloat()
        if(x.isFinite() && y.isFinite()) CityEntrance(venue,x,y) else null
    }
    val rows=map.optJSONArray("roads") ?: org.json.JSONArray()
    val roads=(0 until rows.length()).mapNotNull { i ->
        val r=rows.getJSONObject(i)
        val a=r.getDouble("x1").toFloat(); val b=r.getDouble("y1").toFloat()
        val c=r.getDouble("x2").toFloat(); val d=r.getDouble("y2").toFloat()
        val half=r.getDouble("half").toFloat()
        if(listOf(a,b,c,d,half).all { it.isFinite() } && half>0 && ((a==c) != (b==d)))
            CityRoad(a,b,c,d,half,r.optString("kind")) else null
    }
    return CityGeometry(width,height,plots,entrances,roads,JSONObject(map.toString()))
}

internal fun CityGeometry.movePlayer(from: Offset, delta: Offset): Offset {
    fun free(p: Offset): Boolean = p.x in 8f..(width-8f) && p.y in 8f..(height-8f) &&
        plots.none { it.solid && p.x > it.x-8f && p.x < it.x+it.w+8f && p.y > it.y-8f && p.y < it.y+it.h+8f }
    var p = from
    val steps = kotlin.math.ceil(delta.getDistance()/4f).toInt().coerceIn(1,256)
    val d = delta / steps.toFloat()
    repeat(steps) {
        val x = p + Offset(d.x,0f)
        if (free(x)) p = x
        val y = p + Offset(0f,d.y)
        if (free(y)) p = y
    }
    return p
}

@Composable internal fun ScmCityMapPreview(token: String) {
    var geometry by remember(token) { mutableStateOf<CityGeometry?>(null) }
    var error by remember(token) { mutableStateOf(false) }
    LaunchedEffect(token) {
        try { geometry = parseCityGeometry(request("/api/city/catalog", token)) }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { error = true }
    }
    val city = geometry
    when {
        error -> Text("Карта SCM City недоступна")
        city == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
        else -> {
            Text("Оригинальная карта SCM City · предпросмотр")
            var player by remember(city) { mutableStateOf(Offset(40f,40f)) }
            Canvas(Modifier.fillMaxWidth().height(320.dp).pointerInput(city) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val scale = minOf(size.width / city.width, size.height / city.height)
                    if (scale > 0f) player = city.movePlayer(player, drag / scale)
                }
            }) {
                val scale = minOf(size.width / city.width, size.height / city.height)
                val origin = Offset((size.width-city.width*scale)/2f,(size.height-city.height*scale)/2f)
                drawRect(Color(0xff243b34),origin,Size(city.width*scale,city.height*scale))
                city.plots.forEach { p ->
                    drawRect(Color(p.color),origin+Offset(p.x*scale,p.y*scale),Size(p.w*scale,p.h*scale))
                }
                drawCircle(Color(0xffe6c36b), 5f, origin + player * scale)
            }
        }
    }
}
