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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

@Composable internal fun ScmDynamicOverlayEntry(token:String,close:()->Unit){
    val ctx=LocalContext.current
    var error by remember{mutableStateOf("")}
    fun start(){
        if(goldVault(ctx).read()!=token){close();return}
        if(!Settings.canDrawOverlays(ctx)){error="Разрешите показ поверх других приложений.";return}
        try{
            ContextCompat.startForegroundService(ctx,Intent(ctx,ScmDynamicOverlay::class.java))
            ctx.stopService(Intent(ctx,GoldRosterOverlay::class.java))
            close()
        }catch(_:Exception){error="Не удалось запустить оверлей. Откройте SCM Party и попробуйте снова."}
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()){granted->if(granted)start()else error="Разрешение микрофона нужно для PTT."}
    ScmDialog(onDismissRequest=close,title={Text("SCM Dynamic Overlay")},text={
        Column(verticalArrangement=Arrangement.spacedBy(8.dp)){
            Text("Игровая шторка и общая рация SCM. Авторизация через ваш аккаунт Party.")
            if(error.isNotBlank())ScmBanner(error,true)
            ScmButton({
                if(!Settings.canDrawOverlays(ctx)){
                    try{ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+ctx.packageName)));error="После выдачи разрешения нажмите «Запустить»."}catch(_:Exception){error="Откройте системные настройки разрешений."}
                }else if(ContextCompat.checkSelfPermission(ctx,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)permission.launch(Manifest.permission.RECORD_AUDIO)
                else start()
            },Modifier.fillMaxWidth()){Text("Запустить оверлей")}
            ScmOutline({ctx.stopService(Intent(ctx,ScmDynamicOverlay::class.java));close()},Modifier.fillMaxWidth()){Text("Закрыть оверлей")}
        }
    },confirmButton={TextButton(onClick=close){Text("Отмена")}})
}
