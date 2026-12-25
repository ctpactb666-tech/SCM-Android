package com.scm.party

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

@Composable
internal fun NotificationSettingsScreen(context: Context) {
    var revision by remember { mutableIntStateOf(0) }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        revision++;ScmNotifications.enqueue(context)
    }
    val lifecycleState=androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState().value
    LaunchedEffect(context,lifecycleState) {
        if(lifecycleState==androidx.lifecycle.Lifecycle.State.RESUMED){
            revision++
            while(true) { delay(1200);revision++ }
        }
    }
    val enabled=remember(context,revision) { ScmNotifications.allowed(context) }
    val exact=remember(context,revision) { ScmNotifications.exact(context) }
    val high=remember(context,revision) { ScmNotifications.highPriority(context) }
    val selected=remember(context,revision) { ScmNotifications.selected(context) }
    val fcm=remember(context,revision) { ScmNotifications.firebaseReady(context) }
    val status=remember(context,revision) { ScmNotifications.prefs(context).getString("status","Ещё не синхронизировано").orEmpty() }
    ScmSection("Уведомления", "Звук, напоминания и разрешения")
    Column(Modifier.fillMaxWidth(),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("Напоминания приходят только для подтверждённых мест. Время проверяется по серверу. Приглашение в игру приходит независимо от выбранных минут напоминаний, если уведомления разрешены.")
        ScmPill(if(enabled) "Уведомления разрешены" else "Уведомления отключены", enabled)
        if(!enabled && Build.VERSION.SDK_INT>=33) ScmButton(onClick={permission.launch(Manifest.permission.POST_NOTIFICATIONS)}) { Text("Разрешить уведомления") }
        ScmOutline(onClick={context.startActivity(ScmNotifications.settings(context))}) { Text("Звук, вибрация и всплывающее окно") }
        Text(if(high) "Канал: высокий приоритет" else "Канал: повышенный приоритет не включён")
        Text(if(exact) "Точные напоминания: разрешены" else "Точные напоминания: не разрешены")
        if(!exact && Build.VERSION.SDK_INT>=31) ScmOutline(onClick={runCatching{context.startActivity(ScmNotifications.exactSettings(context))}}) { Text("Разрешить точные напоминания") }
        ScmSection("Напоминания о сборе")
        for(offset in listOf(30,10)) ScmSettingSwitch("За $offset минут", "До начала сбора", offset in selected) { ScmNotifications.set(context,offset,it);revision++ }
        Text(if(fcm) "Firebase: клиент настроен" else "Firebase не настроен: доступен локальный механизм")
        Text(status,style=MaterialTheme.typography.bodySmall)
        ScmButton(modifier=Modifier.fillMaxWidth(),enabled=enabled,onClick={ScmNotifications.test(context)}) { Text("Проверить звук и уведомление") }
        ScmOutline(modifier=Modifier.fillMaxWidth(),onClick={ScmNotifications.enqueue(context)}) { Text("Синхронизировать") }
        Text("Android может задерживать оповещения из-за энергосбережения, режима «Не беспокоить» или отсутствия интернета. После принудительной остановки снова откройте приложение.",style=MaterialTheme.typography.bodySmall)
    }
}
