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
        val status=android.widget.TextView(this).apply {
            text="SCM Anti-Cheat\nПроверка безопасности..."
            gravity=android.view.Gravity.CENTER
            textSize=22f
            setTextColor(0xffe6c578.toInt())
            setBackgroundColor(0xff102d25.toInt())
        }
        val progress=android.widget.ProgressBar(this,null,android.R.attr.progressBarStyleHorizontal).apply {
            max=100
            progress=10
            progressTintList=android.content.res.ColorStateList.valueOf(0xffe6c578.toInt())
        }
        val panel=android.widget.LinearLayout(this).apply {
            orientation=android.widget.LinearLayout.VERTICAL
            gravity=android.view.Gravity.CENTER
            setPadding(48,24,48,24)
            setBackgroundColor(0xff102d25.toInt())
            addView(status,android.widget.LinearLayout.LayoutParams(-1,-2))
            addView(progress,android.widget.LinearLayout.LayoutParams(-1,24).apply{topMargin=24})
        }
        setContentView(panel)
        scope.launch {
            try {
                val findings=withContext(Dispatchers.IO){
                    cityInstrumentationSignals()+listOfNotNull(
                        if(android.os.Debug.isDebuggerConnected() || android.os.Debug.waitingForDebugger())
                            ScmCityAntiCheat.Finding("debugger_present",false) else null)
                }
                status.text="SCM Anti-Cheat\nПроверка аккаунта и доступа..."
                progress.progress=30
                val access = request("/api/city/access", token)
                if (!access.optBoolean("allowed")) { finish(); return@launch }
                progress.progress=50
                val catalog = request("/api/city/catalog", token)
                val geometry = parseCityGeometry(catalog)
                val venues = parseCityVenues(catalog)
                val model = intent.getStringExtra("owned_model")
                val snapshot = request("/api/city/state",token)
                val uid = snapshot.getJSONObject("self").getLong("uid")
                require(uid>0)
                val integrity=ScmCityIntegrityLog(applicationContext,uid)
                withContext(Dispatchers.IO){findings.forEach{integrity.append(it)}}
                scope.launch {
                    var retryDelay=1000L
                    while(isActive) {
                        try {
                            integrity.upload(token)
                            retryDelay=15000L
                        } catch(e:CancellationException) { throw e }
                        catch(e:Exception) {
                            retryDelay=(retryDelay*2).coerceIn(2000L,60000L)
                        }
                        delay(retryDelay)
                    }
                }
                if(findings.any{it.severe}){
                    status.text="SCM Anti-Cheat\nПроверка безопасности не пройдена"
                    progress.visibility=android.view.View.GONE
                    return@launch
                }
                progress.progress=80
                status.text="SCM Anti-Cheat\nЗагрузка игрового мира..."
                var fuel = 100f
                if (model != null) {
                    val state = snapshot.getJSONObject("state")
                    val cars = state.getJSONArray("cars")
                    require((0 until cars.length()).any { cars.optString(it)==model })
                    require(model in setOf("compact","sedan","sport","g_class","gt_r","hyper"))
                    fuel = (state.optJSONObject("fuel")?.optDouble(model,100.0) ?: 100.0).toFloat()
                }
                if (isFinishing || isDestroyed) return@launch
                scope.launch {
                    while(isActive){
                        delay(15000)
                        try{
                            val accessNow=request("/api/city/access",token)
                            if(!accessNow.optBoolean("allowed")){
                                Toast.makeText(this@ScmCityActivity,"Доступ к SCM City отозван",Toast.LENGTH_LONG).show()
                                finish()
                                break
                            }
                        }catch(e:CancellationException){throw e}
                        catch(e:Exception){ /* transport failure is not a ban */ }
                    }
                }
                progress.progress=100
                initialize(ScmCityEngine(geometry,model,fuel,ScmCitySave(applicationContext,uid),integrity,venues), AndroidApplicationConfiguration().apply {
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
