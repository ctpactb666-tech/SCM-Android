package com.scm.party

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

internal data class ScmDebugConfig(val prism:Boolean,val video:Boolean,val phase:String,val preview:Int,val fps:Boolean)
private fun debugPrefs(ctx:Context)=ctx.getSharedPreferences("scm_local_debug",Context.MODE_PRIVATE)
private fun readDebug(p:SharedPreferences)=ScmDebugConfig(p.getBoolean("prism",false),p.getBoolean("video",false),p.getString("phase","").orEmpty(),p.getInt("preview",0),p.getBoolean("fps",false))
@Composable internal fun scmDebugConfig():ScmDebugConfig{
    val ctx=LocalContext.current
    val p=remember(ctx){debugPrefs(ctx)}
    var cfg by remember(p){mutableStateOf(readDebug(p))}
    DisposableEffect(p){
        val listener=SharedPreferences.OnSharedPreferenceChangeListener{_,_->cfg=readDebug(p)}
        p.registerOnSharedPreferenceChangeListener(listener)
        cfg=readDebug(p)
        onDispose{p.unregisterOnSharedPreferenceChangeListener(listener)}
    }
    return cfg
}
@Composable internal fun ScmDebugFooter(){
    val ctx=LocalContext.current
    val p=remember(ctx){debugPrefs(ctx)}
    val cfg=scmDebugConfig()
    var taps by remember{mutableIntStateOf(0)}
    var last by remember{mutableLongStateOf(0L)}
    var open by remember{mutableStateOf(false)}
    TextButton(onClick={
        val now=SystemClock.elapsedRealtime()
        taps=if(now-last>2000L)1 else taps+1
        last=now
        if(taps>=7){open=true;taps=0}
    },modifier=Modifier.fillMaxWidth()){Text("SCM Party ${BuildConfig.VERSION_NAME} · Build ${BuildConfig.VERSION_CODE}")}
    if(open)ScmDialog(onDismissRequest={open=false},title={Text("Debug Menu · SCM Party")},text={
        Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Локальные экспериментальные настройки устройства.")
            ScmSettingSwitch("Призма","Разрешить эффект на обычном телефоне",cfg.prism){p.edit().putBoolean("prism",it).apply()}
            TextButton(onClick={p.edit().putBoolean("prism",true).putInt("preview",cfg.preview+1).apply();open=false}){Text("Предпросмотр раскрытия")}
            ScmSettingSwitch("Видеофон","Принудительное включение",cfg.video){p.edit().putBoolean("video",it).apply()}
            Text("Время суток · предпросмотр городского видео")
            (listOf("" to "Автоматически")+ScmCityPhase.entries.map{it.name to it.label}).forEach{(key,label)->
                Row{RadioButton(selected=cfg.phase==key,onClick={p.edit().putString("phase",key).apply()});Text(label,modifier=Modifier.padding(top=12.dp))}
            }
            ScmSettingSwitch("FPS","Частота кадров Compose",cfg.fps){p.edit().putBoolean("fps",it).apply()}
            ScmDebugDiagnostics()
            TextButton(onClick={p.edit().clear().apply()}){Text("Сбросить отладочные настройки")}
        }
    },confirmButton={TextButton(onClick={open=false}){Text("Закрыть")}})
}

@Composable internal fun ScmDebugFps(modifier:Modifier=Modifier){
    var fps by remember{mutableIntStateOf(0)}
    LaunchedEffect(Unit){
        var start=0L
        var frames=0
        while(true){
            withFrameNanos{now->
                if(start==0L)start=now
                else{
                    frames++
                    if(now-start>=1000000000L){
                        fps=(frames*1000000000.0/(now-start)).toInt()
                        start=now;frames=0
                    }
                }
            }
        }
    }
    Surface(modifier,color=androidx.compose.ui.graphics.Color.Black.copy(alpha=.8f)){
        Text("FPS ~ $fps",color=androidx.compose.ui.graphics.Color.White,modifier=Modifier.padding(4.dp),style=MaterialTheme.typography.labelSmall)
    }
}
@Composable private fun ScmDebugDiagnostics(){
    val ctx=LocalContext.current
    var report by remember{mutableStateOf("")}
    TextButton(onClick={
        val cm=ctx.getSystemService(android.net.ConnectivityManager::class.java)
        val caps=runCatching{cm?.getNetworkCapabilities(cm.activeNetwork)}.getOrNull()
        val network=when{
            caps==null->"Нет данных о подключении"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN)->"VPN"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI)->"Wi-Fi"
            caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)->"Мобильная сеть"
            else->"Другая сеть"
        }
        val validated=caps?.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_VALIDATED)==true
        val notices=androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()
        report="Сеть: $network\nИнтернет подтверждён Android: ${if(validated)"да" else "нет"}\nУведомления разрешены: ${if(notices)"да" else "нет"}\nAndroid API: ${android.os.Build.VERSION.SDK_INT}"
    }){Text("Диагностика подключения и уведомлений")}
    if(report.isNotBlank())Text(report,style=MaterialTheme.typography.bodySmall)
}
