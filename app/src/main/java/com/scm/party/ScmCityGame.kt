package com.scm.party

import androidx.compose.foundation.Canvas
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

internal data class CityPlot(val x: Float, val y: Float, val w: Float, val h: Float, val color: Long)
internal data class CityGeometry(val width: Float, val height: Float, val plots: List<CityPlot>)

internal fun parseCityGeometry(catalog: JSONObject): CityGeometry {
    val map = catalog.getJSONObject("map")
    val width = map.getDouble("w").toFloat()
    val height = map.getDouble("h").toFloat()
    require(width.isFinite() && height.isFinite() && width > 0 && height > 0)
    val buildings = map.getJSONArray("buildings")
    require(buildings.length() in 1..10000)
    val plots = (0 until buildings.length()).map { i ->
        val b = buildings.getJSONObject(i)
        val x = b.getDouble("x").toFloat()
        val y = b.getDouble("y").toFloat()
        val w = b.getDouble("w").toFloat()
        val h = b.getDouble("h").toFloat()
        require(listOf(x,y,w,h).all { it.isFinite() } && w > 0 && h > 0)
        val color = runCatching { android.graphics.Color.parseColor(b.optString("color")) }.getOrDefault(0xff53665d.toInt())
        CityPlot(x,y,w,h,color.toLong() and 0xffffffffL)
    }
    return CityGeometry(width,height,plots)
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
            Canvas(Modifier.fillMaxWidth().height(320.dp)) {
                val scale = minOf(size.width / city.width, size.height / city.height)
                val origin = Offset((size.width-city.width*scale)/2f,(size.height-city.height*scale)/2f)
                drawRect(Color(0xff243b34),origin,Size(city.width*scale,city.height*scale))
                city.plots.forEach { p ->
                    drawRect(Color(p.color),origin+Offset(p.x*scale,p.y*scale),Size(p.w*scale,p.h*scale))
                }
            }
        }
    }
}
