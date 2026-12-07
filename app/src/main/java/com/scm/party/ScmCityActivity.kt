package com.scm.party

import android.os.Bundle
import android.widget.Toast
import com.badlogic.gdx.backends.android.AndroidApplication
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import kotlinx.coroutines.*

class ScmCityActivity : AndroidApplication() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val token = TokenVault(this).read()
        if (token == null) { finish(); return }
        scope.launch {
            try {
                val access = request("/api/city/access", token)
                if (!access.optBoolean("allowed")) { finish(); return@launch }
                val catalog = request("/api/city/catalog", token)
                val geometry = parseCityGeometry(catalog)
                val venues = parseCityVenues(catalog)
                val model = intent.getStringExtra("owned_model")
                val snapshot = request("/api/city/state",token)
                val uid = snapshot.getJSONObject("self").getLong("uid")
                require(uid>0)
                var fuel = 100f
                if (model != null) {
                    val state = snapshot.getJSONObject("state")
                    val cars = state.getJSONArray("cars")
                    require((0 until cars.length()).any { cars.optString(it)==model })
                    require(model in setOf("compact","sedan","sport","g_class","gt_r","hyper"))
                    fuel = (state.optJSONObject("fuel")?.optDouble(model,100.0) ?: 100.0).toFloat()
                }
                if (isFinishing || isDestroyed) return@launch
                initialize(ScmCityEngine(geometry,model,fuel,ScmCitySave(applicationContext,uid),ScmCityIntegrityLog(applicationContext,uid),venues), AndroidApplicationConfiguration().apply {
                    useImmersiveMode = true
                    useAccelerometer = false
                    useCompass = false
                    useGyroscope = false
                })
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) {
                Toast.makeText(this@ScmCityActivity,"SCM City недоступен",Toast.LENGTH_SHORT).show()
                finish()
            }
        }
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}
