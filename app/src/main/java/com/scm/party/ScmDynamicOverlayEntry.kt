package com.scm.party

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

@Composable internal fun ScmDynamicOverlayEntry(token:String,close:()->Unit){
    val ctx=LocalContext.current
    var error by remember{mutableStateOf("")}
    var running by remember{mutableStateOf(ScmDynamicOverlay.running)}
    LaunchedEffect(Unit){while(true){running=ScmDynamicOverlay.running;kotlinx.coroutines.delay(750)}}
    fun start(){
        if(goldVault(ctx).read()!=token){close();return}
        if(!Settings.canDrawOverlays(ctx)){error="Разрешите показ поверх других приложений.";return}
        try{
            ContextCompat.startForegroundService(ctx,Intent(ctx,ScmDynamicOverlay::class.java).setAction("open"))
            ctx.stopService(Intent(ctx,GoldRosterOverlay::class.java))
            close()
        }catch(_:Exception){error="Не удалось запустить оверлей. Откройте SCM Party и попробуйте снова."}
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted)start()else error="Разрешение микрофона нужно для PTT."}
    LaunchedEffect(Unit){
        if(Settings.canDrawOverlays(ctx)){
            if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.RECORD_AUDIO)==PackageManager.PERMISSION_GRANTED)start()
            else permission.launch(Manifest.permission.RECORD_AUDIO)
        }
    }
    if(!Settings.canDrawOverlays(ctx)||error.isNotBlank())ScmDialog(onDismissRequest=close,title={Row(verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)){Icon(painterResource(R.drawable.ic_scm_overlay_launch),null,Modifier.size(28.dp),tint=MaterialTheme.colorScheme.secondary);Column{Text("SCM Party",fontWeight=FontWeight.Bold);Text("Игровой оверлей",style=MaterialTheme.typography.labelMedium,color=MaterialTheme.colorScheme.onSurfaceVariant)}}},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            ScmPill(if(running)"Оверлей запущен" else "Оверлей выключен",running)
            Text("Общий голосовой эфир SCM. Игровая шторка доступна с любой стороны экрана.",style=MaterialTheme.typography.bodyMedium)
            Text("Аккаунт SCM Party подключается автоматически.",style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
            HorizontalDivider(color=MaterialTheme.colorScheme.outline.copy(alpha=.35f))
            if(error.isNotBlank())ScmBanner(error,true)
            ScmButton({
                if(!Settings.canDrawOverlays(ctx)){
                    try{ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+ctx.packageName)));error="После выдачи разрешения нажмите «Запустить»."}catch(_:Exception){error="Откройте системные настройки разрешений."}
                }else if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)permission.launch(Manifest.permission.RECORD_AUDIO)
                else start()
            },Modifier.fillMaxWidth()){Text("Запустить оверлей")}
        }
    },confirmButton={TextButton(onClick=close){Text("Отмена")}})
}
