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
                val geometry = parseCityGeometry(request("/api/city/catalog", token))
                if (isFinishing || isDestroyed) return@launch
                initialize(ScmCityEngine(geometry), AndroidApplicationConfiguration().apply {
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
