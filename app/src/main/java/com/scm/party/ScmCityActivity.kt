package com.scm.party

import android.os.Bundle
import android.widget.Toast
import com.badlogic.gdx.backends.android.AndroidApplication
import com.badlogic.gdx.backends.android.AndroidApplicationConfiguration
import kotlinx.coroutines.*

internal object CitySessionHandoff {
    private var pending: Pair<String,Long>? = null
    fun launch(context: android.content.Context, token: String, model: String? = null) {
        require(token.isNotBlank())
        pending = token to android.os.SystemClock.elapsedRealtime()
        try {
            context.startActivity(android.content.Intent(context, ScmCityActivity::class.java).apply {
                if(model != null) putExtra("owned_model",model)
            })
        } catch(e: Exception) { pending=null; throw e }
    }
    fun consume(): String? {
        val value=pending
        pending=null
        return value?.takeIf { android.os.SystemClock.elapsedRealtime()-it.second in 0L..30000L }?.first
    }
}
class ScmCityActivity : android.app.Activity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val launchToken=CitySessionHandoff.consume()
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
        val back=android.widget.Button(this).apply { text="Назад"; setOnClickListener { finish() } }
        panel.addView(back)
        var phase="session"
        scope.launch {
            try {
                delay(250)
                val token=launchToken ?: error("No session")
                phase="integrity"
                val findings=withContext(Dispatchers.IO){
                    cityInstrumentationSignals()+listOfNotNull(
                        if(android.os.Debug.isDebuggerConnected() || android.os.Debug.waitingForDebugger())
                            ScmCityAntiCheat.Finding("debugger_present",false) else null)
                }
                status.text="SCM Anti-Cheat\nПроверка аккаунта и доступа..."
                progress.progress=30
                phase="access"
                val access = request("/api/city/access", token)
                if (!access.optBoolean("allowed")) { status.text="SCM City: доступ запрещён"; progress.visibility=android.view.View.GONE; return@launch }
                progress.progress=50
                phase="catalog"
                val catalog = request("/api/city/catalog", token)
                val geometry = parseCityGeometry(catalog)
                val venues = parseCityVenues(catalog)
                val model = intent.getStringExtra("owned_model")
                phase="state"
                val snapshot = request("/api/city/state",token)
                val uid = snapshot.getJSONObject("self").getLong("uid")
                require(uid>0)
                phase="integrity_log"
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
                progress.progress=100
                phase="engine_launch"
                CityLaunch.pending=CityLaunch.Data(token,geometry,model,fuel,uid,venues,snapshot.getJSONObject("self"),snapshot)
                startActivity(android.content.Intent(this@ScmCityActivity,ScmCityEngineActivity::class.java))
                finish()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) {
                CityLaunch.pending=null
                android.util.Log.e("SCM_CITY_START", "Failed phase=$phase type=${e.javaClass.simpleName}")
                status.text="SCM City: ошибка запуска\nЭтап: $phase\nТип: ${e.javaClass.simpleName}"
                progress.visibility=android.view.View.GONE
            }
        }
    }
    override fun onDestroy() { scope.cancel(); super.onDestroy() }
}

private object CityLaunch {
    data class Data(val token:String,val geometry:CityGeometry,val model:String?,val fuel:Float,val uid:Long,val venues:Map<String,CityVenue>,val self:org.json.JSONObject,val snapshot:org.json.JSONObject)
    var pending:Data?=null
}
class ScmCityEngineActivity : AndroidApplication() {
    private val scope=CoroutineScope(SupervisorJob()+Dispatchers.Main)
    override fun onCreate(savedInstanceState:Bundle?){
        super.onCreate(savedInstanceState)
        val data=CityLaunch.pending
        CityLaunch.pending=null
        if(data==null){
            initialize(object:com.badlogic.gdx.ApplicationAdapter(){},AndroidApplicationConfiguration())
            finish()
            return
        }
        val integrity=ScmCityIntegrityLog(applicationContext,data.uid)
        initialize(ScmCityEngine(data.geometry,data.model,data.fuel,ScmCitySave(applicationContext,data.uid),integrity,data.venues,ScmCitySync(data.token),data.self,data.snapshot),AndroidApplicationConfiguration().apply{
            useImmersiveMode=true;useAccelerometer=false;useCompass=false;useGyroscope=false
        })
        scope.launch {
            var wait=1000L
            while(isActive){
                try{integrity.upload(data.token);wait=15000L}
                catch(e:CancellationException){throw e}
                catch(e:Exception){wait=(wait*2).coerceIn(2000L,60000L)}
                delay(wait)
            }
        }
        scope.launch {
            while(isActive){
                delay(15000)
                try{
                    if(!request("/api/city/access",data.token).optBoolean("allowed")){finish();break}
                }catch(e:CancellationException){throw e}catch(e:Exception){}
            }
        }
    }
    override fun onDestroy(){scope.cancel();super.onDestroy()}
}
