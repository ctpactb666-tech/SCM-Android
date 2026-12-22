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

internal data class ScmDebugConfig(val prism:Boolean,val video:Boolean,val phase:String,val preview:Int)
private fun debugPrefs(ctx:Context)=ctx.getSharedPreferences("scm_local_debug",Context.MODE_PRIVATE)
private fun readDebug(p:SharedPreferences)=ScmDebugConfig(p.getBoolean("prism",false),p.getBoolean("video",false),p.getString("phase","").orEmpty(),p.getInt("preview",0))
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
            TextButton(onClick={p.edit().clear().apply()}){Text("Сбросить отладочные настройки")}
        }
    },confirmButton={TextButton(onClick={open=false}){Text("Закрыть")}})
}
